package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** Portrait detail tabs and the adjacent native Compose danmaku pill. */
internal object BilibiliPlaybackHeaderHooks {
    private val sessions = WeakHashMap<Activity, Session>()
    private val inputs = WeakHashMap<View, Boolean>()
    private val drawing = ThreadLocal<View?>()

    fun install(loader: ClassLoader) {
        BilibiliPlaybackBackToTop.install()
        BilibiliPlaybackPlaylistGlass.install()
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name !in setOf(
                        "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity",
                        "com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity")) return
                if (!BilibiliApkContract.isTarget(activity)) return
                sessions.getOrPut(activity) { Session(activity) }.start()
            }
        })
        for (method in listOf("onPause", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { sessions.remove(it)?.stop() }
                }
            })
        }
        // Scope only the known input's AndroidComposeView recording. Its text,
        // icons, switch state and semantics keep their native drawing paths.
        val owner = XposedHelpers.findClass("androidx.compose.ui.platform.AndroidComposeView", loader)
        val previous = WeakHashMap<XC_MethodHook.MethodHookParam, View?>()
        XposedBridge.hookAllMethods(owner, "dispatchDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (inputs.isEmpty()) return
                previous[param] = drawing.get()
                var cur = param.thisObject as? View
                var matched: View? = null
                while (cur != null) {
                    if (inputs[cur] == true) { matched = cur; break }
                    cur = cur.parent as? View
                }
                drawing.set(matched)
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (previous.isEmpty()) return
                drawing.set(previous.remove(param))
            }
        })
    }

    fun suppressBackground(scope: Any): Boolean {
        val input = drawing.get() ?: return false
        val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
        val width = Float.fromBits((size ushr 32).toInt())
        val height = Float.fromBits(size.toInt())
        val tolerance = 2f * input.resources.displayMetrics.density
        // Only the outer pill; keep the small danmaku switch's background.
        return width >= input.width - tolerance && height >= input.height - tolerance
    }

    private class Session(private val activity: Activity) : ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalLayoutListener {
        private val decor = activity.window.decorView as ViewGroup
        private var observer: ViewTreeObserver? = null
        private var config = HookConfigReader.read(activity, "tv.danmaku.bili")
        private var refreshAt = 0L
        private var scanAt = 0L
        private var chrome: Chrome? = null
        private var stopped = false
        private var failed = false

        fun start() {
            stopped = false
            if (observer === decor.viewTreeObserver) return
            observer = decor.viewTreeObserver.also {
                it.addOnPreDrawListener(this)
                it.addOnGlobalLayoutListener(this)
            }
            decor.invalidate()
        }

        override fun onGlobalLayout() {
            // Async page content can attach inside the timed scan interval.
            scanAt = 0L
            chrome?.requestScan()
        }

        override fun onPreDraw(): Boolean {
            if (failed || stopped) return true
            var ready = true
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (now >= refreshAt) {
                    refreshAt = now + 2_000L
                    BilibiliConfigSync.refresh(activity) { value ->
                        if (!stopped && value != null && config != value) { config = value; decor.invalidate() }
                    }
                }
                if (!config.enabled || !config.pageHooks.playback ||
                    decor.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
                    chrome?.restore(); chrome = null
                    return@runCatching
                }
                if (chrome?.attached == false) { chrome?.restore(); chrome = null }
                if (chrome == null && now >= scanAt) {
                    scanAt = now + 250L
                    val page = decor.findViewById<ViewGroup>(decor.biliId("content_container")) ?: return@runCatching
                    val tabs = page.findViewById<ViewGroup>(page.biliId("tabs")) ?: return@runCatching
                    val input = page.findViewById<View>(page.biliId("danmaku_input_parent")) ?: return@runCatching
                    val pager = page.findViewById<ViewGroup>(page.biliId("pager")) ?: return@runCatching
                    if (tabs.parent !== page || input.parent !== page || pager.parent !== page || tabs.height == 0) return@runCatching
                    chrome = Chrome(page, tabs, input, pager)
                }
                ready = chrome?.update(config) ?: true
            }.onFailure {
                chrome?.restore(); chrome = null; failed = true
            }
            // Our own padding/constraint changes need one layout before drawing.
            // Cancelling this pre-draw schedules that traversal without a timer.
            return ready
        }

        fun stop() {
            stopped = true
            observer?.takeIf { it.isAlive }?.let {
                it.removeOnPreDrawListener(this)
                it.removeOnGlobalLayoutListener(this)
            }
            observer = null
            chrome?.restore(); chrome = null
        }
    }

    private class Chrome(val page: ViewGroup, val tabs: ViewGroup, val input: View, val pager: ViewGroup) {
        private var params = pager.layoutParams
        private val topToTop = params.javaClass.getField("topToTop")
        private val topToBottom = params.javaClass.getField("topToBottom")
        private val originalTop = topToTop.getInt(params)
        private val originalBelow = topToBottom.getInt(params)
        private val ornaments = listOfNotNull<View>(page.findViewById(page.biliId("tabs_back_board")),
            page.findViewById(page.biliId("shadow_dig")), page.findViewById(page.biliId("tabs_gradient_shadow"))).associateWith { it.alpha }
        private val fields = listOf(Surface(input))
        private val tabChrome = BilibiliPlaybackTabs(tabs)
        private val backToTop = BilibiliPlaybackBackToTop(page.rootView)
        private val floatingPlaylist = BilibiliPlaybackPlaylistGlass(page.rootView)
        private val feeds = WeakHashMap<ViewGroup, Padding>()
        private val compose = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
        private val appliedCompose = WeakHashMap<View, Int>()
        private val visibleRect = Rect()
        private var nextScan = 0L
        private var previousInset = -1
        private var unsettledLayouts = 0
        private var cancelledFrames = 0
        private var allowOverlay = true
        private var overlayActive = false
        private var selectedPage = -1
        private var pageMeasurePending = true
        val attached: Boolean get() = page.isAttachedToWindow && tabs.isAttachedToWindow && input.isAttachedToWindow

        init {
            check(originalBelow == tabs.id) { "Unexpected playback pager constraint" }
            // Keep the native below-tabs constraint until a measured content
            // owner is available to reserve the floating header's full height.
            inputs[input] = true
            input.invalidate()
            BilibiliComposeInsets.requestContentMeasure(input)
        }

        fun requestScan() { nextScan = 0L }

        fun update(config: GlassConfig): Boolean {
            ornaments.keys.forEach { if (it.alpha != 0f) it.alpha = 0f }
            val inset = maxOf(tabs.bottom, input.bottom)
            val now = SystemClock.uptimeMillis()
            val selected = runCatching { XposedHelpers.callMethod(pager, "getCurrentItem") as Int }.getOrDefault(-1)
            if (selected != selectedPage) {
                selectedPage = selected
                nextScan = 0L
                unsettledLayouts = 0
                cancelledFrames = 0
                allowOverlay = true
                pageMeasurePending = true
            }
            if (now >= nextScan || inset != previousInset) {
                previousInset = inset
                nextScan = now + 250L
                val pending = ArrayDeque<View>(); pending.add(pager)
                var count = 0
                while (pending.isNotEmpty() && count++ < 4_000) {
                    val view = pending.removeFirst()
                    if (view !== pager && view.width >= pager.width * 0.8f && view.height >= pager.height * 0.6f) {
                        val recycler = generateSequence(view.javaClass as Class<*>?) { it.superclass }
                            .any { it.name == "androidx.recyclerview.widget.RecyclerView" }
                        val vertical = recycler && runCatching {
                            val manager = XposedHelpers.callMethod(view, "getLayoutManager") ?: return@runCatching false
                            XposedHelpers.callMethod(manager, "canScrollVertically") == true
                        }.getOrDefault(false)
                        if (vertical && view is ViewGroup) {
                            feeds.getOrPut(view) { Padding(view) }
                            continue
                        }
                        if (BilibiliComposeInsets.available && view.javaClass.name == "androidx.compose.ui.platform.ComposeView") {
                            compose += view
                            continue
                        }
                    }
                    if (view is ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
                }
            }
            // ViewPager temporarily detaches cached pages. Keep their inset and
            // native scroll anchor; weak keys release genuinely discarded pages.
            fun visibleOwner(view: View): Boolean = view.isShown &&
                view.getGlobalVisibleRect(visibleRect) && visibleRect.width() >= pager.width * .8f &&
                visibleRect.height() >= pager.height * .6f
            val wasOverlay = overlayActive
            if (!overlayActive && allowOverlay && inset > 0 &&
                (feeds.keys.any(::visibleOwner) || compose.any(::visibleOwner))) overlayActive = true
            // Visibility gates first activation only. During a horizontal swipe
            // neither page may meet the 80% visible-width threshold.
            val overlay = allowOverlay && overlayActive && inset > 0
            var changed = false
            var rewritten = false
            // ConstraintSet/page binding can replace LayoutParams. Always write
            // the live instance, not the snapshot captured on first attachment.
            params = pager.layoutParams
            val desiredTop = if (overlay) 0 else originalTop
            val desiredBelow = if (overlay) -1 else originalBelow
            if (topToTop.getInt(params) != desiredTop || topToBottom.getInt(params) != desiredBelow) {
                rewritten = wasOverlay && overlay
                topToTop.setInt(params, desiredTop)
                topToBottom.setInt(params, desiredBelow)
                pager.layoutParams = params
                changed = true
            }
            // Reconcile existing owners on every frame too: native bindings can
            // overwrite RecyclerView padding without attaching a new page.
            feeds.values.forEach {
                changed = (if (overlay) it.apply(inset) else it.restore()) || changed
                rewritten = rewritten || it.overwritten
            }
            val enteringCompose = if (overlay && pageMeasurePending) compose.firstOrNull(::visibleOwner) else null
            compose.forEach { view ->
                if (overlay && !BilibiliComposeInsets.isApplied(view, inset)) {
                    rewritten = rewritten || appliedCompose[view] == inset
                    BilibiliComposeInsets.set(view, inset)
                    appliedCompose[view] = inset
                    changed = true
                    if (view === enteringCompose) pageMeasurePending = false
                } else if (view === enteringCompose) {
                    // Returning to a cached page can reuse a lazy-list measure
                    // recorded while hidden, even though the inset still exists.
                    BilibiliComposeInsets.requestContentMeasure(view)
                    pageMeasurePending = false
                    changed = true
                } else if (!overlay && appliedCompose.remove(view) != null) {
                    BilibiliComposeInsets.remove(view)
                    changed = true
                }
            }
            if (overlay && pageMeasurePending && feeds.keys.any(::visibleOwner)) pageMeasurePending = false
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> page.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            fields.forEach { it.update(config, dark, pager) }
            tabChrome.update(config, dark, pager)
            val backdrop = feeds.keys.firstOrNull(::visibleOwner) ?: compose.firstOrNull(::visibleOwner) ?: pager
            backToTop.update(config, dark, backdrop)
            floatingPlaylist.update(config, dark, backdrop)
            if (changed) {
                // New pages/measure passes are normal, not native rewrites.
                unsettledLayouts = if (rewritten) unsettledLayouts + 1 else 0
                if (unsettledLayouts >= 3 && allowOverlay) {
                    allowOverlay = false
                    overlayActive = false
                }
                return ++cancelledFrames > 4
            }
            unsettledLayouts = 0
            cancelledFrames = 0
            return true
        }

        fun restore() {
            inputs.remove(input)
            params = pager.layoutParams
            topToTop.takeIf { it.getInt(params) == 0 }?.setInt(params, originalTop)
            topToBottom.takeIf { it.getInt(params) == -1 }?.setInt(params, originalBelow)
            ornaments.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
            feeds.values.forEach { it.restore() }
            appliedCompose.keys.forEach { BilibiliComposeInsets.remove(it) }
            appliedCompose.clear()
            fields.forEach { it.restore() }
            tabChrome.restore()
            backToTop.restore()
            floatingPlaylist.restore()
            pager.requestLayout(); input.invalidate()
            BilibiliComposeInsets.requestContentMeasure(input)
        }
    }

    private class Surface(private val view: View) {
        private var native: Drawable? = view.background
        private val glass = BilibiliTopBarGlass(view).apply {
            outerShadowEnabled = false
            cornerRadiusDp = 20f
            inputSurface = true
        }
        private val shadow = BilibiliPlaybackShadow(view)
        fun update(config: GlassConfig, dark: Boolean, source: View) {
            if (view.background !== glass) { native = view.background; view.background = glass }
            shadow.update(config, dark)
            glass.backdropBaseColor = if (dark) 0xff17181a.toInt() else android.graphics.Color.WHITE
            glass.update(config, dark, source)
            if (source.isDirty) glass.refreshBackdrop()
        }
        fun restore() {
            shadow.restore()
            if (view.background === glass) view.background = native
            glass.release()
        }
    }

    private class Padding(view: ViewGroup) {
        private val reference = WeakReference(view)
        private val top = view.paddingTop
        private val clip = view.clipToPadding
        private var applied = -1
        var overwritten = false
            private set
        fun apply(inset: Int): Boolean {
            val view = reference.get() ?: return false
            val desired = top + inset
            val changed = view.paddingTop != desired
            overwritten = changed && applied == desired
            applied = desired
            if (changed) view.setPadding(view.paddingLeft, desired, view.paddingRight, view.paddingBottom)
            view.clipToPadding = false
            return changed
        }
        fun restore(): Boolean {
            overwritten = false
            val view = reference.get() ?: return false
            val changed = applied >= 0 && view.paddingTop == applied && applied != top
            if (changed) view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
            applied = -1
            view.clipToPadding = clip
            return changed
        }
    }
}
