package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RenderNode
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
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Home and the search page share one foreground recording contract: the row's
 * dispatchDraw is captured into a RenderNode, then replayed with the moving
 * capsules transformed. Keeping both behind one interface means one hook, one
 * canvas swap and identical motion for native and Compose headers alike.
 */
internal interface BilibiliInkRecorder {
    fun beginForeground(canvas: Canvas): Canvas?
    fun finishForeground(canvas: Canvas, draw: Boolean)
    fun refreshBackdrop()
}

/** Supported APKs keep native app-bar rows as owners of input and Compose state. */
internal object BilibiliTopBarHooks {
    private const val MAIN_ACTIVITY = "tv.danmaku.bili.MainActivityV2"
    /** The search entry is a separate Activity, so the home session never sees its header. */
    private const val SEARCH_ACTIVITY_SUFFIX = "BiliMainSearchActivity"
    private val appBarClasses = setOf(
        "tv.danmaku.bili.home.widget.top.HomeAppBarLayout",
        "tv.danmaku.bili.ui.main2.widget.HomeAppBarLayout",
    )
    private val pagerClassNames = setOf(
        "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager",
        "androidx.viewpager.widget.ViewPager",
        "androidx.viewpager2.widget.ViewPager2",
    )
    private enum class FeedKind { RECYCLER, SCROLL, COMPOSE, ADAPTER_LIST, OTHER }
    private val feedClassKinds = HashMap<Class<*>, FeedKind>()
    private val sessions = WeakHashMap<Activity, TopBarSession>()
    private val searchSessions = WeakHashMap<Activity, BilibiliSearchPage>()
    private val glassRows = WeakHashMap<View, Boolean>()
    private val inkRows = WeakHashMap<View, BilibiliInkRecorder>()
    private val contentSurfaces = WeakHashMap<View, Boolean>()
    private val floatingBodies = WeakHashMap<View, Boolean>()
    private val suppressedOrnaments = WeakHashMap<View, ChromeOrnament>()
    private val drawingRow = ThreadLocal<View?>()
    /** A host may override dispatchDraw; the super call then re-enters this
     *  hook for the SAME view. Only the outer frame owns the recording. */
    private val dispatchStack = ThreadLocal<ArrayList<View>>()
    private val hookedDispatch = HashSet<Class<*>>()
    private var dispatchHook: XC_MethodHook? = null
    private var installed = false

    fun onSkinChanged() {
        BilibiliDynamicCompose.onSkinChanged()
        sessions.keys.toList().forEach { it.window?.decorView?.postInvalidateOnAnimation() }
        searchSessions.keys.toList().forEach { it.window?.decorView?.postInvalidateOnAnimation() }
    }

    private fun onHomeKeywordChanged(row: View) {
        (inkRows[row] as? BilibiliSegmentedTopBar)?.refreshGeometry()
        row.postInvalidateOnAnimation()
    }

    /**
     * Register a row for the shared foreground recording hook. The global
     * ViewGroup hook covers the common case; a host subclass that declares its
     * own dispatchDraw is hooked once, on demand, with the same callback.
     */
    internal fun registerInk(view: View, recorder: BilibiliInkRecorder?) {
        if (recorder == null) {
            inkRows.remove(view)
            return
        }
        if (inkRows[view] === recorder) return
        inkRows[view] = recorder
        val hook = dispatchHook ?: return
        val declaring = generateSequence(view.javaClass as Class<*>?) { it.superclass }
            .firstOrNull { type ->
                runCatching { type.getDeclaredMethod("dispatchDraw", Canvas::class.java) }.isSuccess
            }
        if (declaring == null || declaring === ViewGroup::class.java ||
            !hookedDispatch.add(declaring)) return
        runCatching { XposedBridge.hookAllMethods(declaring, "dispatchDraw", hook) }
    }

    /** Only the search-entry Activity owns the flat three-control header. */
    fun isBiliSearchActivity(name: String): Boolean = name.endsWith(SEARCH_ACTIVITY_SUFFIX)

