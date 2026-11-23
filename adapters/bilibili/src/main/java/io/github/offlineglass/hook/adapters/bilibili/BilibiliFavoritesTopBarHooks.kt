package io.github.offlineglass.hook.adapters.bilibili

import android.animation.StateListAnimator
import android.app.ActionBar
import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * FavoritesActivityV2 has two native header rows:
 * - Row 1 (`nav_top_bar` inside `tool_bar_container`): back button + 3-tab strip (`收藏 / 追更 / 想要`)
 * - Row 2 (`top_container` inside the collection page): 4-category strip (`收藏夹 | 全部 / 视频 / 图文`) + right actions
 *
 * Their native click targets and ViewPager2 routing remain untouched while:
 * - Both category strips render as unified 44dp glass capsules
 * - The back button and row edges use the 12dp horizontal inset from the search page
 * - Solid header plates and dividers are stripped and replaced with progressive blur + local skin over underlapped lists
 */
internal object BilibiliFavoritesTopBarHooks {
    private const val ACTIVITY = "tv.danmaku.bili.ui.favorites.FavoritesActivityV2"
    private val sessions = WeakHashMap<Activity, Session>()
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        for (method in listOf("onCreate", "onPostResume")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.javaClass.name != ACTIVITY || !BilibiliApkContract.isTarget(activity)) return
                    sessions.getOrPut(activity) { Session(activity) }.start()
                }
            })
        }
        XposedBridge.hookAllMethods(Activity::class.java, "onPause", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let { sessions[it]?.pause() }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.let { sessions.remove(it)?.stop() }
            }
        })
    }

    private enum class ControlKind { ICON, TAB_CAPSULE }
    private data class ControlSpec(val kind: ControlKind, val tintForeground: Boolean = false)
    private data class SizeRequest(val width: Int? = null, val height: Int? = null, val gravity: Int? = null)
    private data class SizeSnapshot(val width: Int, val height: Int, val gravity: Int?)
    private data class MarginRequest(
        val left: Int? = null,
        val top: Int? = null,
        val right: Int? = null,
        val bottom: Int? = null,
        val start: Int? = null,
        val end: Int? = null,
    )
    private data class MarginSnapshot(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val start: Int,
        val end: Int,
    )
    private data class PaddingRequest(val left: Int, val top: Int, val right: Int, val bottom: Int)
    private data class PaddingSnapshot(val left: Int, val top: Int, val right: Int, val bottom: Int)
    private data class ChromeElevationSnapshot(
        val translationZ: Float,
        val elevation: Float,
        val ambientShadowColor: Int,
        val spotShadowColor: Int,
        val stateListAnimator: StateListAnimator?,
    )
    private data class ClipSnapshot(val clipChildren: Boolean, val clipToPadding: Boolean)

    private class ConstraintTopAnchor(private val view: View) {
        private val params = view.layoutParams
        private val topToTopField = runCatching { params.javaClass.getField("topToTop") }.getOrNull()
        private val topToBottomField = runCatching { params.javaClass.getField("topToBottom") }.getOrNull()
        private val startToStartField = runCatching { params.javaClass.getField("startToStart") }.getOrNull()
        private val originalTopToTop = runCatching { topToTopField?.getInt(params) }.getOrNull()
        private val originalTopToBottom = runCatching { topToBottomField?.getInt(params) }.getOrNull()
        private val originalStartToStart = runCatching { startToStartField?.getInt(params) }.getOrNull()

        fun pinToParentTop(pinStart: Boolean = false): Boolean {
            val topField = topToTopField ?: return false
            val bottomField = topToBottomField ?: return false
            return runCatching {
                var changed = false
                if (topField.getInt(params) != 0 || bottomField.getInt(params) != -1) {
                    topField.setInt(params, 0)
                    bottomField.setInt(params, -1)
                    changed = true
                }
                if (pinStart && startToStartField != null && startToStartField.getInt(params) != 0) {
                    startToStartField.setInt(params, 0)
                    changed = true
                }
                if (changed) view.layoutParams = params
                true
            }.getOrDefault(false)
        }

        fun restore() {
            val topField = topToTopField ?: return
            val bottomField = topToBottomField ?: return
            val savedTop = originalTopToTop ?: return
            val savedBottom = originalTopToBottom ?: return
            runCatching {
                var changed = false
                if (topField.getInt(params) != savedTop || bottomField.getInt(params) != savedBottom) {
                    topField.setInt(params, savedTop)
                    bottomField.setInt(params, savedBottom)
                    changed = true
                }
                if (startToStartField != null && originalStartToStart != null &&
                    startToStartField.getInt(params) != originalStartToStart
                ) {
                    startToStartField.setInt(params, originalStartToStart)
                    changed = true
                }
                if (changed) view.layoutParams = params
            }
        }
    }

    private class ListInsetState(private val view: ViewGroup) {
        private val originalTop = view.paddingTop
        private val originalClip = view.clipToPadding
        private val refreshSpinner: View?
        private val originalSpinnerTranslationY: Float
        private val bornAt = SystemClock.uptimeMillis()
        private val point = IntArray(2)
        private var appliedExtra = -1
        private var anchoredExtra = -1
        private var anchoredWithChildren = false
        private var realigns = 0

        init {
            var parent = view.parent as? ViewGroup
            var foundSpinner: View? = null
            while (parent != null) {
                val isSwipeRefresh = generateSequence(parent.javaClass as Class<*>?) { it.superclass }.any {
                    it.name == "tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout" ||
                        it.name == "androidx.swiperefreshlayout.widget.SwipeRefreshLayout"
                }
                if (isSwipeRefresh) {
                    foundSpinner = (0 until parent.childCount).map { parent.getChildAt(it) }.firstOrNull {
                        it !== view && it.javaClass.name in setOf(
                            "tv.danmaku.bili.widget.swiperefresh.b",
                            "androidx.swiperefreshlayout.widget.a",
                            "androidx.swiperefreshlayout.widget.CircleImageView",
                        )
                    }
                    break
                }
                parent = parent.parent as? ViewGroup
            }
            refreshSpinner = foundSpinner
            originalSpinnerTranslationY = foundSpinner?.translationY ?: 0f
        }

        fun apply(extraTop: Int) {
            val extra = extraTop.coerceAtLeast(0)
            val targetTop = originalTop + extra
            if (extra != anchoredExtra) {
                anchoredExtra = extra
                anchoredWithChildren = false
            }
            refreshSpinner?.let { spinner ->
                val desiredTranslation = originalSpinnerTranslationY + extra
                if (abs(spinner.translationY - desiredTranslation) > 0.5f) {
                    spinner.translationY = desiredTranslation
                }
            }
            if (view.paddingTop != targetTop || view.clipToPadding) {
                view.clipToPadding = false
                view.setPadding(view.paddingLeft, targetTop, view.paddingRight, view.paddingBottom)
            }
            if (!anchoredWithChildren && extra > 0 && view.childCount > 0) {
                val first = firstVisibleChildOffset()
                val tolerance = (16f * view.resources.displayMetrics.density).roundToInt()
                if (first >= targetTop - tolerance) {
                    anchoredWithChildren = true
                } else if (first >= 0 && realigns < 8 && SystemClock.uptimeMillis() - bornAt <= 4_000L) {
                    realigns++
                    realignTop()
                }
            }
            appliedExtra = extra
        }

        private fun firstVisibleChildOffset(): Int {
            view.getLocationInWindow(point)
            val listTop = point[1]
            var best = Int.MAX_VALUE
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.height <= 0 || !child.isShown) continue
                child.getLocationInWindow(point)
                best = minOf(best, point[1] - listTop)
            }
            return if (best == Int.MAX_VALUE) -1 else best
        }

        private fun realignTop() {
            val anchored = runCatching {
                val manager = XposedHelpers.callMethod(view, "getLayoutManager") ?: return@runCatching false
                XposedHelpers.callMethod(manager, "scrollToPositionWithOffset", 0, 0)
                true
            }.getOrDefault(false)
            if (!anchored) {
                runCatching { XposedHelpers.callMethod(view, "scrollToPosition", 0) }
            }
            runCatching { XposedHelpers.callMethod(view, "scrollBy", 0, -view.height.coerceAtLeast(1)) }
            view.requestLayout()
            view.invalidate()
        }

        fun restore() {
            refreshSpinner?.translationY = originalSpinnerTranslationY
            if (appliedExtra >= 0) {
                view.setPadding(view.paddingLeft, originalTop, view.paddingRight, view.paddingBottom)
                view.clipToPadding = originalClip
                appliedExtra = -1
            }
        }
    }

    private class Session(private val activity: Activity) :
        ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnScrollChangedListener {
        private val decor = activity.window.decorView as ViewGroup
        private val surfaces = LinkedHashMap<View, GlassControl>()
        private val originalSizes = WeakHashMap<View, SizeSnapshot>()
        private val originalMargins = WeakHashMap<View, MarginSnapshot>()
        private val originalPaddings = WeakHashMap<View, PaddingSnapshot>()
        private val originalMinWidths = WeakHashMap<View, Int>()
        private val originalFitsSystemWindows = WeakHashMap<View, Boolean>()
        private val originalBackgrounds = WeakHashMap<View, Drawable?>()
        private val originalElevations = WeakHashMap<View, ChromeElevationSnapshot>()
        private val originalClips = WeakHashMap<ViewGroup, ClipSnapshot>()
        private val originalTranslationsY = WeakHashMap<View, Float>()
        private val pagerAnchors = WeakHashMap<View, ConstraintTopAnchor>()
        private val listInsets = WeakHashMap<ViewGroup, ListInsetState>()
        private val contrastViews = HashSet<View>()
        private var headerBlur: BilibiliProgressiveBlur? = null
        private var observer: ViewTreeObserver? = null
        private var config = HookConfigReader.read(activity, "tv.danmaku.bili")
            .copy(topGlass = BilibiliSearchPage.searchTopGlass)
        private var refreshAt = 0L
        private var scanAt = 0L
        private var contentRoot: ViewGroup? = null
        private var toolbarShell: ViewGroup? = null
        private var mainToolbar: ViewGroup? = null
        private var bodyContainer: ViewGroup? = null
        private var mainPager: ViewGroup? = null
        private var latchedStatusInset = 0
        private var latchedToolbarHeight = 0
        private var stopped = false
        private var backdropDirty = true
        private var nativeStatusBarColor: Int? = null
        private var nativeStatusBarAppearance: Int? = null
        private var appliedStatusBarAppearance: Int? = null
        private var nativeLegacyStatusBar: Int? = null
        private var appliedLegacyStatusBar: Int? = null
        private val visibleBounds = Rect()
        private val blurPosition = IntArray(2)
        private val rowPosition = IntArray(2)

        fun start() {
            stopped = false
            val currentObserver = decor.viewTreeObserver
            if (observer !== currentObserver && currentObserver.isAlive) {
                observer?.takeIf { it.isAlive }?.let {
                    it.removeOnPreDrawListener(this)
                    it.removeOnGlobalLayoutListener(this)
                    it.removeOnScrollChangedListener(this)
                }
                observer = currentObserver.also {
                    it.addOnPreDrawListener(this)
                    it.addOnGlobalLayoutListener(this)
                    it.addOnScrollChangedListener(this)
                }
            }
            refreshAt = 0L
            scanAt = 0L
            backdropDirty = true
            decor.invalidate()
        }

        fun pause() {
            // Keep installed glass chrome and underlap intact during Activity transitions.
        }

        override fun onGlobalLayout() {
            scanAt = 0L
            backdropDirty = true
        }

        override fun onScrollChanged() {
            backdropDirty = true
            headerBlur?.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (stopped) return true
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (now >= refreshAt) {
                    refreshAt = now + 2_000L
                    BilibiliConfigSync.refresh(activity) { value ->
                        val next = value?.copy(topGlass = BilibiliSearchPage.searchTopGlass)
                        if (!stopped && next != null && next != config) {
                            config = next
                            backdropDirty = true
                            decor.invalidate()
                        }
                    }
                }
                if (!config.enabled || !config.pageHooks.favorites ||
                    decor.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT
                ) {
                    clear()
                    return@runCatching
                }
                if (now >= scanAt || toolbarShell?.isAttachedToWindow != true || mainPager?.isAttachedToWindow != true) {
                    scanAt = now + 250L
                    discover()
                }
                val root = contentRoot?.takeIf { it.isAttachedToWindow }
                    ?: run { clear(); return@runCatching }
                val shell = toolbarShell?.takeIf { it.isAttachedToWindow && it.isShown }
                    ?: run { clear(); return@runCatching }
                val toolbar = mainToolbar?.takeIf { it.isAttachedToWindow }
                    ?: run { clear(); return@runCatching }
                val body = bodyContainer?.takeIf { it.isAttachedToWindow }
                    ?: run { clear(); return@runCatching }
                val pager = mainPager?.takeIf { it.isAttachedToWindow }
                    ?: run { clear(); return@runCatching }
                if (shell.height <= 0) return@runCatching

                val dark = when (config.themeMode) {
                    GlassConfig.THEME_LIGHT -> false
                    GlassConfig.THEME_DARK -> true
                    else -> decor.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                        Configuration.UI_MODE_NIGHT_YES
                }
                updateStatusBar(dark)

                val live = LinkedHashMap<View, ControlSpec>()
                val standardSizes = LinkedHashMap<View, SizeRequest>()
                val standardMargins = LinkedHashMap<View, MarginRequest>()
                val standardPaddings = LinkedHashMap<View, PaddingRequest>()
                val desiredMinWidths = LinkedHashMap<View, Int>()
                val desiredNoFitsViews = HashSet<View>()
                val clearedBackgroundViews = HashSet<View>()
                val elevatedViews = HashSet<View>()
                val unclippedViews = HashSet<ViewGroup>()
                val translatedRows = LinkedHashMap<View, Float>()
                val activeAnchors = HashSet<View>()
                val activeLists = LinkedHashMap<ViewGroup, Int>()
                val nextContrastViews = LinkedHashMap<View, Boolean>()

                val componentControlSize = dp(BilibiliFavoritesTopBarGeometry.CONTROL_SIZE_DP)
                val edgeInset = dp(BilibiliFavoritesTopBarGeometry.ROW_HORIZONTAL_INSET_DP)
                val actionGap = dp(BilibiliFavoritesTopBarGeometry.ACTION_GAP_DP)
                val stripPadding = dp(BilibiliFavoritesTopBarGeometry.TAB_STRIP_HORIZONTAL_PADDING_DP)
                val subTabTitlePad = dp(BilibiliFavoritesTopBarGeometry.SUB_TAB_TITLE_HORIZONTAL_PADDING_DP)
                val subTabTitleMargin = dp(BilibiliFavoritesTopBarGeometry.SUB_TAB_TITLE_MARGIN_DP)
                val subTabDividerMargin = dp(BilibiliFavoritesTopBarGeometry.SUB_TAB_DIVIDER_MARGIN_DP)

                // StatusBarCompat.tintStatusBar sets fitsSystemWindows=true on root (`TintLinearLayout`),
                // which puts statusBarHeight into root.paddingTop and clips everything above y = statusBarHeight.
                // Move that status-bar inset into `shell` (`tool_bar_container`) so `root` and `body` start at window y = 0.
                val liveStatusInset = decor.rootWindowInsets
                    ?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
                val platformStatusInset = runCatching {
                    val id = decor.resources.getIdentifier("status_bar_height", "dimen", "android")
                    if (id > 0) decor.resources.getDimensionPixelSize(id) else 0
                }.getOrDefault(0)
                val detectedStatusInset = maxOf(liveStatusInset, platformStatusInset, root.paddingTop, shell.paddingTop)
                if (detectedStatusInset > latchedStatusInset) latchedStatusInset = detectedStatusInset
                val currentToolbarContentHeight = (shell.height - shell.paddingTop).takeIf { it > 0 }
                if (latchedToolbarHeight == 0 && currentToolbarContentHeight != null) {
                    latchedToolbarHeight = currentToolbarContentHeight
                }
                val toolbarContentHeight = latchedToolbarHeight.takeIf { it > 0 } ?: dp(48f)
                val shellTotalHeight = latchedStatusInset + toolbarContentHeight

                var ancestor: View? = root
                while (ancestor != null && ancestor !== decor) {
                    desiredNoFitsViews += ancestor
                    val savedPad = originalPaddings[ancestor]
                    standardPaddings[ancestor] = PaddingRequest(
                        savedPad?.left ?: ancestor.paddingLeft,
                        0,
                        savedPad?.right ?: ancestor.paddingRight,
                        savedPad?.bottom ?: ancestor.paddingBottom,
                    )
                    if (ancestor is ViewGroup) unclippedViews += ancestor
                    ancestor = ancestor.parent as? View
                }

                val savedShellPad = originalPaddings[shell]
                standardPaddings[shell] = PaddingRequest(
                    savedShellPad?.left ?: shell.paddingLeft,
                    latchedStatusInset,
                    savedShellPad?.right ?: shell.paddingRight,
                    savedShellPad?.bottom ?: shell.paddingBottom,
                )
                standardSizes[shell] = SizeRequest(height = shellTotalHeight)

                // Strip solid color from the top toolbar shell and raise it over the underlapped content.
                clearedBackgroundViews += shell
                clearedBackgroundViews += toolbar
                shell.findViewById<View>(shell.biliId("tool_bar_manage"))?.let { clearedBackgroundViews += it }
                elevatedViews += shell
                unclippedViews += shell
                unclippedViews += toolbar
                unclippedViews += body
                unclippedViews += pager
                nextContrastViews[shell] = dark
                nextContrastViews[toolbar] = dark

                // Lift the main pager container to window y = 0 so list items and progressive blur reach under the status bar.
                standardMargins[body] = MarginRequest(top = -shellTotalHeight)
                if (body.top > 0) {
                    translatedRows[body] = -body.top.toFloat()
                } else {
                    translatedRows[body] = 0f
                }

                if (toolbar.isShown && toolbar.alpha > 0.01f) {
                    for (index in 0 until toolbar.childCount) {
                        val child = toolbar.getChildAt(index)
                        if (child is ImageButton && child.isShown) {
                            live[child] = ControlSpec(ControlKind.ICON, tintForeground = true)
                            standardSizes[child] = SizeRequest(
                                width = componentControlSize,
                                height = componentControlSize,
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL,
                            )
                            standardMargins[child] = MarginRequest(left = edgeInset, start = edgeInset)
                        }
                    }
                    val mainTabLayout = toolbar.findViewById<ViewGroup>(toolbar.biliId("tab_layout"))
                    mainTabLayout?.takeIf { it.isShown }?.let { tabs ->
                        nextContrastViews[tabs] = dark
                        standardSizes[tabs] = SizeRequest(
                            height = componentControlSize,
                            gravity = Gravity.CENTER,
                        )
                        unclippedViews += tabs
                        (tabs.getChildAt(0) as? ViewGroup)?.let { strip ->
                            unclippedViews += strip
                            nextContrastViews[strip] = dark
                        }
                        live[tabs] = ControlSpec(ControlKind.TAB_CAPSULE)
                    }
                }

                val pages = findCollectionPages(pager)
                val visiblePage = findVisibleCollectionPage(pages) ?: pages.firstOrNull()
                var visibleRow: ViewGroup? = null
                var visibleLowerPager: View? = null

                for (page in pages) {
                    unclippedViews += page
                    val row = page.findViewById<ViewGroup>(page.biliId("top_container"))
                    val lowerPager = page.findViewById<View>(page.biliId("view_pager"))
                    if (lowerPager != null) {
                        if (lowerPager is ViewGroup) unclippedViews += lowerPager
                        val anchor = pagerAnchors.getOrPut(lowerPager) { ConstraintTopAnchor(lowerPager) }
                        if (anchor.pinToParentTop()) {
                            activeAnchors += lowerPager
                            if (lowerPager.top > 0) {
                                translatedRows[lowerPager] = -lowerPager.top.toFloat()
                            } else {
                                translatedRows[lowerPager] = 0f
                            }
                        }
                    }
                    val rowShown = row != null && row.isShown
                    if (row != null) {
                        clearedBackgroundViews += row
                        elevatedViews += row
                        unclippedViews += row
                        nextContrastViews[row] = dark
                        val lowerTabs = row.findViewById<ViewGroup>(row.biliId("tab_layout"))
                        val rightActions = row.findViewById<ViewGroup>(row.biliId("right_button"))
                        for (i in 0 until row.childCount) {
                            val child = row.getChildAt(i)
                            if (child !== lowerTabs && child !== rightActions) {
                                clearedBackgroundViews += child
                            }
                        }
                        if (rightActions != null) {
                            clearedBackgroundViews += rightActions
                            unclippedViews += rightActions
                        }
                        if (rowShown) {
                            standardMargins[row] = MarginRequest(top = shellTotalHeight)
                            translatedRows[row] = (shellTotalHeight - row.top).toFloat()
                        }
                    }
                    val rowHeight = if (rowShown && row != null) {
                        row.height.takeIf { it > 0 } ?: dp(52f)
                    } else 0
                    val listInset = shellTotalHeight + rowHeight
                    val listRoot = lowerPager ?: page
                    for (list in findRecyclerViews(listRoot)) {
                        activeLists[list] = listInset
                    }
                    if (page === visiblePage) {
                        visibleRow = row?.takeIf { it.isShown }
                        visibleLowerPager = lowerPager
                    }
                }

                // Configure the visible collection page's second row: 1 category capsule + right icon buttons.
                visibleRow?.let { row ->
                    row.findViewById<ViewGroup>(row.biliId("tab_layout"))?.takeIf { it.isShown }?.let { tabs ->
                        standardMargins[tabs] = MarginRequest(
                            left = edgeInset,
                            start = edgeInset,
                            right = actionGap,
                            end = actionGap,
                        )
                        unclippedViews += tabs
                        (tabs.getChildAt(0) as? ViewGroup)?.let { strip ->
                            unclippedViews += strip
                            val savedStripPad = originalPaddings[strip]
                            standardPaddings[strip] = PaddingRequest(
                                stripPadding,
                                savedStripPad?.top ?: strip.paddingTop,
                                stripPadding,
                                savedStripPad?.bottom ?: strip.paddingBottom,
                            )
                            val titleId = strip.biliId("tab_title")
                            val dividerId = strip.biliId("divider")
                            for (i in 0 until strip.childCount) {
                                val tab = strip.getChildAt(i)
                                desiredMinWidths[tab] = 0
                                val label = if (titleId != View.NO_ID) tab.findViewById<View>(titleId) else null
                                val divider = if (dividerId != View.NO_ID) tab.findViewById<View>(dividerId) else null
                                val hasVisibleDivider = divider != null && divider.visibility == View.VISIBLE
                                if (label != null) {
                                    val savedLabelPad = originalPaddings[label]
                                    standardPaddings[label] = PaddingRequest(
                                        subTabTitlePad,
                                        savedLabelPad?.top ?: label.paddingTop,
                                        subTabTitlePad,
                                        savedLabelPad?.bottom ?: label.paddingBottom,
                                    )
                                    val prevDivider = if (i > 0 && dividerId != View.NO_ID) {
                                        strip.getChildAt(i - 1)?.findViewById<View>(dividerId)?.visibility == View.VISIBLE
                                    } else false
                                    val startMargin = if (prevDivider) subTabDividerMargin else subTabTitleMargin
                                    val endMargin = if (hasVisibleDivider) subTabDividerMargin else subTabTitleMargin
                                    standardMargins[label] = MarginRequest(
                                        left = startMargin,
                                        start = startMargin,
                                        right = endMargin,
                                        end = endMargin,
                                    )
                                }
                            }
                        }
                        live[tabs] = ControlSpec(ControlKind.TAB_CAPSULE)
                    }
                    row.findViewById<ViewGroup>(row.biliId("right_button"))?.takeIf { it.isShown }?.let { actions ->
                        standardMargins[actions] = MarginRequest(right = edgeInset, end = edgeInset)
                        var visibleIconIndex = 0
                        for (name in listOf("icon_1", "icon_2", "icon_3")) {
                            val id = actions.biliId(name)
                            val icon = if (id == View.NO_ID) null else actions.findViewById<View>(id)
                            if (icon != null && icon.isShown && icon.width > 0 && icon.height > 0) {
                                live[icon] = ControlSpec(ControlKind.ICON)
                                standardSizes[icon] = SizeRequest(
                                    width = componentControlSize,
                                    height = componentControlSize,
                                )
                                val gapStart = if (visibleIconIndex == 0) 0 else actionGap
                                standardMargins[icon] = MarginRequest(
                                    left = gapStart,
                                    start = gapStart,
                                    right = 0,
                                    end = 0,
                                )
                                visibleIconIndex++
                            }
                        }
                    }
                }

                applyFitsSystemWindows(desiredNoFitsViews)
                applyClearedBackgrounds(clearedBackgroundViews)
                applyChromeElevations(elevatedViews)
                applyUnclipped(unclippedViews)
                applyMinWidths(desiredMinWidths)
                applyStandardSizes(standardSizes)
                applyStandardMargins(standardMargins)
                applyStandardPaddings(standardPaddings)
                applyRowTranslations(translatedRows)
                applyPagerAnchors(activeAnchors)
                applyListInsets(activeLists)
                applyContrast(nextContrastViews)

                // Progressive blur + local skin over the underlapped content, identical to BilibiliSearchPage.
                val blurHost = visiblePage ?: body
                val hostWidth = (blurHost.width.takeIf { it > 0 } ?: decor.width).coerceAtLeast(1)
                val visibleRowHeight = visibleRow?.let { it.height.takeIf { h -> h > 0 } ?: dp(52f) } ?: 0
                val rowWindowBottom = visibleRow?.let { row ->
                    row.getLocationInWindow(rowPosition)
                    rowPosition[1] + visibleRowHeight
                } ?: 0
                val blurHeight = (maxOf(shellTotalHeight + visibleRowHeight, rowWindowBottom) + dp(4f)).coerceAtLeast(1)

                val blur = ensureBlur(blurHost, hostWidth, blurHeight)
                val blurAnchor = pagerAnchors.getOrPut(blur) { ConstraintTopAnchor(blur) }
                if (blurAnchor.pinToParentTop(pinStart = true)) {
                    activeAnchors += blur
                }
                val blurParams = blur.layoutParams
                if (blurParams.width != hostWidth || blurParams.height != blurHeight) {
                    blurParams.width = hostWidth
                    blurParams.height = blurHeight
                    blur.layoutParams = blurParams
                }
                if (blur.width != hostWidth || blur.height != blurHeight) {
                    blur.measure(
                        View.MeasureSpec.makeMeasureSpec(hostWidth, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(blurHeight, View.MeasureSpec.EXACTLY),
                    )
                    blur.layout(0, 0, hostWidth, blurHeight)
                }
                blur.getLocationInWindow(blurPosition)
                if (abs(blurPosition[1]) > 1) blur.translationY -= blurPosition[1].toFloat()
                blur.setBlurViewport(0, blurHeight)
                blur.excludedSampleRoots = setOfNotNull(shell, visibleRow)
                blur.applyTopBlurConfig(config.searchBlur, dark)
                BilibiliLocalSkin.request(decor)
                blur.skinArtwork = if (dark) null else BilibiliLocalSkin.artwork?.tabHeader
                val backdropSource = visibleLowerPager?.takeIf { it.isAttachedToWindow } ?: pager
                blur.update(dark, backdropSource)

                // Include extra sample height below Row 2 so lens refraction at the bottom edge of Row 2
                // never samples past the end of the recorded backdrop node.
                val sampleHeight = (blurHeight + dp(48f)).coerceAtMost(decor.height.coerceAtLeast(blurHeight))
                val sample = if (blur.width > 0 && blur.height > 0) {
                    blur.sampleForGlass(
                        config,
                        refresh = backdropDirty || backdropSource.isDirty,
                        minimumHeight = sampleHeight,
                    )
                } else null
                backdropDirty = false
                val glassSource = if (sample == null) backdropSource else blur

                surfaces.keys.filter { it !in live }.toList().forEach { view ->
                    surfaces.remove(view)?.restore()
                }
                for ((view, spec) in live) {
                    val control = surfaces.getOrPut(view) { GlassControl(view, spec.kind, spec.tintForeground) }
                    control.update(config, dark, glassSource, sample)
                }
            }.onFailure {
                clear()
                android.util.Log.w("LiquidTabFavorites", "Favorites glass unavailable", it)
            }
            return true
        }

        private fun ensureBlur(host: ViewGroup, width: Int, height: Int): BilibiliProgressiveBlur {
            val current = headerBlur
            if (current != null && current.parent === host) return current
            removeBlur()
            return BilibiliProgressiveBlur(activity, "favorites").apply {
                sampleVisibleContentOnly = true
                clipSkinToViewport = true
                elevation = dp(1f).toFloat()
                outlineAmbientShadowColor = Color.TRANSPARENT
                outlineSpotShadowColor = Color.TRANSPARENT
                host.addView(this, ViewGroup.LayoutParams(width, height))
                headerBlur = this
                backdropDirty = true
            }
        }

        private fun removeBlur() {
            headerBlur?.let { blur ->
                pagerAnchors.remove(blur)
                blur.release()
                (blur.parent as? ViewGroup)?.removeView(blur)
            }
            headerBlur = null
        }

        @Suppress("DEPRECATION")
        private fun updateStatusBar(dark: Boolean) {
            val window = activity.window ?: return
            if (nativeStatusBarColor == null) nativeStatusBarColor = window.statusBarColor
            if (window.statusBarColor != Color.TRANSPARENT) window.statusBarColor = Color.TRANSPARENT
            val controller = window.insetsController
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            if (controller != null) {
                val current = controller.systemBarsAppearance and mask
                if (nativeStatusBarAppearance == null || current != appliedStatusBarAppearance) {
                    nativeStatusBarAppearance = current
                }
                val desired = if (dark) 0 else mask
                if (current != desired) controller.setSystemBarsAppearance(desired, mask)
                appliedStatusBarAppearance = desired
            }
            val legacyMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val flags = decor.systemUiVisibility
            val legacy = flags and legacyMask
            if (nativeLegacyStatusBar == null || legacy != appliedLegacyStatusBar) {
                nativeLegacyStatusBar = legacy
            }
            val desiredLegacy = if (dark) 0 else legacyMask
            if (legacy != desiredLegacy) {
                decor.systemUiVisibility = (flags and legacyMask.inv()) or desiredLegacy
            }
            appliedLegacyStatusBar = desiredLegacy
        }

        @Suppress("DEPRECATION")
        private fun restoreStatusBar() {
            val window = activity.window
            nativeStatusBarColor?.let { color ->
                if (window != null && window.statusBarColor == Color.TRANSPARENT) {
                    window.statusBarColor = color
                }
            }
            nativeStatusBarColor = null
            val controller = window?.insetsController
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val originalAppearance = nativeStatusBarAppearance
            if (controller != null && originalAppearance != null &&
                controller.systemBarsAppearance and mask == appliedStatusBarAppearance
            ) {
                controller.setSystemBarsAppearance(originalAppearance, mask)
            }
            val legacyMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val flags = decor.systemUiVisibility
            val legacy = nativeLegacyStatusBar
            if (legacy != null && flags and legacyMask == appliedLegacyStatusBar && flags and legacyMask != legacy) {
                decor.systemUiVisibility = (flags and legacyMask.inv()) or legacy
            }
            nativeStatusBarAppearance = null
            appliedStatusBarAppearance = null
            nativeLegacyStatusBar = null
            appliedLegacyStatusBar = null
        }

        private fun applyFitsSystemWindows(desiredNoFits: Set<View>) {
            originalFitsSystemWindows.keys.filter { it !in desiredNoFits }.toList().forEach { view ->
                val saved = originalFitsSystemWindows.remove(view) ?: return@forEach
                if (view.fitsSystemWindows != saved) view.fitsSystemWindows = saved
            }
            desiredNoFits.forEach { view ->
                originalFitsSystemWindows.putIfAbsent(view, view.fitsSystemWindows)
                if (view.fitsSystemWindows) view.fitsSystemWindows = false
            }
        }

        private fun applyMinWidths(desired: Map<View, Int>) {
            originalMinWidths.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalMinWidths.remove(view) ?: return@forEach
                if (view.minimumWidth != saved) view.minimumWidth = saved
            }
            desired.forEach { (view, minWidth) ->
                originalMinWidths.putIfAbsent(view, view.minimumWidth)
                if (view.minimumWidth != minWidth) view.minimumWidth = minWidth
            }
        }

        private fun applyClearedBackgrounds(desired: Set<View>) {
            originalBackgrounds.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalBackgrounds.remove(view)
                if (view.background == null) view.background = saved
            }
            desired.forEach { view ->
                if (!originalBackgrounds.containsKey(view)) {
                    originalBackgrounds[view] = view.background
                }
                if (view.background != null) view.background = null
            }
        }

        private fun applyChromeElevations(desired: Set<View>) {
            originalElevations.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalElevations.remove(view) ?: return@forEach
                view.translationZ = saved.translationZ
                view.elevation = saved.elevation
                view.outlineAmbientShadowColor = saved.ambientShadowColor
                view.outlineSpotShadowColor = saved.spotShadowColor
                view.stateListAnimator = saved.stateListAnimator
            }
            val z = dp(2f).toFloat()
            desired.forEach { view ->
                originalElevations.putIfAbsent(
                    view,
                    ChromeElevationSnapshot(
                        view.translationZ,
                        view.elevation,
                        view.outlineAmbientShadowColor,
                        view.outlineSpotShadowColor,
                        view.stateListAnimator,
                    ),
                )
                if (view.translationZ != z) view.translationZ = z
                if (view.elevation != 0f) view.elevation = 0f
                if (view.outlineAmbientShadowColor != Color.TRANSPARENT) {
                    view.outlineAmbientShadowColor = Color.TRANSPARENT
                }
                if (view.outlineSpotShadowColor != Color.TRANSPARENT) {
                    view.outlineSpotShadowColor = Color.TRANSPARENT
                }
                if (view.stateListAnimator != null) view.stateListAnimator = null
            }
        }

        private fun applyUnclipped(desired: Set<ViewGroup>) {
            originalClips.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalClips.remove(view) ?: return@forEach
                view.clipChildren = saved.clipChildren
                view.clipToPadding = saved.clipToPadding
            }
            desired.forEach { view ->
                originalClips.putIfAbsent(view, ClipSnapshot(view.clipChildren, view.clipToPadding))
                if (view.clipChildren) view.clipChildren = false
                if (view.clipToPadding) view.clipToPadding = false
            }
        }

        private fun applyStandardSizes(desired: Map<View, SizeRequest>) {
            originalSizes.keys.filter { it !in desired }.toList().forEach(::restoreSize)
            desired.forEach { (view, size) ->
                val params = view.layoutParams ?: return@forEach
                originalSizes.putIfAbsent(view, SizeSnapshot(params.width, params.height, readGravity(params)))
                val width = size.width ?: params.width
                val height = size.height ?: params.height
                val gravityChanged = size.gravity != null && writeGravity(params, size.gravity)
                if (params.width != width || params.height != height || gravityChanged) {
                    params.width = width
                    params.height = height
                    view.layoutParams = params
                }
            }
        }

        private fun restoreSize(view: View) {
            val saved = originalSizes.remove(view) ?: return
            val params = view.layoutParams ?: return
            val gravityChanged = saved.gravity != null && writeGravity(params, saved.gravity)
            if (params.width != saved.width || params.height != saved.height || gravityChanged) {
                params.width = saved.width
                params.height = saved.height
                view.layoutParams = params
            }
        }

        private fun readGravity(params: ViewGroup.LayoutParams): Int? = when (params) {
            is ActionBar.LayoutParams -> params.gravity
            is FrameLayout.LayoutParams -> params.gravity
            is LinearLayout.LayoutParams -> params.gravity
            else -> runCatching { params.javaClass.getField("gravity").getInt(params) }.getOrNull()
        }

        private fun writeGravity(params: ViewGroup.LayoutParams, gravity: Int): Boolean = when (params) {
            is ActionBar.LayoutParams -> if (params.gravity != gravity) { params.gravity = gravity; true } else false
            is FrameLayout.LayoutParams -> if (params.gravity != gravity) { params.gravity = gravity; true } else false
            is LinearLayout.LayoutParams -> if (params.gravity != gravity) { params.gravity = gravity; true } else false
            else -> runCatching {
                val field = params.javaClass.getField("gravity")
                if (field.getInt(params) != gravity) {
                    field.setInt(params, gravity)
                    true
                } else false
            }.getOrDefault(false)
        }

        private fun applyStandardMargins(desired: Map<View, MarginRequest>) {
            originalMargins.keys.filter { it !in desired }.toList().forEach(::restoreMargin)
            desired.forEach { (view, req) ->
                val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return@forEach
                originalMargins.putIfAbsent(
                    view,
                    MarginSnapshot(
                        params.leftMargin,
                        params.topMargin,
                        params.rightMargin,
                        params.bottomMargin,
                        params.marginStart,
                        params.marginEnd,
                    ),
                )
                val left = req.left ?: params.leftMargin
                val top = req.top ?: params.topMargin
                val right = req.right ?: params.rightMargin
                val bottom = req.bottom ?: params.bottomMargin
                val start = req.start ?: params.marginStart
                val end = req.end ?: params.marginEnd
                if (params.leftMargin != left || params.topMargin != top ||
                    params.rightMargin != right || params.bottomMargin != bottom ||
                    params.marginStart != start || params.marginEnd != end
                ) {
                    params.setMargins(left, top, right, bottom)
                    if (req.start != null) params.marginStart = start
                    if (req.end != null) params.marginEnd = end
                    view.layoutParams = params
                }
            }
        }

        private fun restoreMargin(view: View) {
            val saved = originalMargins.remove(view) ?: return
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (params.leftMargin != saved.left || params.topMargin != saved.top ||
                params.rightMargin != saved.right || params.bottomMargin != saved.bottom ||
                params.marginStart != saved.start || params.marginEnd != saved.end
            ) {
                params.setMargins(saved.left, saved.top, saved.right, saved.bottom)
                params.marginStart = saved.start
                params.marginEnd = saved.end
                view.layoutParams = params
            }
        }

        private fun applyStandardPaddings(desired: Map<View, PaddingRequest>) {
            originalPaddings.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalPaddings.remove(view) ?: return@forEach
                if (view.paddingLeft != saved.left || view.paddingTop != saved.top ||
                    view.paddingRight != saved.right || view.paddingBottom != saved.bottom
                ) {
                    view.setPadding(saved.left, saved.top, saved.right, saved.bottom)
                }
            }
            desired.forEach { (view, req) ->
                originalPaddings.putIfAbsent(
                    view,
                    PaddingSnapshot(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom),
                )
                if (view.paddingLeft != req.left || view.paddingTop != req.top ||
                    view.paddingRight != req.right || view.paddingBottom != req.bottom
                ) {
                    view.setPadding(req.left, req.top, req.right, req.bottom)
                }
            }
        }

        private fun applyRowTranslations(desired: Map<View, Float>) {
            originalTranslationsY.keys.filter { it !in desired }.toList().forEach { view ->
                val saved = originalTranslationsY.remove(view) ?: return@forEach
                if (view.translationY != saved) view.translationY = saved
            }
            desired.forEach { (view, targetY) ->
                originalTranslationsY.putIfAbsent(view, view.translationY)
                if (abs(view.translationY - targetY) > 0.5f) {
                    view.translationY = targetY
                }
            }
        }

        private fun applyPagerAnchors(active: Set<View>) {
            pagerAnchors.keys.filter { it !in active }.toList().forEach { view ->
                pagerAnchors.remove(view)?.restore()
            }
        }

        private fun applyListInsets(desired: Map<ViewGroup, Int>) {
            listInsets.keys.filter { it !in desired || !it.isAttachedToWindow }.toList().forEach { view ->
                listInsets.remove(view)?.restore()
            }
            desired.forEach { (view, extraTop) ->
                listInsets.getOrPut(view) { ListInsetState(view) }.apply(extraTop)
            }
        }

        private fun applyContrast(desired: Map<View, Boolean>) {
            contrastViews.filter { it !in desired }.forEach { view ->
                BilibiliTopBarContrast.remove(view)
                contrastViews.remove(view)
            }
            desired.forEach { (view, dark) ->
                contrastViews.add(view)
                BilibiliTopBarContrast.register(view, dark)
            }
        }

        private fun dp(value: Float): Int =
            (value * activity.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

        private fun discover() {
            val toolbarId = decor.biliId("nav_top_bar")
            val toolbar = if (toolbarId == View.NO_ID) null else decor.findViewById<ViewGroup>(toolbarId)
            val containerId = decor.biliId("tool_bar_container")
            val shell = toolbar?.parent as? ViewGroup
            if (toolbar == null || shell == null || shell.id != containerId) {
                contentRoot = null
                toolbarShell = null
                mainToolbar = null
                bodyContainer = null
                mainPager = null
                return
            }
            val root = shell.parent as? ViewGroup
            val pagerId = decor.biliId("view_pager")
            val pager = if (root != null && pagerId != View.NO_ID) root.findViewById<ViewGroup>(pagerId) else null
            val body = pager?.parent as? ViewGroup
            contentRoot = root
            toolbarShell = shell
            mainToolbar = toolbar
            bodyContainer = if (body?.parent === root) body else pager
            mainPager = pager
        }

        private fun findCollectionPages(root: View): List<ViewGroup> {
            val id = root.biliId("top_container")
            if (id == View.NO_ID) return emptyList()
            val pages = ArrayList<ViewGroup>(3)
            val queue = ArrayDeque<View>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited++ < 450) {
                val next = queue.removeFirst()
                if (next.id == id && next.parent is ViewGroup) {
                    val page = next.parent as ViewGroup
                    if (page.isAttachedToWindow && page !in pages) {
                        pages += page
                    }
                    continue
                }
                if (next is ViewGroup && next.isShown) {
                    for (i in 0 until next.childCount) queue.add(next.getChildAt(i))
                }
            }
            return pages
        }

        private fun findVisibleCollectionPage(pages: List<ViewGroup>): ViewGroup? =
            pages.firstOrNull { page ->
                page.isShown &&
                    page.getGlobalVisibleRect(visibleBounds) &&
                    visibleBounds.width() > page.width / 2
            }

        private fun findRecyclerViews(root: View): List<ViewGroup> {
            val result = ArrayList<ViewGroup>(4)
            val queue = ArrayDeque<View>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited++ < 350) {
                val next = queue.removeFirst()
                if (!next.isAttachedToWindow) continue
                if (next is ViewGroup) {
                    val isRecycler = generateSequence(next.javaClass as Class<*>?) { it.superclass }
                        .any { it.name == "androidx.recyclerview.widget.RecyclerView" }
                    val isViewPager2Internal = (next.parent as? View)?.javaClass?.name ==
                        "androidx.viewpager2.widget.ViewPager2"
                    if (isRecycler && !isViewPager2Internal) {
                        result += next
                        continue
                    }
                    for (i in 0 until next.childCount) queue.add(next.getChildAt(i))
                }
            }
            return result
        }

        private fun clear() {
            removeBlur()
            surfaces.values.forEach { it.restore() }
            surfaces.clear()
            listInsets.values.forEach { it.restore() }
            listInsets.clear()
            pagerAnchors.values.forEach { it.restore() }
            pagerAnchors.clear()
            originalTranslationsY.forEach { (view, saved) -> view.translationY = saved }
            originalTranslationsY.clear()
            originalPaddings.keys.toList().forEach { view ->
                val saved = originalPaddings.remove(view) ?: return@forEach
                view.setPadding(saved.left, saved.top, saved.right, saved.bottom)
            }
            originalMargins.keys.toList().forEach(::restoreMargin)
            originalSizes.keys.toList().forEach(::restoreSize)
            originalMinWidths.forEach { (view, saved) -> view.minimumWidth = saved }
            originalMinWidths.clear()
            originalFitsSystemWindows.forEach { (view, saved) -> view.fitsSystemWindows = saved }
            originalFitsSystemWindows.clear()
            originalClips.forEach { (view, saved) ->
                if (view is ViewGroup) {
                    view.clipChildren = saved.clipChildren
                    view.clipToPadding = saved.clipToPadding
                }
            }
            originalClips.clear()
            originalElevations.forEach { (view, saved) ->
                view.translationZ = saved.translationZ
                view.elevation = saved.elevation
                view.outlineAmbientShadowColor = saved.ambientShadowColor
                view.outlineSpotShadowColor = saved.spotShadowColor
                view.stateListAnimator = saved.stateListAnimator
            }
            originalElevations.clear()
            originalBackgrounds.forEach { (view, saved) ->
                if (view.background == null) view.background = saved
            }
            originalBackgrounds.clear()
            contrastViews.forEach(BilibiliTopBarContrast::remove)
            contrastViews.clear()
            latchedStatusInset = 0
            latchedToolbarHeight = 0
            restoreStatusBar()
        }

        fun stop() {
            stopped = true
            observer?.takeIf { it.isAlive }?.let {
                it.removeOnPreDrawListener(this)
                it.removeOnGlobalLayoutListener(this)
                it.removeOnScrollChangedListener(this)
            }
            observer = null
            clear()
            contentRoot = null
            toolbarShell = null
            mainToolbar = null
            bodyContainer = null
            mainPager = null
        }
    }

    private data class SavedIconTint(
        val tintList: ColorStateList?,
        val tintMode: PorterDuff.Mode?,
        val colorFilter: ColorFilter?,
        val drawable: Drawable?,
        val drawableColorFilter: ColorFilter?,
    )

    private class GlassControl(
        private val view: View,
        private val kind: ControlKind,
        private val tintForeground: Boolean = false,
    ) {
        private var nativeBackground: Drawable? = view.background
        private var nativeTint: ColorStateList? = view.backgroundTintList
        private val nativeClipToOutline = view.clipToOutline
        private val childBackgrounds = WeakHashMap<View, Drawable?>()
        private val childTints = WeakHashMap<View, ColorStateList?>()
        private val savedIcons = WeakHashMap<ImageView, SavedIconTint>()
        private var appliedDark: Boolean? = null
        private var appliedIconColor: Int = 0
        private var appliedTintList: ColorStateList? = null
        private var appliedColorFilter: PorterDuffColorFilter? = null
        private var applied = false
        private val glass = BilibiliTopBarGlass(view).apply {
            inputSurface = false
            outerShadowEnabled = false
            useOriginalSketchMotion = true
            clipContentToSurface = true
            requireVisibleBoundsForTouch = true
            if (kind == ControlKind.TAB_CAPSULE) restingContentInsetDp = 4f
            setMotionContent(listOf(view))
        }
        private val standardBackground = StandardGlassBackground(view, glass, kind)

        fun update(config: GlassConfig, dark: Boolean, source: View?, recording: RenderNode?) {
            if (kind == ControlKind.TAB_CAPSULE) {
                val strip = (view as? ViewGroup)?.getChildAt(0) as? ViewGroup
                if (strip != null) {
                    val titleId = strip.biliId("tab_title")
                    for (index in 0 until strip.childCount) {
                        val tab = strip.getChildAt(index)
                        if (tab.background != null) {
                            childBackgrounds.putIfAbsent(tab, tab.background)
                            tab.background = null
                        }
                        if (tab.backgroundTintList != null) {
                            childTints.putIfAbsent(tab, tab.backgroundTintList)
                            tab.backgroundTintList = null
                        }
                        val label = if (titleId != View.NO_ID) tab.findViewById<View>(titleId) else null
                        if (label?.background != null) {
                            childBackgrounds.putIfAbsent(label, label.background)
                            label.background = null
                        }
                    }
                }
                if (view.clipToOutline) view.clipToOutline = false
            }
            if (view.backgroundTintList != null) {
                nativeTint = view.backgroundTintList
                view.backgroundTintList = null
            }
            if (view.background !== standardBackground) {
                nativeBackground = view.background
                view.background = standardBackground
            }
            if (tintForeground) applyIconForeground(dark)
            applied = true
            standardBackground.refreshGeometry()
            glass.backdropBaseColor = if (dark) 0xff17181a.toInt() else Color.WHITE
            glass.update(config, dark, source, recording)
            if (source?.isDirty == true) glass.refreshBackdrop()
        }

        private fun applyIconForeground(dark: Boolean) {
            val iconColor = BilibiliFavoritesTopBarGeometry.iconForegroundColor(dark)
            val themeChanged = appliedDark != dark
            if (themeChanged || appliedColorFilter == null || appliedIconColor != iconColor) {
                appliedDark = dark
                appliedIconColor = iconColor
                appliedTintList = ColorStateList.valueOf(iconColor)
                appliedColorFilter = PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN)
            }
            val filter = appliedColorFilter ?: return
            val tintList = appliedTintList ?: return
            val stack = ArrayDeque<View>()
            stack.addLast(view)
            while (stack.isNotEmpty()) {
                val next = stack.removeLast()
                if (next is ImageView) {
                    val drawable = next.drawable
                    val existing = savedIcons[next]
                    if (existing == null) {
                        savedIcons[next] = SavedIconTint(
                            tintList = next.imageTintList,
                            tintMode = next.imageTintMode,
                            colorFilter = next.colorFilter,
                            drawable = drawable,
                            drawableColorFilter = drawable?.colorFilter,
                        )
                    } else if (drawable !== existing.drawable && drawable?.colorFilter !== filter) {
                        savedIcons[next] = existing.copy(
                            drawable = drawable,
                            drawableColorFilter = drawable?.colorFilter,
                        )
                    }
                    var changed = themeChanged
                    if (next.imageTintList?.defaultColor != iconColor) {
                        next.imageTintList = tintList
                        changed = true
                    }
                    if (next.imageTintMode != PorterDuff.Mode.SRC_IN) {
                        next.imageTintMode = PorterDuff.Mode.SRC_IN
                        changed = true
                    }
                    if (next.colorFilter !== filter) {
                        next.colorFilter = filter
                        changed = true
                    }
                    if (drawable != null && drawable.colorFilter !== filter) {
                        drawable.colorFilter = filter
                        changed = true
                    }
                    if (changed) next.invalidate()
                }
                if (next is ViewGroup) {
                    for (index in 0 until next.childCount) stack.addLast(next.getChildAt(index))
                }
            }
        }

        fun restore() {
            standardBackground.release()
            if (applied && view.background === standardBackground) view.background = nativeBackground
            if (applied && view.backgroundTintList == null) view.backgroundTintList = nativeTint
            if (applied && kind == ControlKind.TAB_CAPSULE) view.clipToOutline = nativeClipToOutline
            val filter = appliedColorFilter
            savedIcons.forEach { (iv, saved) ->
                val drawable = iv.drawable
                if (iv.colorFilter === filter || filter == null) iv.colorFilter = saved.colorFilter
                if (drawable != null && (drawable.colorFilter === filter || filter == null)) {
                    drawable.colorFilter = if (drawable === saved.drawable) saved.drawableColorFilter else null
                }
                iv.imageTintList = saved.tintList
                iv.imageTintMode = saved.tintMode
                iv.invalidate()
            }
            savedIcons.clear()
            appliedDark = null
            appliedTintList = null
            appliedColorFilter = null
            childBackgrounds.forEach { (child, bg) ->
                if (child.background == null) child.background = bg
            }
            childBackgrounds.clear()
            childTints.forEach { (child, tint) ->
                if (child.backgroundTintList == null) child.backgroundTintList = tint
            }
            childTints.clear()
            applied = false
        }
    }

    /**
     * Projects either a 44dp square icon surface or a 44dp unified category
     * capsule inside the host View's bounds without altering hit testing.
     */
    private class StandardGlassBackground(
        private val view: View,
        private val glass: BilibiliTopBarGlass,
        private val kind: ControlKind,
    ) : Drawable(), Drawable.Callback {
        private val geometry = Rect()
        private val density get() = view.resources.displayMetrics.density

        init { glass.callback = this }

        fun refreshGeometry() {
            val outer = bounds
            if (outer.isEmpty) return
            val standard = when (kind) {
                ControlKind.ICON -> BilibiliFavoritesTopBarGeometry.standardBounds(
                    outer.left, outer.top, outer.right, outer.bottom, density, icon = true, labelWidthPx = 0f,
                )
                ControlKind.TAB_CAPSULE -> {
                    val (contentLeft, contentRight) = tabStripSpan(view as? ViewGroup)
                    BilibiliFavoritesTopBarGeometry.tabCapsuleBounds(
                        outer.left, outer.top, outer.right, outer.bottom, density, contentLeft, contentRight,
                    )
                }
            }
            if (standard == null) {
                geometry.setEmpty()
            } else {
                geometry.set(standard[0], standard[1], standard[2], standard[3])
            }
            if (glass.bounds != geometry) glass.bounds = geometry
        }

        private fun tabStripSpan(tabs: ViewGroup?): Pair<Int, Int> {
            val strip = tabs?.getChildAt(0) as? ViewGroup ?: return 0 to 0
            var firstLeft = Int.MAX_VALUE
            var lastRight = Int.MIN_VALUE
            for (index in 0 until strip.childCount) {
                val child = strip.getChildAt(index)
                if (!child.isShown || child.width <= 0 || child.height <= 0) continue
                firstLeft = minOf(firstLeft, child.left)
                lastRight = maxOf(lastRight, child.right)
            }
            if (firstLeft >= lastRight) return 0 to 0
            val left = strip.left + (firstLeft - strip.paddingLeft).coerceAtMost(0) - tabs.scrollX
            val right = strip.left + lastRight + strip.paddingRight - tabs.scrollX
            return left to right
        }

        override fun onBoundsChange(bounds: Rect) = refreshGeometry()

        override fun draw(canvas: Canvas) {
            refreshGeometry()
            if (!geometry.isEmpty) glass.draw(canvas)
        }

        fun release() {
            glass.release()
            glass.callback = null
        }

        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) =
            scheduleSelf(what, `when`)
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
