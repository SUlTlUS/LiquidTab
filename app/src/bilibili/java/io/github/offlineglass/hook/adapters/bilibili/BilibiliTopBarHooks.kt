package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.TextView
import android.view.Gravity
import android.widget.ScrollView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** APK 9.16.1: native app-bar rows own all input and Compose state. */
internal object BilibiliTopBarHooks {
    private const val MAIN_ACTIVITY = "tv.danmaku.bili.MainActivityV2"
    private val appBarClasses = setOf(
        "tv.danmaku.bili.home.widget.top.HomeAppBarLayout",
        "tv.danmaku.bili.ui.main2.widget.HomeAppBarLayout",
    )
    private val sessions = WeakHashMap<Activity, TopBarSession>()
    private val glassRows = WeakHashMap<View, Boolean>()
    private val contentSurfaces = WeakHashMap<View, Boolean>()
    private val floatingBodies = WeakHashMap<View, Boolean>()
    private val suppressedOrnaments = WeakHashMap<View, ChromeOrnament>()
    private val drawingRow = ThreadLocal<View?>()
    private var installed = false

    fun install(param: XC_LoadPackage.LoadPackageParam) {
        if (installed || param.packageName != "tv.danmaku.bili") return
        installed = true
        BilibiliCommentInputHooks.install(param)
        BilibiliPlaybackHeaderHooks.install(param.classLoader)
        BilibiliSeamlessCoordinates.install(param.classLoader)
        BilibiliComposeInsets.install(param.classLoader)
        BilibiliDynamicCompose.install(param.classLoader)
        runCatching {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/view/View;")
        }
        // HomeFragmentV2 re-shows/fades its category background on every page
        // selection. Preserve the requested alpha for restoration, but keep
        // only our registered decorative views transparent while glass owns it.
        XposedBridge.hookAllMethods(View::class.java, "setAlpha", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val ornament = suppressedOrnaments[view] ?: return
                val alpha = param.args.firstOrNull() as? Float ?: return
                if (!ornament.writing) ornament.nativeAlpha = alpha
                param.args[0] = 0f
            }
        })
        // PinnedBottomScrollingBehavior otherwise reserves header height and
        // applies an overlap ratio that changes while the app bar collapses.
        // Keep its callbacks, but give the opted-in content the full viewport.
        val scrollingBehavior = runCatching {
            XposedHelpers.findClass("tv.danmaku.bili.widget.PinnedBottomScrollingBehavior", param.classLoader)
        }.getOrNull()
        if (scrollingBehavior != null) {
            // Raw 9.16.1 field: cached bottom inset, populated from status-bar
            // height by the native onMeasureChild. Zero only during our full-
            // height measurement, avoiding a padding toggle on every traversal.
            val bottomInset = scrollingBehavior.getDeclaredField("c").apply { isAccessible = true }
            val savedInsets = WeakHashMap<View, Int>()
            XposedBridge.hookAllMethods(scrollingBehavior, "onMeasureChild", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val child = param.args.getOrNull(1) as? View ?: return
                    if (contentSurfaces[child] != true) return
                    savedInsets[child] = bottomInset.getInt(param.thisObject)
                    bottomInset.setInt(param.thisObject, 0)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    val child = param.args.getOrNull(1) as? View ?: return
                    savedInsets.remove(child)?.let { bottomInset.setInt(param.thisObject, it) }
                    val parent = param.args.getOrNull(0) as? ViewGroup ?: return
                    if (contentSurfaces[child] != true) return
                    val width = child.measuredWidth
                    val height = parent.measuredHeight
                    if (width <= 0 || height <= 0) return
                    child.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    param.setResult(true)
                }
            })
            listOf("onLayoutChild", "onDependentViewChanged").forEach { method ->
                XposedBridge.hookAllMethods(scrollingBehavior, method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val child = param.args.getOrNull(1) as? View ?: return
                        if (contentSurfaces[child] == true && child.top != 0) child.offsetTopAndBottom(-child.top)
                    }
                })
            }
        }
        // Mediator's dy_fragment_container uses the standard Material scrolling
        // behavior, not PinnedBottomScrollingBehavior. Preserve its callbacks
        // while letting only registered dynamic bodies fill their Coordinator.
        val materialScrolling = XposedHelpers.findClass(
            "com.google.android.material.appbar.AppBarLayout\$ScrollingViewBehavior", param.classLoader)
        for (method in listOf("onMeasureChild", "onLayoutChild", "onDependentViewChanged")) {
            val declaring = generateSequence(materialScrolling as Class<*>?) { it.superclass }
                .firstOrNull { type -> type.declaredMethods.any { it.name == method } } ?: continue
            XposedBridge.hookAllMethods(declaring, method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val child = param.args.getOrNull(1) as? View ?: return
                    if (floatingBodies[child] != true) return
                    val parent = param.args.firstOrNull() as? ViewGroup ?: return
                    if (method == "onMeasureChild") {
                        val height = View.MeasureSpec.getSize(param.args[4] as Int).takeIf { it > 0 }
                            ?: parent.measuredHeight
                        child.measure(View.MeasureSpec.makeMeasureSpec(child.measuredWidth, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                        param.setResult(true)
                    } else if (child.top != 0) child.offsetTopAndBottom(-child.top)
                }
            })
        }
        // Drawing scope is confined to our two actual ComposeViews. Background
        // modifiers are preserved, so disabling the module restores them immediately.
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                if (glassRows[view] == true) drawingRow.set(view)
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (drawingRow.get() === param.thisObject) drawingRow.remove()
            }
        })
        val backgroundClass = runCatching {
            // Raw DEX identity in 9.16.1; JADX's source names are aliases.
            XposedHelpers.findClass("androidx.compose.foundation.p", param.classLoader)
        }.getOrNull()
        val drawHook = if (backgroundClass != null) runCatching {
            XposedBridge.hookAllMethods(backgroundClass, "e", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val scope = param.args.firstOrNull() ?: return
                    if (BilibiliCommentCompose.suppressBackground() || BilibiliDynamicCompose.suppressBackground(scope) ||
                        BilibiliPlaybackHeaderHooks.suppressBackground(scope)) {
                        XposedHelpers.callMethod(scope, "drawContent")
                        param.setResult(null)
                        return
                    }
                    val row = drawingRow.get() ?: return
                    // Leave search pills, badges and small button backgrounds alone.
                    val size = runCatching {
                        XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
                    }.getOrNull() ?: return
                    val width = Float.fromBits((size ushr 32).toInt())
                    val height = Float.fromBits(size.toInt())
                    val tolerance = row.resources.displayMetrics.density * 2f
                    if (width < row.width - tolerance || height < row.height - tolerance) return
                    runCatching { XposedHelpers.callMethod(scope, "drawContent") }
                        .onSuccess { param.setResult(null) }
                }
            }).isNotEmpty()
        }.getOrDefault(false) else false

        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name != MAIN_ACTIVITY) return
                val version = runCatching {
                    activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode
                }.getOrNull()
                if (version != 9161100L) {
                    android.util.Log.w("LiquidTabTopBar", "Unsupported APK version=$version; retaining native top bar")
                    return
                }
                sessions.getOrPut(activity) { TopBarSession(activity, drawHook) }.start()
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onPause", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let { sessions[it]?.pause() }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onEnterAnimationComplete", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let { sessions[it]?.onTransitionComplete() }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let { sessions.remove(it)?.dispose() }
            }
        })
    }

    private class TopBarSession(private val activity: Activity, private val composeSupported: Boolean) :
        ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnScrollChangedListener,
        ViewTreeObserver.OnGlobalLayoutListener {
        private val root = activity.window.decorView as ViewGroup
        private var running = false
        private var resumed = false
        private var nextScan = 0L
        private var nextConfigRead = 0L
        private var config = HookConfigReader.read(activity, activity.packageName)
        private var appBar: ViewGroup? = null
        private var scene: View? = null
        private var decoration: View? = null
        private var decorationAlpha = 1f
        private var appBarBackground: Drawable? = null
        private var behavior: Any? = null
        private var originalOverlap = 0
        private var active = false
        private var loggedMissing = false
        private var failed = false
        private val rows = mutableListOf<RowState>()
        private var category: CategoryState? = null
        private var homeBlur: BilibiliProgressiveBlur? = null
        private var dynamic: DynamicState? = null
        private var nativeStatusBarAppearance: Int? = null
        private var appliedStatusBarAppearance: Int? = null
        private val followingId = activity.resources.getIdentifier("following_home_container", "id", activity.packageName)
        private var nextFeedScan = 0L
        private var visibleFeeds = emptyList<ViewGroup>()
        private val feedPadding = mutableMapOf<ViewGroup, FeedPadding>()
        private var sourcePadding: IntArray? = null
        private val parentPosition = IntArray(2)
        private val rootPosition = IntArray(2)
        private val feedPosition = IntArray(2)

        fun start() {
            resumed = true
            nextFeedScan = 0L
            root.invalidate()
            if (running) return
            running = true
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.viewTreeObserver.addOnScrollChangedListener(this)
            root.viewTreeObserver.addOnGlobalLayoutListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            // Keep the outgoing/returning card's layout identical to the one
            // captured by the system. Temporary visibility is not page removal.
            if (failed || !resumed || activity.isActivityTransitionRunning) {
                BilibiliSeamlessCoordinates.refresh(root)
                return true
            }
            runCatching { update(); updateStatusBarAppearance() }.onFailure {
                failed = true
                dynamic?.dispose()
                dynamic = null
                restore()
                android.util.Log.w("LiquidTabTopBar", "Native top bar retained", it)
            }
            BilibiliSeamlessCoordinates.refresh(root)
            return true
        }

        fun pause() { resumed = false }

        fun onTransitionComplete() {
            if (running && resumed) {
                nextFeedScan = 0L
                root.invalidate()
            }
        }

        private fun updateStatusBarAppearance() {
            if (homeBlur == null && dynamic?.hasProgressiveBlur != true) {
                restoreStatusBarAppearance()
                return
            }
            val controller = activity.window.insetsController ?: return
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val current = controller.systemBarsAppearance and mask
            // Preserve a later native skin/theme request if it replaces our bit.
            if (nativeStatusBarAppearance == null || current != appliedStatusBarAppearance) {
                nativeStatusBarAppearance = current
            }
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            // LIGHT_STATUS_BARS means dark foreground icons on a light surface.
            val desired = if (dark) 0 else mask
            if (current != desired) controller.setSystemBarsAppearance(desired, mask)
            appliedStatusBarAppearance = desired
        }

        private fun restoreStatusBarAppearance() {
            val original = nativeStatusBarAppearance ?: return
            val controller = activity.window.insetsController
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            if (controller != null && controller.systemBarsAppearance and mask == appliedStatusBarAppearance) {
                controller.setSystemBarsAppearance(original, mask)
            }
            nativeStatusBarAppearance = null
            appliedStatusBarAppearance = null
        }

        override fun onGlobalLayout() {
            // Newly attached/loaded pages must be inspected in this traversal,
            // even when the previous scan happened less than 250 ms ago.
            nextScan = 0L
            nextFeedScan = 0L
        }

        private fun update() {
            val now = SystemClock.uptimeMillis()
            if (now >= nextConfigRead) {
                nextConfigRead = now + 2_000L
                // Existing reader has its own cache; fresh IPC stays off the frame thread.
                HookConfigReader.readFreshAsync(activity, activity.packageName) {
                    if (running && it != null) { config = it; root.invalidate() }
                }
            }
            val following = root.findViewById<ViewGroup>(followingId)?.takeIf { it.isShown }
            if (following != null && config.enabled) {
                // Native tab selection has already removed its old home inset.
                // Do not write the saved home bottom padding back over that.
                restoreAppearance(restoreSourcePadding = false)
                if (dynamic?.root !== following) {
                    dynamic?.dispose()
                    dynamic = DynamicState(following)
                }
                dynamic?.update(config)
                return
            }
            dynamic?.dispose()
            dynamic = null
            if (appBar?.isAttachedToWindow != true || scene?.isAttachedToWindow != true) {
                restore()
                if (now < nextScan) return
                nextScan = now + 500L
                if (!discover()) return
            }
            val bar = appBar ?: return
            val source = scene ?: return
            if (!config.enabled) { restoreAppearance(); return }
            // Leaving the native home chrome is different from changing the
            // content renderer of a still-visible home partition.
            if (!bar.isShown) { restoreAppearance(); return }
            if (rows.isEmpty() || bar.width <= 0 || bar.height <= 0) return
            if (now >= nextFeedScan) {
                nextFeedScan = now + 250L
                refreshCategory(source)
                visibleFeeds = paddingTargets(source, category?.pageViewport)
            }
            // Partition loading, OGV pages and Web pages may have no RecyclerView.
            // That must not tear down the native glass rows or their geometry.
            if (!active) {
                active = true
                bar.background = null
                decoration?.alpha = 0f
                contentSurfaces[source] = true
                source.setPadding(source.paddingLeft, source.paddingTop, source.paddingRight, 0)
                if (source.top != 0) source.offsetTopAndBottom(-source.top)
                source.requestLayout()
                rows.forEach { row ->
                    row.apply()
                    if (row.isCompose) glassRows[row.view] = true
                }
                android.util.Log.i("LiquidTabTopBar", "Installed native top bar: ${bar.javaClass.name}")
            }
            category?.apply(bar)
            updateFeedPadding(bar)
            // The pager is a sibling of legacy category chrome and remains
            // valid across RecyclerView, nested-scroll, Web and loading pages.
            val backdrop = category?.pageViewport?.takeIf { it.isAttachedToWindow && it.isShown }
                ?: find(source) { view ->
                    name(view) == "pager" && view.isShown &&
                        view.javaClass.name in setOf(
                            "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager",
                            "androidx.viewpager2.widget.ViewPager2",
                        )
                }
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            updateHomeBlur(bar, backdrop, dark)
            val skinAlpha = skinAlphaFor(visibleFeeds)
            rows.forEach {
                it.maintainBackground()
                it.glass.update(config, dark, backdrop)
                it.glass.skin = decoration
                it.glass.skinAlpha = skinAlpha
                if (backdrop?.isDirty == true) it.glass.refreshBackdrop()
            }
            category?.takeIf { it.isApplied }?.row?.let {
                it.maintainBackground()
                it.glass.update(config, dark, backdrop)
                it.glass.skin = category?.skin ?: decoration
                it.glass.skinAlpha = skinAlpha
                if (backdrop?.isDirty == true) it.glass.refreshBackdrop()
            }
        }

        private fun updateHomeBlur(bar: ViewGroup, backdrop: View?, dark: Boolean) {
            // Legacy categories live beside the pager inside content. Put blur
            // in that same parent below their raised chrome, so native labels
            // are not sampled/blurred by an overlay in the outer frame.
            val parent = (category?.view?.parent as? ViewGroup) ?: (bar.parent as? ViewGroup) ?: return
            if (homeBlur?.parent !== parent) {
                homeBlur?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
                val overlay = BilibiliProgressiveBlur(bar.context, "home")
                val index = if (parent === bar.parent) parent.indexOfChild(bar).coerceAtLeast(0) else parent.childCount
                parent.addView(overlay, index, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
                if (parent !== bar.parent) overlay.elevation = bar.resources.displayMetrics.density
                homeBlur = overlay
            }
            val overlay = homeBlur ?: return
            bar.getLocationInWindow(parentPosition)
            parent.getLocationInWindow(rootPosition)
            val extent = parentPosition[1] + bar.height + (24f * bar.resources.displayMetrics.density).roundToInt()
            overlay.layoutParams?.let { params ->
                if (params.height != extent) { params.height = extent; overlay.layoutParams = params }
            }
            overlay.translationY = -rootPosition[1].toFloat()
            overlay.update(dark, backdrop)
        }

        private fun updateFeedPadding(bar: ViewGroup) {
            bar.getLocationInWindow(parentPosition)
            root.getLocationInWindow(rootPosition)
            val statusBar = root.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            val collapseOffset = runCatching {
                val barBehavior = XposedHelpers.callMethod(bar.layoutParams, "getBehavior")
                XposedHelpers.callMethod(barBehavior, "getTopAndBottomOffset") as Int
            }.getOrDefault(0)
            // Remove the native collapse offset from actual geometry. This
            // covers both app-bar padding and margin based status-bar fitting
            // without counting the status-bar height a second time.
            val expandedBarBottom = parentPosition[1] + bar.height - collapseOffset
            val gap = (8f * bar.resources.displayMetrics.density).roundToInt()
            val categoryHeight = category?.takeIf { it.isApplied }?.view?.height ?: 0
            val headerBottom = maxOf(expandedBarBottom, rootPosition[1] + statusBar) + categoryHeight + gap * 2
            // A shared-element overlay can temporarily hide/clip the feed.
            // Keep its inset (and scroll anchor) until it actually detaches.
            feedPadding.keys.filter { !it.isAttachedToWindow }.toList().forEach {
                feedPadding.remove(it)?.restore()
            }
            visibleFeeds.forEach { feed ->
                feed.getLocationInWindow(feedPosition)
                val coverage = (headerBottom - feedPosition[1]).coerceAtLeast(0)
                feedPadding.getOrPut(feed) { FeedPadding(feed) }.apply(
                    coverage, Triple(feed.width, feed.height, headerBottom - rootPosition[1]),
                )
            }
        }

        private fun refreshCategory(source: View) {
            val candidate = find(source) { view ->
                name(view) == "tabs_layout" && view.isShown &&
                    (view as? ViewGroup)?.let { find(it) { name(it) == "tabs_shader_container" } } != null
            } as? ViewGroup
            if (category?.view === candidate) return
            category?.restore()
            category?.row?.glass?.release()
            category = candidate?.let { CategoryState(it) }
        }

        private fun discover(): Boolean {
            val bar = find(root) { it.javaClass.name in appBarClasses } as? ViewGroup ?: return false
            val parent = bar.parent as? ViewGroup ?: return false
            // Exact sibling relation from both shipped home layouts: no root capture.
            val content = (0 until parent.childCount).map { parent.getChildAt(it) }
                .firstOrNull { name(it) == "content" && it is ViewGroup } ?: return false
            val nativeRows = (0 until bar.childCount).map { bar.getChildAt(it) }
                .filter { name(it) in setOf("top_bar_collapsible", "top_bar_fixed") ||
                    it.javaClass.name == "androidx.appcompat.widget.Toolbar" ||
                    it.javaClass.name == "com.bilibili.lib.homepage.widget.HomePageTabContainer" }
            if (nativeRows.isEmpty()) return false
            val modern = nativeRows.any { name(it) == "top_bar_collapsible" }
            if (modern && !composeSupported) {
                if (!loggedMissing) android.util.Log.w("LiquidTabTopBar", "Compose draw contract missing; retaining native top bar")
                loggedMissing = true
                return false
            }
            val nativeBehavior = runCatching {
                XposedHelpers.callMethod(content.layoutParams, "getBehavior")
            }.getOrNull() ?: return false
            val overlap = runCatching { XposedHelpers.callMethod(nativeBehavior, "getOverlayTop") as Int }
                .getOrNull() ?: return false
            appBar = bar
            scene = content
            sourcePadding = intArrayOf(content.paddingLeft, content.paddingTop, content.paddingRight, content.paddingBottom)
            behavior = nativeBehavior
            originalOverlap = overlap
            appBarBackground = bar.background
            decoration = (0 until parent.childCount).map { parent.getChildAt(it) }
                .firstOrNull { name(it) == "main_top_layout" }
            decorationAlpha = decoration?.alpha ?: 1f
            nativeRows.forEach { rows += RowState(it) }
            return true
        }

        override fun onScrollChanged() {
            // ViewPager changes its visible page by scrolling, without always
            // requesting a new layout (including programmatic tab selection).
            nextFeedScan = 0L
            dynamic?.refreshBackdrop()
            if (active) {
                homeBlur?.invalidate()
                rows.forEach { it.glass.refreshBackdrop() }
                category?.row?.glass?.refreshBackdrop()
            }
        }

        private fun restoreAppearance(restoreSourcePadding: Boolean = true) {
            homeBlur?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
            homeBlur = null
            if (!active) return
            active = false
            rows.forEach { glassRows.remove(it.view); it.restore() }
            decoration?.alpha = decorationAlpha
            appBar?.background = appBarBackground
            behavior?.let { runCatching { XposedHelpers.callMethod(it, "setOverlayTop", originalOverlap) } }
            category?.restore()
            scene?.let { contentSurfaces.remove(it) }
            feedPadding.values.forEach { it.restore() }
            feedPadding.clear()
            if (restoreSourcePadding) sourcePadding?.let { padding ->
                scene?.setPadding(padding[0], padding[1], padding[2], padding[3])
            }
            scene?.requestLayout()
        }

        private fun restore() {
            restoreStatusBarAppearance()
            restoreAppearance()
            rows.forEach { it.glass.release() }
            rows.clear()
            category?.row?.glass?.release()
            category = null
            appBar = null
            scene = null
            sourcePadding = null
            decoration = null
            behavior = null
            visibleFeeds = emptyList()
            nextFeedScan = 0L
        }

        fun dispose() {
            running = false
            resumed = false
            dynamic?.dispose()
            dynamic = null
            if (root.viewTreeObserver.isAlive) {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                root.viewTreeObserver.removeOnScrollChangedListener(this)
                root.viewTreeObserver.removeOnGlobalLayoutListener(this)
            }
            restore()
        }
    }

    /** Shipped ExhibitionFragment: native Toolbar overlays its sibling pager.
     * Its list already owns the scrolling header space; keep that geometry. */
    private class DynamicState(val root: ViewGroup) {
        private val content = generateSequence(root.parent as? View) { it.parent as? View }
            .firstOrNull { name(it) == "content" &&
                (it.parent as? View)?.javaClass?.name == "androidx.coordinatorlayout.widget.CoordinatorLayout" }
        private val originalBottom = content?.paddingBottom ?: 0
        private var ownsViewport = false
        private var row: RowState? = null
        private var appBar: View? = null
        private var barBackground: Drawable? = null
        private var ornaments = emptyList<ChromeOrnament>()
        private var warned = false
        private val sharedRows = mutableListOf<RowState>()
        private val sharedPadding = mutableMapOf<ViewGroup, FeedPadding>()
        private val headerPosition = IntArray(2)
        private val listPosition = IntArray(2)
        private var mediator: MediatorChrome? = null
        private var topChrome: DynamicTopChrome? = null
        private var sharedBlur: BilibiliProgressiveBlur? = null
        val hasProgressiveBlur: Boolean get() = topChrome != null || sharedBlur != null

        fun update(config: GlassConfig) {
            if (!ownsViewport) {
                ownsViewport = true
                content?.let { contentSurfaces[it] = true; it.requestLayout() }
            }
            content?.let {
                if (it.paddingBottom != 0) it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, 0)
                if (it.top != 0) it.offsetTopAndBottom(-it.top)
            }
            // Main-frame tabs can provide their own header outside the dynamic
            // Fragment. A CMP container alone does not imply a CMP-owned header.
            if (updateSharedHeader(config)) {
                BilibiliDynamicCompose.deactivate(root)
                return
            }
            if (BilibiliDynamicCompose.update(root, config)) {
                releaseToolbar()
                return
            }
            val bar = find(root) { name(it) == "fo_app_bar" && it.isShown } as? ViewGroup
            val toolbar = (bar?.let { find(it) { view ->
                view.isShown && (name(view) in setOf("nav_top_bar", "toolbar") ||
                    view.javaClass.name == "androidx.appcompat.widget.Toolbar")
            } } ?: find(root) { name(it) in setOf("nav_top_bar", "toolbar") && it.isShown })
            val pager = bar?.parent?.let { parent ->
                (parent as? ViewGroup)?.let { group ->
                    (0 until group.childCount).map { group.getChildAt(it) }
                        .firstOrNull { name(it) == "pager" && it.javaClass.name == "androidx.viewpager.widget.ViewPager" }
                }
            }
            if (toolbar == null) {
                if (row != null || sharedRows.isNotEmpty()) releaseToolbar()
                if (!warned) {
                    warned = true
                    android.util.Log.i("LiquidTabTopBar", "Dynamic page has no supported native Toolbar; retaining its chrome")
                    XposedBridge.log("[LiquidTab][Dynamic] mode=unmatched content=${content?.javaClass?.name}")
                }
                return
            }
            if (row?.view !== toolbar) {
                releaseToolbar()
                appBar = bar
                barBackground = bar?.background
                ornaments = listOfNotNull(
                    find(root) { name(it) == "fo_main_top_layout" },
                    find(root) { name(it) == "tabs_divider" },
                    (content?.parent as? ViewGroup)?.let { parent ->
                        (0 until parent.childCount).map { parent.getChildAt(it) }
                            .firstOrNull { name(it) == "main_top_layout" }
                    },
                ).map { ChromeOrnament(it) }
                row = RowState(toolbar, belowStatusBar = true)
                topChrome = DynamicTopChrome(toolbar, pager)
                android.util.Log.i("LiquidTabTopBar", "Installed native dynamic Toolbar")
                XposedBridge.log("[LiquidTab][Dynamic] mode=fragment-toolbar ${toolbar.javaClass.name}")
            }
            appBar?.let {
                if (it.background != null) { barBackground = it.background; it.background = null }
            }
            ornaments.forEach { it.suppress() }
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            val skin = ornaments.firstOrNull { ornament -> name(ornament.view) == "fo_main_top_layout" }?.view
            val strip = find(root) { name(it) == "dy_app_bar" && it.isShown } as? ViewGroup
            if (mediator?.bar !== strip) {
                mediator?.restore()
                mediator = strip?.let { MediatorChrome(it) }
            }
            topChrome?.placeBlurBehindCategories(mediator?.blurParent)
            mediator?.update(toolbar, config, dark, topChrome?.endInset ?: 0)
            topChrome?.update(strip, config, dark, skin, mediator?.backdrop ?: pager)
        }

        private fun updateSharedHeader(config: GlassConfig): Boolean {
            val source = content ?: return false
            val parent = source.parent as? ViewGroup ?: return false
            val bar = (0 until parent.childCount).map { parent.getChildAt(it) }
                .firstOrNull { it.javaClass.name in appBarClasses && it.isShown && it.height > 0 } as? ViewGroup
                ?: return false
            val nativeRows = (0 until bar.childCount).map { bar.getChildAt(it) }.filter {
                it.isShown && it.height > 0 && (name(it) in setOf("top_bar_collapsible", "top_bar_fixed") ||
                    it.javaClass.name == "androidx.appcompat.widget.Toolbar")
            }
            if (nativeRows.isEmpty()) return false
            if (appBar !== bar || sharedRows.map { it.view } != nativeRows) {
                releaseToolbar()
                appBar = bar
                barBackground = bar.background
                ornaments = (0 until parent.childCount).map { parent.getChildAt(it) }
                    .filter { name(it) == "main_top_layout" }.map { ChromeOrnament(it) }
                nativeRows.forEach {
                    val state = RowState(it)
                    sharedRows += state
                    state.apply()
                    if (state.isCompose) glassRows[it] = true
                }
                XposedBridge.log("[LiquidTab][Dynamic] mode=shared-main-frame ${bar.javaClass.name} rows=${nativeRows.size}")
            }
            if (bar.background != null) { barBackground = bar.background; bar.background = null }
            ornaments.forEach { it.suppress() }
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            val feeds = verticalFeeds(source)
            val skinAlpha = skinAlphaFor(feeds)
            if (sharedBlur?.parent !== parent) {
                sharedBlur?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
                sharedBlur = BilibiliProgressiveBlur(bar.context).also {
                    parent.addView(it, parent.indexOfChild(bar).coerceAtLeast(0),
                        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
                }
            }
            sharedBlur?.let { blur ->
                val parentY = IntArray(2)
                parent.getLocationInWindow(parentY)
                bar.getLocationInWindow(headerPosition)
                val extent = headerPosition[1] + bar.height + (24f * bar.resources.displayMetrics.density).roundToInt()
                if (blur.layoutParams.height != extent) blur.layoutParams = blur.layoutParams.apply { height = extent }
                blur.translationY = -parentY[1].toFloat()
                blur.skin = ornaments.firstOrNull()?.view
                blur.skinAlpha = skinAlpha
                blur.update(dark, source)
            }
            sharedRows.forEach {
                it.maintainBackground()
                it.glass.update(config, dark, source)
                if (source.isDirty) it.glass.refreshBackdrop()
            }
            bar.getLocationInWindow(headerPosition)
            val offset = runCatching {
                val behavior = XposedHelpers.callMethod(bar.layoutParams, "getBehavior")
                XposedHelpers.callMethod(behavior, "getTopAndBottomOffset") as Int
            }.getOrDefault(0)
            val bottom = headerPosition[1] + bar.height - offset + (8f * bar.resources.displayMetrics.density).roundToInt()
            sharedPadding.keys.filter { !it.isAttachedToWindow }.toList().forEach { sharedPadding.remove(it)?.restore() }
            feeds.forEach {
                it.getLocationInWindow(listPosition)
                sharedPadding.getOrPut(it) { FeedPadding(it) }
                    .apply((bottom - listPosition[1]).coerceAtLeast(0), Triple(it.width, it.height, bottom))
            }
            return true
        }

        fun refreshBackdrop() {
            topChrome?.refreshBackdrop()
            row?.glass?.refreshBackdrop()
            sharedRows.forEach { it.glass.refreshBackdrop() }
        }

        fun dispose() {
            BilibiliDynamicCompose.deactivate(root)
            content?.let {
                contentSurfaces.remove(it)
                it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, originalBottom)
                it.requestLayout()
            }
            ownsViewport = false
            releaseToolbar()
        }

        private fun releaseToolbar() {
            sharedBlur?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
            sharedBlur = null
            topChrome?.restore()
            topChrome = null
            mediator?.restore()
            mediator = null
            sharedPadding.values.forEach { it.restore() }
            sharedPadding.clear()
            sharedRows.forEach { glassRows.remove(it.view); it.restore(); it.glass.release() }
            sharedRows.clear()
            row?.restore()
            row?.glass?.release()
            row = null
            appBar?.background = barBackground
            appBar = null
            ornaments.forEach { it.restore() }
            ornaments = emptyList()
        }
    }

    /** Plain native title over system progressive blur; move the existing
     * publish View, including its listeners and controller, into a separate lens. */
    private class DynamicTopChrome(private val toolbar: View, private val pager: View?) {
        private val appBar = toolbar.parent as ViewGroup
        private val parent = appBar.parent as ViewGroup
        private val density = toolbar.resources.displayMetrics.density
        private val blur = BilibiliProgressiveBlur(toolbar.context)
        private val buttons = FrameLayout(toolbar.context)
        private val button = find(toolbar) { name(it) == "fo_publish_menu" }
        private val buttonParent = button?.parent as? ViewGroup
        private val buttonIndex = button?.let { buttonParent?.indexOfChild(it) } ?: 0
        private val buttonParams = button?.layoutParams
        private val originalClip = toolbar.clipToOutline
        private var originalBackground = toolbar.background
        private val buttonElevation = button?.elevation ?: 0f
        private val buttonAmbient = button?.outlineAmbientShadowColor ?: 0
        private val buttonSpot = button?.outlineSpotShadowColor ?: 0
        private val iconTints = mutableMapOf<ImageView, android.content.res.ColorStateList?>()
        private val iconFilters = mutableMapOf<ImageView, android.graphics.ColorFilter?>()
        private val iconColors = mutableMapOf<TextView, android.content.res.ColorStateList>()
        private var appliedIconColor: Int? = null
        private var appliedIconFilter: android.graphics.PorterDuffColorFilter? = null
        private val position = IntArray(2)
        private val parentPosition = IntArray(2)
        private val size = (36f * density).roundToInt()
        private val buttonRow: RowState?
        val endInset: Int get() = if (button?.visibility == View.VISIBLE) size + (8f * density).roundToInt() else 0

        init {
            // Both overlays are siblings of the pager. Blur is behind the native
            // title; only the button's small hit rectangle handles touches.
            parent.addView(blur, parent.indexOfChild(appBar).coerceAtLeast(0), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            parent.addView(buttons, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            buttons.elevation = 24f * density
            buttons.clipChildren = false
            buttons.clipToPadding = false
            if (button != null && buttonParent != null) {
                buttonParent.removeView(button)
                buttons.addView(button, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.RIGHT))
                buttonRow = RowState(button).also { it.apply() }
                button.elevation = 8f * density
                button.outlineAmbientShadowColor = 0x4d000000
                button.outlineSpotShadowColor = 0x66000000
                button.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                        outline.alpha = 1f
                    }
                }
            } else buttonRow = null
            toolbar.background = null
            toolbar.clipToOutline = false
        }

        fun placeBlurBehindCategories(container: ViewGroup?) {
            if (container == null || blur.parent === container) return
            (blur.parent as? ViewGroup)?.removeView(blur)
            container.addView(blur, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            // Native category AppBar keeps its CoordinatorLayout parameters
            // and behavior. Only this independent decoration changes parent.
            blur.elevation = density
        }

        fun update(categories: View?, config: GlassConfig, dark: Boolean, skin: View?, backdrop: View?) {
            if (toolbar.background != null) { originalBackground = toolbar.background; toolbar.background = null }
            toolbar.clipToOutline = false
            toolbar.getLocationInWindow(position)
            parent.getLocationInWindow(parentPosition)
            val extent = position[1] + toolbar.height + (24f * density).roundToInt()
            blur.layoutParams?.let { params ->
                if (params.height != extent) { params.height = extent; blur.layoutParams = params }
            }
            val blurPosition = IntArray(2)
            (blur.parent as? View)?.getLocationInWindow(blurPosition)
            blur.translationY = -blurPosition[1].toFloat()
            blur.update(dark, backdrop)
            blur.skin = skin
            blur.skinAlpha = skinAlphaFor(backdrop?.let { paddingTargets(it, null) }.orEmpty())
            buttons.visibility = if (categories?.isShown == true) View.VISIBLE else View.INVISIBLE
            if (button != null && categories != null) {
                val iconColor = if (dark) Color.WHITE else Color.rgb(45, 46, 50)
                if (appliedIconColor != iconColor) {
                    appliedIconColor = iconColor
                    appliedIconFilter = android.graphics.PorterDuffColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN)
                }
                val pending = ArrayDeque<View>()
                pending.add(button)
                while (pending.isNotEmpty()) {
                    val view = pending.removeFirst()
                    if (view is ImageView) {
                        if (!iconTints.containsKey(view)) iconTints[view] = view.imageTintList
                        if (!iconFilters.containsKey(view)) iconFilters[view] = view.colorFilter
                        if (view.imageTintList?.defaultColor != iconColor) {
                            view.imageTintList = android.content.res.ColorStateList.valueOf(iconColor)
                        }
                        if (view.colorFilter !== appliedIconFilter) view.colorFilter = appliedIconFilter
                    }
                    if (view is TextView) {
                        iconColors.getOrPut(view) { view.textColors }
                        if (view.currentTextColor != iconColor) view.setTextColor(iconColor)
                    }
                    if (view is ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
                }
                categories.getLocationInWindow(position)
                val top = position[1] - parentPosition[1] + (categories.height - size) / 2
                val params = button.layoutParams as FrameLayout.LayoutParams
                if (params.topMargin != top) { params.topMargin = top; button.layoutParams = params }
                buttonRow?.maintainBackground()
                buttonRow?.glass?.update(config, dark, backdrop)
                if (backdrop?.isDirty == true) buttonRow?.glass?.refreshBackdrop()
            }
        }

        fun refreshBackdrop() { blur.invalidate(); buttonRow?.glass?.refreshBackdrop() }

        fun restore() {
            blur.release()
            (blur.parent as? ViewGroup)?.removeView(blur)
            buttonRow?.restore()
            buttonRow?.glass?.release()
            button?.let {
                it.elevation = buttonElevation
                it.outlineAmbientShadowColor = buttonAmbient
                it.outlineSpotShadowColor = buttonSpot
            }
            iconTints.forEach { (view, tint) -> view.imageTintList = tint }
            iconFilters.forEach { (view, filter) -> view.colorFilter = filter }
            iconColors.forEach { (view, colors) -> view.setTextColor(colors) }
            iconTints.clear()
            iconFilters.clear()
            iconColors.clear()
            if (button != null && buttonParent != null && buttonParams != null) {
                buttons.removeView(button)
                buttonParent.addView(button, buttonIndex.coerceAtMost(buttonParent.childCount), buttonParams)
            }
            parent.removeView(buttons)
            toolbar.background = originalBackground
            toolbar.clipToOutline = originalClip
        }
    }

    /** Runtime MediatorFragment owns a padded FrameLayout, a category AppBar
     * and a body with a Material scrolling behavior. All stay in place. */
    private class MediatorChrome(val bar: ViewGroup) {
        private val coordinator = bar.parent as ViewGroup
        private val page = coordinator.parent as ViewGroup
        private val originalTop = page.paddingTop
        private val originalTranslation = bar.translationY
        private val originalZ = bar.translationZ
        private val row = RowState(bar)
        private val body = find(coordinator) { name(it) == "dy_fragment_container" }
        val blurParent: ViewGroup get() = coordinator
        val backdrop: View? get() = body
        private val feeds = mutableMapOf<ViewGroup, FeedPadding>()
        private val tabBackgrounds = mutableMapOf<View, Drawable>()
        private val position = IntArray(2)
        private val target = IntArray(2)
        private val compactTabs = (find(bar) { name(it) == "dy_tab_layout" } as? ViewGroup)
            ?.let { BilibiliFollowingTabs(bar, it) }
        init {
            row.apply()
            bar.translationZ = originalZ + 8f * bar.resources.displayMetrics.density
            body?.let { floatingBodies[it] = true; it.requestLayout() }
        }
        fun update(toolbar: View, config: GlassConfig, dark: Boolean, endInset: Int) {
            (bar.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
                val margin = (12f * bar.resources.displayMetrics.density).roundToInt() + endInset
                if (params.rightMargin != margin) { params.rightMargin = margin; bar.layoutParams = params }
            }
            if (page.paddingTop != 0) page.setPadding(page.paddingLeft, 0, page.paddingRight, page.paddingBottom)
            toolbar.getLocationInWindow(target)
            bar.getLocationInWindow(position)
            val gap = (4f * bar.resources.displayMetrics.density).roundToInt()
            val desired = target[1] + toolbar.height + gap
            val translation = bar.translationY + desired - position[1]
            if (kotlin.math.abs(translation - bar.translationY) >= 1f) bar.translationY = translation
            row.maintainBackground()
            // Native custom tabs paint opaque cards over the category surface.
            // Keep their title, selection state and click owner intact.
            val pending = ArrayDeque<View>()
            pending.add(bar)
            while (pending.isNotEmpty()) {
                val child = pending.removeFirst()
                if (name(child) == "dy_tv_title") {
                    val card = child.parent as? View
                    card?.background?.let { tabBackgrounds[card] = it; card.background = null }
                }
                if (child is ViewGroup) for (i in 0 until child.childCount) pending.add(child.getChildAt(i))
            }
            row.glass.update(config, dark, body)
            compactTabs?.update(config, dark, body)
            if (body?.isDirty == true) row.glass.refreshBackdrop()
            val end = desired + bar.height + gap
            val visible = body?.let { verticalFeeds(it) }.orEmpty()
            feeds.keys.filter { !it.isAttachedToWindow }.toList().forEach { feeds.remove(it)?.restore() }
            visible.forEach {
                it.getLocationInWindow(position)
                feeds.getOrPut(it) { FeedPadding(it) }
                    .apply((end - position[1]).coerceAtLeast(0), Triple(it.width, it.height, end))
            }
        }
        fun restore() {
            compactTabs?.restore()
            feeds.values.forEach { it.restore() }
            feeds.clear()
            tabBackgrounds.forEach { (view, background) -> view.background = background }
            tabBackgrounds.clear()
            body?.let { floatingBodies.remove(it); it.requestLayout() }
            page.setPadding(page.paddingLeft, originalTop, page.paddingRight, page.paddingBottom)
            bar.translationY = originalTranslation
            bar.translationZ = originalZ
            row.restore()
            row.glass.release()
        }
    }

    /** Scrollable content inset; the viewport remains full-height and draws
     * through the padding when the first item is scrolled under the glass. */
    private class FeedPadding(private val view: ViewGroup) {
        init { BilibiliSeamlessCoordinates.registerFeed(view) }
        private val compose = view.javaClass.name == "androidx.compose.ui.platform.ComposeView"
        private val originalTop = view.paddingTop
        private val originalClip = view.clipToPadding
        private var refreshIndicator: RefreshIndicatorOffset? = null
        private var applied = -1
        private var geometry: Triple<Int, Int, Int>? = null
        fun apply(coverage: Int, viewport: Triple<Int, Int, Int>) {
            // Native pull-to-refresh/overscroll can translate the viewport;
            // do not counteract that gesture by changing its padding per frame.
            if (geometry == viewport && (compose || view.paddingTop == applied)) return
            geometry = viewport
            if (refreshIndicator == null) refreshIndicator = RefreshIndicatorOffset.findFor(view)
            refreshIndicator?.apply(view, coverage)
            val top = maxOf(originalTop, coverage)
            if (top == applied && (compose || view.paddingTop == top)) return
            applied = top
            if (compose) {
                BilibiliComposeInsets.set(view, coverage)
                return
            }
            view.clipToPadding = false
            view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
        }
        fun restore() {
            refreshIndicator?.restore()
            refreshIndicator = null
            BilibiliSeamlessCoordinates.removeFeed(view)
            if (compose) {
                BilibiliComposeInsets.remove(view)
                return
            }
            view.setPadding(view.paddingLeft, originalTop, view.paddingRight, view.paddingBottom)
            view.clipToPadding = originalClip
        }
    }

    /** Move only the native spinner; offset setters reset an in-flight refresh. */
    private class RefreshIndicatorOffset(private val host: ViewGroup, private val indicator: View) {
        private val originalTranslation = indicator.translationY
        private val feedPosition = IntArray(2)
        private val hostPosition = IntArray(2)

        fun apply(feed: View, coverage: Int) {
            feed.getLocationInWindow(feedPosition)
            host.getLocationInWindow(hostPosition)
            val inset = (feedPosition[1] + coverage - hostPosition[1]).coerceAtLeast(0)
            indicator.translationY = originalTranslation + inset
        }

        fun restore() { indicator.translationY = originalTranslation }

        companion object {
            fun findFor(feed: View): RefreshIndicatorOffset? {
                var ancestor = feed.parent as? ViewGroup
                while (ancestor != null) {
                    val host = ancestor
                    val supported = generateSequence(host.javaClass as Class<*>?) { it.superclass }.any {
                        it.name == "tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout" ||
                            it.name == "androidx.swiperefreshlayout.widget.SwipeRefreshLayout"
                    }
                    if (supported) {
                        // Exact native indicator classes from the 9.16.1 APK.
                        val indicator = (0 until host.childCount).map { host.getChildAt(it) }.firstOrNull {
                            it.javaClass.name in setOf("tv.danmaku.bili.widget.swiperefresh.b",
                                "androidx.swiperefreshlayout.widget.a",
                                "androidx.swiperefreshlayout.widget.CircleImageView")
                        } ?: return null
                        return RefreshIndicatorOffset(host, indicator)
                    }
                    ancestor = host.parent as? ViewGroup
                }
                return null
            }
        }
    }

    private fun paddingTargets(source: View, knownPager: View?): List<ViewGroup> {
        val pager = (knownPager ?: find(source) {
            name(it) == "pager" && it.isShown && it.javaClass.name in setOf(
                "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager",
                "androidx.viewpager2.widget.ViewPager2",
            )
        }) as? ViewGroup ?: return verticalFeeds(source)
        val pageParent = if (pager.javaClass.name == "androidx.viewpager2.widget.ViewPager2") {
            (0 until pager.childCount).map { pager.getChildAt(it) }
                .firstOrNull { it is ViewGroup } as? ViewGroup
        } else pager
        if (pageParent == null) return emptyList()
        val viewport = Rect()
        if (!pager.getGlobalVisibleRect(viewport)) return emptyList()
        val rect = Rect()
        return (0 until pageParent.childCount).mapNotNull { pageParent.getChildAt(it) as? ViewGroup }
            .filter { page ->
                val decor = runCatching {
                    page.layoutParams.javaClass.getField("isDecor").getBoolean(page.layoutParams)
                }.getOrDefault(false)
                !decor && page.isShown && page.height >= pager.height * 0.5f &&
                    page.getGlobalVisibleRect(rect) && rect.width() >= viewport.width() * 0.7f
            }.flatMap { page ->
                // Native scrolling content owns its inset. Unknown non-lazy
                // page roots retain the conservative viewport fallback.
                verticalFeeds(page).ifEmpty { listOf(page) }
            }
    }

    private fun skinAlphaFor(feeds: List<ViewGroup>): Int {
        val visible = feeds.filter { it.isShown }
        if (visible.isEmpty()) return 96
        return if (visible.any { feed ->
            // ComposeView is only a wrapper; AndroidComposeView owns the native
            // scroll semantics used by canScrollVertically.
            fun canScrollUp(view: View): Boolean = view.canScrollVertically(-1) ||
                (view is ViewGroup && (0 until view.childCount).any {
                    val child = view.getChildAt(it)
                    child.isShown && canScrollUp(child)
                })
            if (feed.javaClass.name == "androidx.compose.ui.platform.ComposeView") canScrollUp(feed)
            else feed.canScrollVertically(-1)
        }) 96 else 255
    }

    private fun verticalFeeds(source: View): List<ViewGroup> {
        val result = mutableListOf<ViewGroup>()
        val sourceRect = Rect()
        if (!source.getGlobalVisibleRect(sourceRect)) return result
        val visibleRect = Rect()
        val stack = ArrayDeque<View>()
        stack.add(source)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 4_000) {
            val view = stack.removeLast()
            if (!view.isShown) continue
            if (view is ViewGroup) {
                val classes = generateSequence(view.javaClass as Class<*>?) { it.superclass }.map { it.name }.toSet()
                val recycler = "androidx.recyclerview.widget.RecyclerView" in classes
                val scrollContainer = view is ScrollView || "androidx.core.widget.NestedScrollView" in classes
                val compose = "androidx.compose.ui.platform.ComposeView" in classes
                if ((recycler || scrollContainer || compose) && view.width >= source.width * 0.8f && view.height >= source.height * 0.6f &&
                    view.getGlobalVisibleRect(visibleRect) &&
                    visibleRect.width() >= sourceRect.width() * 0.7f &&
                    visibleRect.height() >= sourceRect.height() * 0.5f) {
                    val vertical = scrollContainer || compose || runCatching {
                        val manager = XposedHelpers.callMethod(view, "getLayoutManager")
                        XposedHelpers.callMethod(manager, "canScrollVertically") == true
                    }.getOrDefault(false)
                    if (vertical) { result += view; continue }
                }
                for (i in view.childCount - 1 downTo 0) stack.add(view.getChildAt(i))
            }
        }
        return result
    }

    private class RowState(val view: View, private val belowStatusBar: Boolean = false) {
        val isCompose = name(view) in setOf("top_bar_collapsible", "top_bar_fixed")
        val glass = BilibiliTopBarGlass(view)
        private var background = view.background
        private val outline = view.outlineProvider
        private val clipped = view.clipToOutline
        private val params = view.layoutParams as? ViewGroup.MarginLayoutParams
        private val margins = params?.let { intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin) }

        fun apply() {
            glass.contentTopInset = if (belowStatusBar) view.paddingTop else 0
            view.background = glass
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val top = if (belowStatusBar) view.paddingTop else 0
                    outline.setRoundRect(0, top, view.width, view.height, (view.height - top) / 2f)
                }
            }
            view.clipToOutline = true
            params?.let {
                val density = view.resources.displayMetrics.density
                it.leftMargin = (12f * density).roundToInt()
                it.rightMargin = it.leftMargin
                it.topMargin = (4f * density).roundToInt()
                it.bottomMargin = it.topMargin
                view.layoutParams = it
            }
        }

        fun restore() {
            view.background = background
            view.outlineProvider = outline
            view.clipToOutline = clipped
            if (params != null && margins != null) {
                params.setMargins(margins[0], margins[1], margins[2], margins[3])
                view.layoutParams = params
            }
            view.invalidate()
        }

        fun maintainBackground() {
            glass.contentTopInset = if (belowStatusBar) view.paddingTop else 0
            if (view.background === glass) return
            background = view.background
            view.background = glass
        }
    }

    /** Legacy HomeFragmentV2's category row belongs to the content subtree,
     * not the outer app bar. Its pager must become a sibling backdrop. */
    private class CategoryState(val view: ViewGroup) {
        val row = RowState(view)
        private val translation = view.translationY
        private val z = view.translationZ
        private val position = IntArray(2)
        private val barPosition = IntArray(2)
        private val ornaments = (0 until view.childCount).map { view.getChildAt(it) }
            .filter { it is ImageView || name(it) == "divider" }
            .map { ChromeOrnament(it) }
        private val pager = (view.parent as? ViewGroup)?.let { parent ->
            (0 until parent.childCount).map { parent.getChildAt(it) }.firstOrNull {
                name(it) == "pager" &&
                    it.javaClass.name == "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager"
            }
        }
        val pageViewport: View? get() = pager
        private val params = pager?.layoutParams
        private val topToTop = params?.javaClass?.getField("topToTop")
        private val topToBottom = params?.javaClass?.getField("topToBottom")
        private val originalTopToTop = topToTop?.getInt(params)
        private val originalTopToBottom = topToBottom?.getInt(params)
        private var applied = false
        val isApplied: Boolean get() = applied
        val skin: View? get() = ornaments.firstOrNull { it.view is ImageView }?.view

        fun apply(bar: View) {
            if (pager == null || params == null || topToTop == null || topToBottom == null) return
            if (!applied) {
                applied = true
                row.apply()
                view.translationZ = z + 8f * view.resources.displayMetrics.density
                topToTop.setInt(params, 0)
                topToBottom.setInt(params, -1)
                pager.layoutParams = params
            }
            // Re-scan isn't needed: the native fragment retains these exact
            // views and changes their visibility, drawable and alpha on switch.
            ornaments.forEach { it.suppress() }
            // Keep the category row below the native search row while its
            // sibling pager now fills the viewport behind both glass rows.
            bar.getLocationInWindow(barPosition)
            view.getLocationInWindow(position)
            val desired = barPosition[1] + bar.height + 4f * view.resources.displayMetrics.density
            val next = view.translationY + desired - position[1]
            if (kotlin.math.abs(view.translationY - next) >= 1f) view.translationY = next
        }

        fun restore() {
            if (!applied) return
            applied = false
            row.restore()
            view.translationY = translation
            view.translationZ = z
            ornaments.forEach { it.restore() }
            if (params != null && originalTopToTop != null && originalTopToBottom != null) {
                topToTop?.setInt(params, originalTopToTop)
                topToBottom?.setInt(params, originalTopToBottom)
                pager?.layoutParams = params
            }
        }
    }

    private class ChromeOrnament(val view: View) {
        var nativeAlpha = view.alpha
        var writing = false
        fun suppress() {
            suppressedOrnaments[view] = this
            if (view.alpha == 0f) return
            writing = true
            try { view.alpha = 0f } finally { writing = false }
        }
        fun restore() {
            suppressedOrnaments.remove(view)
            view.alpha = nativeAlpha
        }
    }

    private fun name(view: View): String? = runCatching {
        if (view.id == View.NO_ID) null else view.resources.getResourceEntryName(view.id)
    }.getOrNull()

    private fun find(root: View, predicate: (View) -> Boolean): View? {
        val stack = ArrayDeque<View>()
        stack.add(root)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 4_000) {
            val view = stack.removeLast()
            if (predicate(view)) return view
            if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) stack.add(view.getChildAt(i))
        }
        return null
    }
}