    fun install(param: XC_LoadPackage.LoadPackageParam) {
        if (installed || param.packageName != "tv.danmaku.bili") return
        installed = true
        for ((name, install) in listOf<Pair<String, () -> Unit>>(
                "foreground-contrast" to {
                    BilibiliTopBarContrast.install(param.classLoader)
                    BilibiliHomeKeywordContrast.onKeywordChanged = ::onHomeKeywordChanged
                },
                "comment" to { BilibiliCommentInputHooks.install(param) },
                "playback" to { BilibiliPlaybackHeaderHooks.install(param.classLoader) },
                "favorites" to { BilibiliFavoritesTopBarHooks.install() },
                "seamless" to { BilibiliSeamlessCoordinates.install(param.classLoader) },
                "compose-insets" to { BilibiliComposeInsets.install(param.classLoader) },
                "search-filter" to {
                    BilibiliSearchFilterPopup.install { activity, panel ->
                        val session = activity?.let(searchSessions::get)?.takeIf { it.acceptsFilterPopup }
                            ?: searchSessions.values.firstOrNull { it.acceptsFilterPopup && it.ownsFilterPanel(panel) }
                            ?: searchSessions.values.filter { it.acceptsFilterPopup }.singleOrNull()
                        session?.openFilterPopup(panel)
                    }
                },
                "dynamic" to { BilibiliDynamicCompose.install(param.classLoader) })) {
            runCatching(install).onFailure {
                if (name != "playback") XposedBridge.log("[LiquidTab][Bilibili] $name hooks unavailable: $it")
            }
        }
        runCatching {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/view/View;")
        }
        // HomeFragmentV2 re-shows/fades its category background on every page
        // selection. Preserve the requested alpha for restoration, but keep
        // only our registered decorative views transparent while glass owns it.
        XposedBridge.hookAllMethods(View::class.java, "setAlpha", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (suppressedOrnaments.isEmpty()) return
                val view = param.thisObject as? View ?: return
                val ornament = suppressedOrnaments[view] ?: return
                val alpha = param.args.firstOrNull() as? Float ?: return
                if (!ornament.writing && ornament.nativeAlpha != alpha) {
                    ornament.nativeAlpha = alpha
                    view.postInvalidateOnAnimation()
                }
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
            // Cached bottom inset (9.16.1 c / 9.17.0 b), populated from status-bar
            // height by the native onMeasureChild. Zero only during our full-
            // height measurement, avoiding a padding toggle on every traversal.
            val bottomInset = scrollingBehavior.declaredFields.single {
                !java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == Integer.TYPE
            }.apply { isAccessible = true }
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
            val declaring = generateSequence(materialScrolling) { it.superclass }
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
        val dispatchHook = object : XC_MethodHook() {
            private val captures = WeakHashMap<MethodHookParam, Pair<BilibiliInkRecorder, Canvas>>()

            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val recorder = if (inkRows.isEmpty()) null else inkRows[view]
                if (recorder != null) {
                    val stack = dispatchStack.get() ?: ArrayList<View>(4).also { dispatchStack.set(it) }
                    val nested = stack.contains(view)
                    stack.add(view)
                    if (nested) return
                }
                if (glassRows.isNotEmpty() && glassRows[view] == true) drawingRow.set(view)
                BilibiliTopBarContrast.begin(view)
                recorder ?: return
                val canvas = param.args.firstOrNull() as? Canvas ?: return
                val recording = recorder.beginForeground(canvas) ?: return
                captures[param] = recorder to canvas
                param.args[0] = recording
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                if (inkRows.isNotEmpty() && inkRows[view] != null) {
                    val stack = dispatchStack.get()
                    if (stack.isNullOrEmpty() || stack.lastOrNull() !== view) return
                    stack.removeAt(stack.lastIndex)
                    if (stack.contains(view)) return   // nested super call; outer owns the frame
                }
                try {
                    if (captures.isNotEmpty()) {
                        captures.remove(param)?.let { (recorder, canvas) ->
                            param.args[0] = canvas
                            recorder.finishForeground(canvas, draw = param.throwable == null)
                        }
                    }
                } finally {
                    if (drawingRow.get() === param.thisObject) drawingRow.remove()
                    BilibiliTopBarContrast.end(view)
                }
            }
        }
        this.dispatchHook = dispatchHook
        hookedDispatch.add(ViewGroup::class.java)
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchDraw", dispatchHook)
        val drawHook = runCatching {
            val backgroundDraw = BilibiliApkContract.backgroundDraw(param.classLoader)
            XposedBridge.hookAllMethods(backgroundDraw.declaringClass, backgroundDraw.name, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val scope = param.args.firstOrNull() ?: return
                    if (BilibiliCommentCompose.suppressBackground() || BilibiliDynamicCompose.suppressBackground(scope) ||
                        BilibiliPlaybackHeaderHooks.suppressBackground(scope)) {
                        XposedHelpers.callMethod(scope, "drawContent")
                        param.setResult(null)
                        return
                    }
                    val row = drawingRow.get() ?: return
                    val size = runCatching {
                        XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
                    }.getOrNull() ?: return
                    val width = Float.fromBits((size ushr 32).toInt())
                    val height = Float.fromBits(size.toInt())
                    val tolerance = row.resources.displayMetrics.density * 2f
                    val wholeRow = width >= row.width - tolerance && height >= row.height - tolerance
                    val split = inkRows[row] as? BilibiliSegmentedTopBar
                    if (!wholeRow && split?.suppressSearchBackground(scope, width, height) != true) return
                    runCatching { XposedHelpers.callMethod(scope, "drawContent") }
                        .onSuccess { param.setResult(null) }
                }
            }).isNotEmpty()
        }.getOrDefault(false)

        // Install the search observers during onCreate (after setContentView),
        // before the first traversal. The first pre-draw then has measured
        // views, so the enter animation never draws the stock header. Registering
        // only in onPostResume left a 1-3 frame window of native chrome.
        XposedBridge.hookAllMethods(Activity::class.java, "onCreate", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity)) return
                if (isBiliSearchActivity(activity.javaClass.name)) {
                    searchSessions.getOrPut(activity) { BilibiliSearchPage(activity) }.prepare()
                }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity)) return
                val name = activity.javaClass.name
                if (name == MAIN_ACTIVITY) {
                    sessions.getOrPut(activity) { TopBarSession(activity, drawHook) }.start()
                } else if (isBiliSearchActivity(name)) {
                    searchSessions.getOrPut(activity) { BilibiliSearchPage(activity) }.start()
                }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onPause", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let {
                    sessions[it]?.pause()
                    searchSessions[it]?.pause()
                }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onEnterAnimationComplete", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let {
                    sessions[it]?.onTransitionComplete()
                    searchSessions[it]?.onTransitionComplete()
                }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let {
                    sessions.remove(it)?.dispose()
                    searchSessions.remove(it)?.dispose()
                }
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
        private var decoration: ChromeOrnament? = null
        private var appBarBackground: Drawable? = null
        private var behavior: Any? = null
        private var originalOverlap = 0
        private var active = false
        private var loggedMissing = false
        private var failed = false
        private val rows = mutableListOf<RowState>()
        private var category: CategoryState? = null
        private var homeBlur: BilibiliProgressiveBlur? = null
        private var homeBlurEffect: View? = null
        private val homeSkinOrigins = WeakHashMap<View, Point>()
        private val homeSkinWindowSize = Point()
        private var lastHomeBarY = Int.MIN_VALUE
        private var categoryMotionUntil = 0L
        private var dynamic: DynamicState? = null
        private var nativeStatusBarAppearance: Int? = null
        private var appliedStatusBarAppearance: Int? = null
        private var nativeLegacyStatusBar: Int? = null
        private var appliedLegacyStatusBar: Int? = null
        private val followingId = activity.resources.getIdentifier("following_home_container", "id", activity.packageName)
        private var nextFeedScan = 0L
        private var visibleFeeds = emptyList<ViewGroup>()
        private val feedPadding = mutableMapOf<ViewGroup, FeedPadding>()
        private var sourcePadding: IntArray? = null
        private var cachedPagerBackdrop: WeakReference<View>? = null
        private val parentPosition = IntArray(2)
        private val rootPosition = IntArray(2)
        private val feedPosition = IntArray(2)

        fun start() {
            resumed = true
            nextScan = 0L
            nextFeedScan = 0L
            root.invalidate()
            if (running) return
            running = true
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.viewTreeObserver.addOnScrollChangedListener(this)
            root.viewTreeObserver.addOnGlobalLayoutListener(this)
            root.invalidate()
            startColdStartTicks()
        }

        override fun onPreDraw(): Boolean {
            runUpdate()
            return true
        }

        private fun runUpdate() {
            // Keep the outgoing/returning card's layout identical to the one
            // captured by the system. Temporary visibility is not page removal.
            if (failed || !resumed || activity.isActivityTransitionRunning) {
                BilibiliSeamlessCoordinates.refresh(root)
                return
            }
            runCatching { update(); updateStatusBarAppearance() }.onFailure {
                failed = true
                dynamic?.dispose()
                dynamic = null
                restore()
                android.util.Log.w("LiquidTabTopBar", "Native top bar retained", it)
            }
            BilibiliSeamlessCoordinates.refresh(root)
        }

        /**
         * Cold start produces one traversal and then the home tree stays
         * static: OnPreDraw is never called again, so updateFeedPadding()
         * gets no second chance and the scrollable inset only appears after
         * the first manual swipe. Re-run the very same update path for a few
         * frames after resume, then leave the settled page alone.
         *
         * This changes only *when* the existing inset is installed. The inset
         * is still the feed's own paddingTop with clipToPadding=false: no new
         * padding, no ancestor padding, no fixed viewport.
         */
        private fun startColdStartTicks() {
            val startedAt = SystemClock.uptimeMillis()
            val tick = object : Runnable {
                override fun run() {
                    if (!running || !resumed || failed || !root.isAttachedToWindow) return
                    runUpdate()
                    feedPadding.values.forEach { runCatching { it.ensureTop() } }
                    val now = SystemClock.uptimeMillis()
                    val elapsed = now - startedAt
                    // Let the chrome settle before declaring the inset done,
                    // otherwise a half-measured header would stop the ticks.
                    val insetApplied = feedPadding.keys.any { it.paddingTop > 0 }
                    if ((insetApplied && elapsed >= 1_200L) || elapsed >= 3_000L) {
                        return
                    }
                    runCatching { root.postDelayed(this, 64L) }
                }
            }
            runCatching { root.post(tick) }
        }

        fun pause() {
            resumed = false
            restoreStatusBarAppearance()
        }

        fun onTransitionComplete() {
            if (running && resumed) {
                nextScan = 0L
                nextFeedScan = 0L
                root.invalidate()
            }
        }

        @Suppress("DEPRECATION")
        private fun updateStatusBarAppearance() {
            if (!active && dynamic?.hasHeader != true) {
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
            val dark = topBarDark(config, root)
            // LIGHT_STATUS_BARS means dark foreground icons on a light surface.
            val desired = if (dark) 0 else mask
            val legacyMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val flags = root.systemUiVisibility
            val legacy = flags and legacyMask
            if (nativeLegacyStatusBar == null || legacy != appliedLegacyStatusBar) nativeLegacyStatusBar = legacy
            val desiredLegacy = if (dark) 0 else legacyMask
            if (legacy != desiredLegacy) root.systemUiVisibility = (flags and legacyMask.inv()) or desiredLegacy
            appliedLegacyStatusBar = desiredLegacy
            if (controller.systemBarsAppearance and mask != desired) controller.setSystemBarsAppearance(desired, mask)
            appliedStatusBarAppearance = desired
        }

        @Suppress("DEPRECATION")
        private fun restoreStatusBarAppearance() {
            val original = nativeStatusBarAppearance ?: return
            val controller = activity.window.insetsController
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val ownsAppearance = controller != null && controller.systemBarsAppearance and mask == appliedStatusBarAppearance
            val legacyMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val flags = root.systemUiVisibility
            val legacy = nativeLegacyStatusBar
            if (legacy != null && flags and legacyMask == appliedLegacyStatusBar && flags and legacyMask != legacy) {
                root.systemUiVisibility = (flags and legacyMask.inv()) or legacy
            }
            if (controller != null && ownsAppearance) {
                controller.setSystemBarsAppearance(original, mask)
            }
            nativeLegacyStatusBar = null
            appliedLegacyStatusBar = null
            nativeStatusBarAppearance = null
            appliedStatusBarAppearance = null
        }

        override fun onGlobalLayout() {
            if (!resumed) return
            // A newly attached app bar is eligible in this traversal; do not
            // wait for the next polling interval after a real layout change.
            nextScan = 0L
            nextFeedScan = 0L
            cachedPagerBackdrop = null
            rows.forEach { it.refreshHomeGeometry() }
            category?.row?.refreshHomeGeometry()
            root.invalidate()
        }

        private fun update() {
            val now = SystemClock.uptimeMillis()
            if (now >= nextConfigRead) {
                nextConfigRead = now + 2_000L
                // Existing reader has its own cache; fresh IPC stays off the frame thread.
                BilibiliConfigSync.refresh(activity) {
                    if (running && it != null && config != it) { config = it; root.invalidate() }
                }
            }
            val following = root.findViewById<ViewGroup>(followingId)?.takeIf { it.isShown }
            if (following != null) {
                // Native tab selection has already removed its old home inset.
                // Do not write the saved home bottom padding back over that.
                restoreAppearance(restoreSourcePadding = false)
                if (!config.enabled || !config.pageHooks.followingTopBarEnabled) {
                    val previous = dynamic
                    previous?.dispose()
                    dynamic = null
                    if (previous?.root !== following) BilibiliDynamicCompose.deactivate(following)
                    return
                }
                if (dynamic?.root !== following) {
                    dynamic?.dispose()
                    dynamic = DynamicState(following)
                }
                dynamic?.update(config)
                return
            }
            dynamic?.dispose()
            dynamic = null
            if (!config.enabled || !config.pageHooks.homeTopBarEnabled) {
                restoreAppearance()
                return
            }
            if (appBar?.isAttachedToWindow != true || scene?.isAttachedToWindow != true) {
                restore()
                if (now < nextScan) return
                nextScan = now + 500L
                if (!discover()) return
            }
            val bar = appBar ?: return
            val source = scene ?: return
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
            decoration?.suppress()
            category?.apply(bar)
            bar.getLocationInWindow(parentPosition)
            val barY = parentPosition[1]
            if (lastHomeBarY != barY) {
                lastHomeBarY = barY
                categoryMotionUntil = now + 250L
            }
            val collapseOffset = runCatching {
                val barBehavior = XposedHelpers.callMethod(bar.layoutParams, "getBehavior")
                XposedHelpers.callMethod(barBehavior, "getTopAndBottomOffset") as Int
            }.getOrDefault(0)
            val expandedBarBottom = barY + bar.height - collapseOffset
            updateFeedPadding(bar, expandedBarBottom)
            // The pager is a sibling of legacy category chrome and remains
            // valid across RecyclerView, nested-scroll, Web and loading pages.
            val backdrop = category?.pageViewport?.takeIf { it.isAttachedToWindow && it.isShown }
                ?: cachedPagerBackdrop?.get()?.takeIf { it.isAttachedToWindow && it.isShown && isDescendant(source, it) }
                ?: find(source) { view ->
                    name(view) == "pager" && view.isShown && view.javaClass.name in pagerClassNames
                }?.also { cachedPagerBackdrop = WeakReference(it) }
            val dark = topBarDark(config, root)
            val skinAlpha = skinAlphaFor(visibleFeeds)
            updateHomeBlur(bar, backdrop, dark, skinAlpha, expandedBarBottom, collapseOffset)
            val trackCategoryMotion = now < categoryMotionUntil
            val categoryRow = category?.takeIf { it.isApplied }?.row
            val categoryLeadingX = categoryRow?.categoryLeadingInWindow(parentPosition)
                ?: rows.firstNotNullOfOrNull { it.categoryLeadingInWindow(parentPosition) }
            val blur = homeBlur?.takeIf {
                categoryRow?.view?.isShown == true || rows.any { row -> row.view.isShown }
            }
            val sampled = blur?.sampleForGlass(config)
            val glassBackdrop = if (sampled == null) backdrop else blur
            rows.forEach {
                BilibiliTopBarContrast.register(
                    it.view,
                    dark,
                    homeCompose = it.isHomeActionRow && it.isCompose,
                    homeAction = it.isHomeActionRow,
                )
                it.updateHomeSurface(config, dark, glassBackdrop, trackCategoryMotion,
                    recording = sampled, leadingWindowX = if (it.isHomeActionRow) categoryLeadingX else null)
            }
            categoryRow?.let {
                BilibiliTopBarContrast.register(it.view, dark)
                it.updateHomeSurface(config, dark, glassBackdrop, trackCategoryMotion, recording = sampled)
            }
        }

        private fun updateHomeBlur(
            bar: ViewGroup, backdrop: View?, dark: Boolean, skinAlpha: Int,
            expandedBarBottom: Int, collapseOffset: Int,
        ) {
            // Legacy categories live beside the pager inside content. Put blur
            // in that same parent below their raised chrome, so native labels
            // are not sampled/blurred by an overlay in the outer frame.
            val parent = (category?.view?.parent as? ViewGroup) ?: (bar.parent as? ViewGroup) ?: return
            if (homeBlur?.parent !== parent) {
                removeHomeBlur()
                val effect = View(bar.context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val overlay = BilibiliProgressiveBlur(bar.context, "home", nativeEffectHost = effect)
                val index = if (parent === bar.parent) parent.indexOfChild(bar).coerceAtLeast(0) else parent.childCount
                if (parent !== bar.parent) {
                    overlay.elevation = bar.resources.displayMetrics.density
                    effect.elevation = overlay.elevation
                }
                parent.addView(effect, index, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
                parent.addView(overlay, index + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
                homeBlurEffect = effect
                homeBlur = overlay
            }
            val overlay = homeBlur ?: return
            if (homeSkinWindowSize.x != root.width || homeSkinWindowSize.y != root.height) {
                homeSkinOrigins.clear()
                homeSkinWindowSize.set(root.width, root.height)
            }
            val primarySkin = decoration?.takeIf { it.canProjectSkin() }
            val ornament = primarySkin ?: category?.skin
            val skin = ornament?.view
            val skinOrigin = skin?.let { decoration ->
                homeSkinOrigins.getOrPut(decoration) {
                    decoration.getLocationInWindow(parentPosition)
                    // Legacy skins are children of the collapsing category row.
                    val offset = if (primarySkin == null) collapseOffset else 0
                    Point(parentPosition[0], parentPosition[1] - offset)
                }
            }
            val skinBottom = if (skin != null && skinOrigin != null) skinOrigin.y + skin.height else 0
            // The legacy second row sits outside the app bar and must fit in the recorded layer too.
            val expandedCategoryBottom = category?.takeIf { it.isApplied }?.view?.takeIf { it.isShown }?.let {
                it.getLocationInWindow(parentPosition)
                parentPosition[1] + it.height - collapseOffset
            } ?: expandedBarBottom
            val extent = maxOf(skinBottom, maxOf(expandedBarBottom, expandedCategoryBottom) +
                (24f * bar.resources.displayMetrics.density).roundToInt())
            homeBlurEffect?.let { effect ->
                if (effect.layoutParams.height != extent) {
                    effect.layoutParams = effect.layoutParams.apply { height = extent }
                }
                effect.getLocationInWindow(parentPosition)
                val shift = collapseOffset - parentPosition[1]
                if (shift != 0) effect.translationY += shift
            }
            val recordingHeight = extent + maxOf(0, collapseOffset)
            overlay.layoutParams?.let { params ->
                if (params.height != recordingHeight) { params.height = recordingHeight; overlay.layoutParams = params }
            }
            overlay.getLocationInWindow(parentPosition)
            if (parentPosition[1] != 0) overlay.translationY -= parentPosition[1].toFloat()
            overlay.setBlurViewport(collapseOffset, extent)
            overlay.skin = skin
            overlay.skinWindowOrigin = skinOrigin
            overlay.skinViewAlpha = ornament?.nativeAlpha ?: 0f
            overlay.skinAlpha = skinAlpha
            overlay.applyTopBlurConfig(config.searchBlur, dark)
            overlay.update(dark, backdrop)
        }

        private fun updateFeedPadding(bar: ViewGroup, expandedBarBottom: Int) {
            root.getLocationInWindow(rootPosition)
            val statusBar = root.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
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
                    coverage, Triple(feed.width, feed.height, headerBottom - rootPosition[1]), headerBottom,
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
            val bar = find(root) { it.javaClass.name in appBarClasses && it.isShown } as? ViewGroup ?: return false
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
                .firstOrNull { name(it) == "main_top_layout" }?.let(::ChromeOrnament)
            nativeRows.forEach { rows += RowState(it, split = homeSplit(it)) }
            return true
        }

        override fun onScrollChanged() {
            if (!resumed) return
            // ViewPager changes its visible page by scrolling, without always
            // requesting a new layout (including programmatic tab selection).
            nextFeedScan = 0L
            dynamic?.refreshBackdrop()
            if (active) {
                homeBlur?.invalidate()
                rows.forEach { it.refreshHomeSurface() }
                category?.row?.refreshHomeSurface()
            }
        }

        private fun removeHomeBlur() {
            homeBlur?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
            homeBlur = null
            homeBlurEffect?.let { (it.parent as? ViewGroup)?.removeView(it) }
            homeBlurEffect = null
        }

        private fun restoreAppearance(restoreSourcePadding: Boolean = true) {
            removeHomeBlur()
            lastHomeBarY = Int.MIN_VALUE
            categoryMotionUntil = 0L
            if (!active) return
            active = false
            rows.forEach { glassRows.remove(it.view); it.restore() }
            decoration?.restore()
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
            rows.forEach { it.release() }
            rows.clear()
            category?.row?.release()
            category = null
            appBar = null
            scene = null
            homeSkinOrigins.clear()
            sourcePadding = null
            decoration = null
            behavior = null
            cachedPagerBackdrop = null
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
        private val parentY = IntArray(2)
        private val headerPosition = IntArray(2)
        private val listPosition = IntArray(2)
        private var mediator: MediatorChrome? = null
        private var topChrome: DynamicTopChrome? = null
        private var sharedBlur: BilibiliProgressiveBlur? = null
        private var composeHeader = false
        val hasHeader: Boolean get() = composeHeader || topChrome != null || sharedRows.isNotEmpty()

        fun update(config: GlassConfig) {
            composeHeader = false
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
                composeHeader = true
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
            val skin = ornaments.firstOrNull { ornament ->
                name(ornament.view) == "fo_main_top_layout" && ornament.canProjectSkin()
            }
            val strip = find(root) { name(it) == "dy_app_bar" && it.isShown } as? ViewGroup
            if (mediator?.bar !== strip) {
                mediator?.restore()
                mediator = strip?.let { MediatorChrome(it) }
            }
            topChrome?.placeBlurBehindCategories(mediator?.blurParent)
            mediator?.update(toolbar, config, dark, topChrome?.endInset ?: 0)
            val chrome = topChrome
            val sample = chrome?.update(strip, config, dark, skin, mediator?.backdrop ?: pager)
            mediator?.updateBackdrop(config, dark, chrome?.blur, sample)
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
                    val state = RowState(it, split = homeSplit(it))
                    sharedRows += state
                    state.apply()
                    if (state.isCompose) glassRows[it] = true
                }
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
                parent.getLocationInWindow(parentY)
                bar.getLocationInWindow(headerPosition)
                val extent = headerPosition[1] + bar.height + (24f * bar.resources.displayMetrics.density).roundToInt()
                if (blur.layoutParams.height != extent) blur.layoutParams = blur.layoutParams.apply { height = extent }
                blur.translationY = -parentY[1].toFloat()
                val skin = ornaments.firstOrNull { it.canProjectSkin() }
                blur.skin = skin?.view
                blur.skinViewAlpha = skin?.nativeAlpha ?: 0f
                blur.skinAlpha = skinAlpha
                blur.applyTopBlurConfig(config.searchBlur, dark)
                blur.update(dark, source)
            }
            val blur = sharedBlur
            val sample = blur?.sampleForGlass(config)
            val glassSource = if (sample == null) source else blur
            sharedRows.forEach {
                BilibiliTopBarContrast.register(
                    it.view,
                    dark,
                    homeCompose = it.isHomeActionRow && it.isCompose,
                    homeAction = it.isHomeActionRow,
                )
                it.updateHomeSurface(config, dark, glassSource, recording = sample)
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
                    .apply((bottom - listPosition[1]).coerceAtLeast(0), Triple(it.width, it.height, bottom), bottom)
            }
            return true
        }

        fun refreshBackdrop() {
            topChrome?.refreshBackdrop()
            sharedBlur?.invalidate()
            row?.glass?.refreshBackdrop()
            sharedRows.forEach { it.refreshHomeSurface() }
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
        val blur = BilibiliProgressiveBlur(toolbar.context)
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
        private val blurPosition = IntArray(2)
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

        fun update(categories: View?, config: GlassConfig, dark: Boolean, skin: ChromeOrnament?, backdrop: View?): RenderNode? {
            BilibiliTopBarContrast.register(toolbar, dark)
            if (toolbar.background != null) { originalBackground = toolbar.background; toolbar.background = null }
            toolbar.clipToOutline = false
            toolbar.getLocationInWindow(position)
            parent.getLocationInWindow(parentPosition)
            val toolbarBottom = position[1] + toolbar.height
            val categoryBottom = categories?.takeIf { it.isShown }?.let {
                it.getLocationInWindow(position)
                position[1] + it.height
            } ?: toolbarBottom
            val extent = maxOf(toolbarBottom, categoryBottom) + (24f * density).roundToInt()
            blur.layoutParams?.let { params ->
                if (params.height != extent) { params.height = extent; blur.layoutParams = params }
            }
            (blur.parent as? View)?.getLocationInWindow(blurPosition)
            blur.translationY = -blurPosition[1].toFloat()
            blur.applyTopBlurConfig(config.searchBlur, dark)
            blur.update(dark, backdrop)
            blur.skin = skin?.view
            blur.skinViewAlpha = skin?.nativeAlpha ?: 0f
            blur.skinAlpha = skinAlphaFor(backdrop?.let { paddingTargets(it, null) }.orEmpty())
            val sample = blur.sampleForGlass(config)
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
                buttonRow?.glass?.update(config, dark, if (sample == null) backdrop else blur, sample)
                if (backdrop?.isDirty == true || blur.isDirty) buttonRow?.glass?.refreshBackdrop()
            }
            return sample
        }

        fun refreshBackdrop() { blur.invalidate(); buttonRow?.glass?.refreshBackdrop() }

        fun restore() {
            blur.release()
            BilibiliTopBarContrast.remove(toolbar)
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
            BilibiliTopBarContrast.register(bar, dark)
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
            val end = desired + bar.height + gap
            val visible = body?.let { verticalFeeds(it) }.orEmpty()
            feeds.keys.filter { !it.isAttachedToWindow }.toList().forEach { feeds.remove(it)?.restore() }
            visible.forEach {
                it.getLocationInWindow(position)
                feeds.getOrPut(it) { FeedPadding(it) }
                    .apply((end - position[1]).coerceAtLeast(0), Triple(it.width, it.height, end), end)
            }
        }
        fun updateBackdrop(config: GlassConfig, dark: Boolean, blur: BilibiliProgressiveBlur?, sample: RenderNode?) {
            val source = if (sample == null) body else blur
            row.glass.update(config, dark, source, sample)
            compactTabs?.update(config, dark, source, sample)
            if (source?.isDirty == true || body?.isDirty == true) row.glass.refreshBackdrop()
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
        // Cold start only: the list has already laid out position 0 at y=0
        // before this padding exists. Re-anchor it once so the inset is
        // visible immediately instead of waiting for the first manual swipe.
        // Bounded in time and count so it never fights a real user scroll.
        private val bornAt = SystemClock.uptimeMillis()
        private var realigns = 0
        fun apply(coverage: Int, viewport: Triple<Int, Int, Int>, headerBottom: Int) {
            if (refreshIndicator == null && geometry != viewport) {
                refreshIndicator = RefreshIndicatorOffset.findFor(view)
            }
            refreshIndicator?.apply(headerBottom)
            // Native pull-to-refresh/overscroll can translate the viewport;
            // do not counteract that gesture by changing its padding per frame.
            if (geometry == viewport && (compose || view.paddingTop == applied)) return
            geometry = viewport
            val top = maxOf(originalTop, coverage)
            if (top == applied && (compose || view.paddingTop == top)) return
            applied = top
            if (compose) {
                BilibiliComposeInsets.set(view, coverage)
                return
            }
            val changed = view.paddingTop != top
            view.clipToPadding = false
            view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
            if (changed) realignTop(top)
        }

        /** Put position 0 back at the top of the *scrollable content* so the
         *  padding is on screen. The padding itself still scrolls away. */
        private fun realignTop(top: Int) {
            if (realigns >= 6 || SystemClock.uptimeMillis() - bornAt > 3_000L) return
            realigns++
            val anchored = runCatching {
                val manager = XposedHelpers.callMethod(view, "getLayoutManager")
                    ?: return@runCatching false
                XposedHelpers.callMethod(manager, "scrollToPositionWithOffset", 0, 0)
                true
            }.getOrDefault(false)
            if (!anchored) runCatching { XposedHelpers.callMethod(view, "scrollToPosition", 0) }
                .onFailure { runCatching { XposedHelpers.callMethod(view, "setSelectionFromTop", 0, 0) } }
            // Pegasus' LayoutManager keeps its own scroll offset even after a
            // position anchor. A negative scrollBy is the same motion as the
            // manual pull that used to reveal the padding, and is clamped to
            // the top of the content by RecyclerView itself.
            runCatching { XposedHelpers.callMethod(view, "scrollBy", 0, -view.height.coerceAtLeast(1)) }
            view.requestLayout()
            view.invalidate()
        }

        private val firstChildPoint = IntArray(2)

        /** Offset of the topmost visible item relative to the list viewport. */
        private fun firstVisibleChildOffset(): Int {
            view.getLocationInWindow(firstChildPoint)
            val feedTop = firstChildPoint[1]
            var best = Int.MAX_VALUE
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.height <= 0 || !child.isShown) continue
                child.getLocationInWindow(firstChildPoint)
                best = minOf(best, firstChildPoint[1] - feedTop)
            }
            return if (best == Int.MAX_VALUE) -1 else best
        }

        /** Keep the cold-start position until the first item really sits at
         *  the padded top. Stops after 3s, so it never fights a user scroll. */
        fun ensureTop() {
            if (compose || SystemClock.uptimeMillis() - bornAt > 3_000L) return
            val top = view.paddingTop
            if (top <= 0) return
            val tolerance = (16f * view.resources.displayMetrics.density).roundToInt()
            val first = firstVisibleChildOffset()
            if (first in 0 until (top - tolerance)) realignTop(top)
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
        private val originalClip = indicator.clipBounds
        private val clip = Rect()
        private var clipApplied = false
        private val hostPosition = IntArray(2)

        fun apply(headerBottom: Int) {
            if (indicator.visibility != View.VISIBLE) return
            host.getLocationInWindow(hostPosition)
            val inset = (headerBottom - hostPosition[1]).coerceAtLeast(0)
            val translation = originalTranslation + inset
            if (indicator.translationY != translation) indicator.translationY = translation
            // Keep the native negative-to-positive travel. Reveal only the part
            // that has crossed the bottom of the header, instead of pinning its top.
            val hiddenTop = (headerBottom - hostPosition[1] - indicator.top - translation)
                .roundToInt().coerceIn(0, indicator.height)
            if (inset == 0 || hiddenTop == 0) {
                restoreClip()
                return
            }
            clip.set(0, hiddenTop, indicator.width, indicator.height)
            if (originalClip != null && !clip.intersect(originalClip)) clip.setEmpty()
            if (indicator.clipBounds != clip) indicator.clipBounds = clip
            clipApplied = true
        }

        private fun restoreClip() {
            if (!clipApplied) return
            indicator.clipBounds = originalClip
            clipApplied = false
        }

        fun restore() {
            restoreClip()
            indicator.translationY = originalTranslation
        }

        companion object {
            fun findFor(feed: ViewGroup): RefreshIndicatorOffset? {
                var ancestor: ViewGroup? = feed
                while (ancestor != null) {
                    val host = ancestor
                    val refreshClass = generateSequence(host.javaClass as Class<*>?) { it.superclass }.firstOrNull {
                        it.name == "tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout" ||
                            it.name == "androidx.swiperefreshlayout.widget.SwipeRefreshLayout"
                    }
                    if (refreshClass != null) {
                        // Both implementations keep the real indicator here even
                        // when its themed ImageView class changes.
                        val circle = runCatching {
                            refreshClass.getDeclaredField("mCircleView").apply { isAccessible = true }.get(host) as? View
                        }.getOrNull()?.takeIf { it.parent === host }
                        val indicator = circle ?: (0 until host.childCount).asSequence()
                            .map(host::getChildAt).firstOrNull {
                                it.javaClass.name in setOf("tv.danmaku.bili.widget.swiperefresh.b",
                                    "androidx.swiperefreshlayout.widget.a",
                                    "androidx.swiperefreshlayout.widget.CircleImageView")
                            }
                        if (indicator != null) return RefreshIndicatorOffset(host, indicator)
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
                "androidx.viewpager.widget.ViewPager",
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
                val kind = feedClassKinds.getOrPut(view.javaClass) {
                    var resolved = FeedKind.OTHER
                    var cur: Class<*>? = view.javaClass
                    while (cur != null) {
                        when (cur.name) {
                            "androidx.recyclerview.widget.RecyclerView" -> { resolved = FeedKind.RECYCLER; break }
                            "android.widget.ScrollView", "androidx.core.widget.NestedScrollView" -> { resolved = FeedKind.SCROLL; break }
                            "androidx.compose.ui.platform.ComposeView" -> { resolved = FeedKind.COMPOSE; break }
                            "android.widget.AbsListView" -> { resolved = FeedKind.ADAPTER_LIST; break }
                        }
                        cur = cur.superclass
                    }
                    resolved
                }
                val recycler = kind == FeedKind.RECYCLER
                val scrollContainer = kind == FeedKind.SCROLL || view is ScrollView
                val compose = kind == FeedKind.COMPOSE
                // 9.19 home recommendation feed is a GridView (AbsListView),
                // not a RecyclerView. It still owns the native scroll offset.
                val adapterList = kind == FeedKind.ADAPTER_LIST
                if ((recycler || scrollContainer || compose || adapterList) && view.width >= source.width * 0.8f && view.height >= source.height * 0.6f &&
                    view.getGlobalVisibleRect(visibleRect) &&
                    visibleRect.width() >= sourceRect.width() * 0.7f &&
                    visibleRect.height() >= sourceRect.height() * 0.5f) {
                    val vertical = scrollContainer || compose || adapterList || runCatching {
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

    fun topBarDark(config: GlassConfig, view: View): Boolean = when (config.themeMode) {
        GlassConfig.THEME_LIGHT -> false
        GlassConfig.THEME_DARK -> true
        else -> view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    private enum class Split { ACTIONS, CATEGORIES }

    private fun homeSplit(view: View): Split? = when {
        name(view) == "top_bar_collapsible" || view.javaClass.name == "androidx.appcompat.widget.Toolbar" -> Split.ACTIONS
        name(view) == "top_bar_fixed" || view.javaClass.name == "com.bilibili.lib.homepage.widget.HomePageTabContainer" -> Split.CATEGORIES
        else -> null
    }

    private class RowState(val view: View, private val belowStatusBar: Boolean = false, private val split: Split? = null) {
        val isCompose = name(view) in setOf("top_bar_collapsible", "top_bar_fixed")
        val isHomeActionRow get() = split == Split.ACTIONS
        val glass = BilibiliTopBarGlass(view).apply { clipContentToSurface = true }
        private var background = view.background
        private var segmented: BilibiliSegmentedTopBar? = null
        private var lastOutlineBounds: Rect? = null
        private val outline = view.outlineProvider
        private val clipped = view.clipToOutline
        private val params = view.layoutParams as? ViewGroup.MarginLayoutParams
        private val margins = params?.let { intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin) }

        fun apply() {
            glass.contentTopInset = if (belowStatusBar) view.paddingTop else 0
            view.background = glass
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    // The split category row clips to the union of its
                    // capsules so scrolling tab labels round the pill's arc
                    // instead of the scroll container's straight edges. An
                    // outline is a single rounded rect: using the left
                    // capsule alone would erase the native search button.
                    val surface = segmented?.contentClipBounds()
                    if (surface != null) {
                        outline.setRoundRect(surface, surface.height() / 2f)
                        return
                    }
                    if (split == Split.CATEGORIES && view.width > 0 && view.height > 0) {
                        // getOutline runs before the first segmented scan has
                        // produced parts. Falling back to the whole row would
                        // clip to a much taller rect and lose the pill's arc.
                        val density = view.resources.displayMetrics.density
                        val inset = (BilibiliSegmentedTopBar.CATEGORY_EDGE_INSET_DP * density).roundToInt()
                        val height = minOf(
                            view.width, view.height,
                            (BilibiliVisualPolicy.HOME_SECOND_ROW_CAPSULE_HEIGHT_DP * density).roundToInt(),
                        )
                        val top = (view.height - height) / 2
                        val rect = Rect(inset, top, view.width - inset, top + height)
                        outline.setRoundRect(rect, rect.height() / 2f)
                        return
                    }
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
            inkRows.remove(view)
            segmented?.release()
            segmented = null
            lastOutlineBounds = null
            BilibiliTopBarContrast.remove(view)
            view.outlineProvider = outline
            view.clipToOutline = clipped
            if (params != null && margins != null) {
                params.setMargins(margins[0], margins[1], margins[2], margins[3])
                view.layoutParams = params
            }
            view.invalidate()
        }

        /** Releases both the whole-row drawable and every segmented part. */
        fun release() {
            segmented?.release()
            segmented = null
            inkRows.remove(view)
            glass.release()
        }

        fun maintainBackground() {
            glass.contentTopInset = if (belowStatusBar) view.paddingTop else 0
            if (view.background === glass) return
            background = view.background
            view.background = glass
        }

        fun categoryLeadingInWindow(position: IntArray): Int? {
            if (split != Split.CATEGORIES || !view.isShown || view.width <= 0) return null
            view.getLocationInWindow(position)
            return position[0] + (BilibiliSegmentedTopBar.CATEGORY_EDGE_INSET_DP * view.resources.displayMetrics.density).roundToInt()
        }

        fun updateHomeSurface(
            config: GlassConfig, dark: Boolean, backdrop: View?, trackCategoryMotion: Boolean = false,
            recording: RenderNode? = null, leadingWindowX: Int? = null,
        ) {
            val next = split?.let { segmented ?: BilibiliSegmentedTopBar(view, it == Split.CATEGORIES).also { segmented = it } }
            val useSplit = next?.update(config, dark, backdrop, trackCategoryMotion, recording, leadingWindowX) == true
            val desired = if (useSplit) requireNotNull(next) else glass
            val current = view.background
            if (current !== desired) {
                if (current !== glass && current !== next) background = current
                view.background = desired
                // Split surfaces draw their own capsules; only the category
                // row still needs whole-content arc clipping while scrolling.
                view.clipToOutline = !useSplit || split == Split.CATEGORIES
            }
            if (useSplit) {
                registerInk(view, requireNotNull(next))
                if (current === glass) glass.release()
            } else {
                registerInk(view, null)
                glass.update(config, dark, backdrop, recording)
                if (backdrop?.isDirty == true) glass.refreshBackdrop()
            }
            // The outline is cached by the RenderNode. Rebuild it whenever the
            // measured capsule moves, otherwise the first (pre-scan) outline
            // would stay in place for the whole scroll.
            if (useSplit && split == Split.CATEGORIES) {
                val bounds = next.contentClipBounds()
                if (bounds != null && bounds != lastOutlineBounds) {
                    lastOutlineBounds = Rect(bounds)
                    view.invalidateOutline()
                }
            }
        }

        fun refreshHomeSurface() {
            inkRows[view]?.refreshBackdrop() ?: glass.refreshBackdrop()
        }

        fun refreshHomeGeometry() { segmented?.refreshGeometry() }
    }

    /** Legacy HomeFragmentV2's category row belongs to the content subtree,
     * not the outer app bar. Its pager must become a sibling backdrop. */
    private class CategoryState(val view: ViewGroup) {
        val row = RowState(view, split = Split.CATEGORIES)
        private val translation = view.translationY
        private val z = view.translationZ
        private val position = IntArray(2)
        private val barPosition = IntArray(2)
        private val ornaments = (0 until view.childCount).map { view.getChildAt(it) }
            .filter { (it is ImageView && !BilibiliSegmentedTopBar.isSearchView(it)) || name(it) == "divider" }
            .map { ChromeOrnament(it) }
        private val pager = (view.parent as? ViewGroup)?.let { parent ->
            (0 until parent.childCount).map { parent.getChildAt(it) }.firstOrNull {
                name(it) == "pager" &&
                    it.javaClass.name in setOf(
                        "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager",
                        "androidx.viewpager.widget.ViewPager",
                    )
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
        val skin: ChromeOrnament? get() = ornaments.firstOrNull { it.view is ImageView && it.canProjectSkin() }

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
        fun canProjectSkin() = nativeAlpha > 0f && view.isShown && view.width > 0 && view.height > 0 &&
            (view !is ImageView || view.drawable != null || view.background != null)

        fun suppress() {
            suppressedOrnaments[view] = this
            val current = view.alpha
            if (current == 0f) return
            nativeAlpha = current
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

    private fun isDescendant(root: View, candidate: View): Boolean {
        var cur: View? = candidate
        while (cur != null) {
            if (cur === root) return true
            cur = cur.parent as? View
        }
        return false
    }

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
