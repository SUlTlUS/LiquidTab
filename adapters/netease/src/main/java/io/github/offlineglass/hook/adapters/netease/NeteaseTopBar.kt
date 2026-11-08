package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.ProgressiveBackdropBlur
import java.lang.ref.WeakReference

/** The header survives category changes. Each feed owns its scrolling inset. */
internal class NeteaseTopBar(activity: Activity) {
    private val activityRef = WeakReference(activity)
    private var blur: ProgressiveBackdropBlur? = null
    private var title: View? = null
    private var scene: View? = null
    private var glass: NeteaseTopGlass? = null
    private var controls: NeteaseTopControls? = null
    private var originalTitleBackground: Drawable? = null
    private val ornaments = LinkedHashMap<View, Float>()
    private var checkedAt = 0L
    private val rect = Rect()
    private class FeedState(val body: ViewGroup, val bodyTop: Int, val feedTop: Int, val clip: Boolean,
        val reactContent: View?, val contentTop: Int, val contentTranslation: Float)
    private val feeds = LinkedHashMap<ViewGroup, FeedState>()
    private val anchorListeners = HashMap<ViewGroup, View.OnLayoutChangeListener>()

    fun update(enabled: Boolean, config: GlassConfig): Boolean {
        if (!enabled || !config.pageHooks.topBar) { restore(); return false }
        val activity = activityRef.get() ?: return false
        val now = SystemClock.uptimeMillis()
        if (now - checkedAt < 160L && title?.isAttachedToWindow == true) {
            refresh(config)
            return false
        }
        checkedAt = now
        fun find(name: String): View? = activity.findViewById(activity.resources.getIdentifier(name, "id", activity.packageName))
        val nextTitle = find("title_layout")
        val pager = find("arkViewPager")
        val host = nextTitle?.parent as? FrameLayout
        val visible = nextTitle != null && host != null && pager != null &&
            nextTitle.getGlobalVisibleRect(rect) && !rect.isEmpty
        if (!visible) {
            // Cached/offscreen categories must not be restored and re-laid out
            // in the middle of a pager transition.
            if (title?.isAttachedToWindow == false) restore()
            blur?.visibility = View.INVISIBLE
            return false
        }
        nextTitle!!; host!!; pager!!
        var changed = false
        if (title !== nextTitle) {
            restore()
            title = nextTitle
            originalTitleBackground = nextTitle.background
            controls = NeteaseTopControls(nextTitle).also { it.update() }
            glass = NeteaseTopGlass(nextTitle)
            nextTitle.background = glass
            blur = ProgressiveBackdropBlur(activity, "netease-home").also {
                host.addView(it, host.indexOfChild(nextTitle), FrameLayout.LayoutParams(-1, 1))
            }
            XposedBridge.log("[LiquidTab][NeteaseTop] stable header attached")
            changed = true
        }
        // arkViewPager is a content sibling of the header/effect. Sampling it
        // follows the real pager animation without recording the glass itself.
        scene = pager
        val nextFeed = findVerticalFeed(pager, activity.resources.displayMetrics.density)
        feeds.entries.toList().filter { !it.key.isAttachedToWindow && it.key !== nextFeed }.forEach { (list, state) ->
            anchorListeners.remove(list)?.let(list::removeOnLayoutChangeListener)
            feeds.remove(list)
            restoreFeed(list, state, feeds.values.none { it.body === state.body })
        }
        if (nextFeed != null) {
            val state = feeds.getOrPut(nextFeed) {
                val ancestors = generateSequence(nextFeed.parent as? ViewGroup) { it.parent as? ViewGroup }.toList()
                val known = feeds.values.firstOrNull { it.body in ancestors }
                val body = known?.body ?: ancestors.firstOrNull { it.paddingTop in 1..nextTitle.bottom }
                    ?: nextFeed.parent as ViewGroup
                val reactContent = if (nextFeed.javaClass.name == "com.facebook.react.views.scroll.ReactScrollView")
                    nextFeed.getChildAt(0) else null
                FeedState(body, known?.bodyTop ?: body.paddingTop, nextFeed.paddingTop, nextFeed.clipToPadding,
                    reactContent, reactContent?.top ?: 0, reactContent?.translationY ?: 0f)
            }
            if (state.bodyTop > 0) {
                val inset = state.feedTop + state.bodyTop
                if (state.body.paddingTop != 0 || nextFeed.paddingTop != inset) {
                    preserveAnchor(nextFeed, state)
                    if (state.body.paddingTop != 0) state.body.setPadding(
                        state.body.paddingLeft, 0, state.body.paddingRight, state.body.paddingBottom)
                    if (nextFeed.paddingTop != inset) nextFeed.setPadding(
                        nextFeed.paddingLeft, inset, nextFeed.paddingRight, nextFeed.paddingBottom)
                    changed = true
                }
                nextFeed.clipToPadding = false
                positionReactContent(state)
            }
        }
        suppressOrnaments(host.parent as? ViewGroup ?: host)
        val height = nextTitle.bottom + (24f * activity.resources.displayMetrics.density).toInt()
        blur?.let {
            it.visibility = View.VISIBLE
            if (it.layoutParams.height != height) {
                it.layoutParams = (it.layoutParams as FrameLayout.LayoutParams).apply { this.height = height }
                changed = true
            }
        }
        refresh(config)
        return changed
    }

    private fun applicationDark(): Boolean {
        // Use the native header's themed foreground, including custom skins.
        // The selected label is normally the brightest; inactive labels may be gray.
        fun luminance(view: View): Double? {
            if (view.visibility != View.VISIBLE) return null
            if (view is TextView && view.text.isNotEmpty())
                return ColorUtils.calculateLuminance(view.currentTextColor)
            val group = view as? ViewGroup ?: return null
            return (0 until group.childCount).mapNotNull { luminance(group.getChildAt(it)) }.maxOrNull()
        }
        val header = title
        val labels = header?.findViewById<View>(header.resources.getIdentifier(
            "tl_custom_theme", "id", header.context.packageName))
        labels?.let { luminance(it) }?.let { return it > .5 }
        return runCatching {
            val activity = activityRef.get() ?: return@runCatching false
            val type = XposedHelpers.findClass("com.netease.cloudmusic.theme.core.ResourceRouter", activity.classLoader)
            val router = type.getMethod("getInstance").invoke(null)
            XposedHelpers.callMethod(router, "isNightTheme") as Boolean ||
                XposedHelpers.callMethod(router, "isBlackTheme") as Boolean
        }.getOrDefault(false)
    }

    private fun refresh(config: GlassConfig) {
        val dark = applicationDark()
        controls?.update()
        glass?.let { it.update(config, dark, scene); it.refreshBackdrop() }
        blur?.let { it.update(dark, scene); it.invalidate() }
        // Native category/theme callbacks may write alpha again between scans.
        ornaments.keys.forEach { if (it.alpha != 0f) it.alpha = 0f }
        feeds.values.forEach(::positionReactContent)
    }

    private fun suppressOrnaments(root: ViewGroup) {
        val id = root.resources.getIdentifier("tabLayoutBgView", "id", root.context.packageName)
        if (id == 0) return
        fun visit(view: View) {
            if (view.id == id) {
                ornaments.getOrPut(view) { view.alpha }
                if (view.alpha != 0f) view.alpha = 0f
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
        }
        visit(root)
        ornaments.entries.toList().filter { !it.key.isAttachedToWindow }.forEach { (view, alpha) ->
            if (view.alpha == 0f) view.alpha = alpha
            ornaments.remove(view)
        }
    }

    private fun positionReactContent(state: FeedState) {
        val child = state.reactContent ?: return
        // Yoga owns the RN content's layout, so Android padding alone does not
        // move it. Apply the scrolling inset in content coordinates instead.
        val translation = state.contentTranslation + state.bodyTop - (child.top - state.contentTop)
        if (child.translationY != translation) child.translationY = translation
    }

    fun restore() {
        controls?.restore(); controls = null
        title?.let { if (it.background === glass) it.background = originalTitleBackground }
        glass?.release(); glass = null; originalTitleBackground = null
        blur?.let { (it.parent as? ViewGroup)?.removeView(it); it.release() }; blur = null
        anchorListeners.forEach { (list, listener) -> list.removeOnLayoutChangeListener(listener) }
        anchorListeners.clear()
        feeds.forEach { (list, state) -> restoreFeed(list, state, true) }
        feeds.clear()
        ornaments.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
        ornaments.clear()
        title = null; scene = null
    }

    private fun restoreFeed(list: ViewGroup, state: FeedState, restoreBody: Boolean) {
        state.reactContent?.translationY = state.contentTranslation
        if (list.paddingTop == state.feedTop + state.bodyTop)
            list.setPadding(list.paddingLeft, state.feedTop, list.paddingRight, list.paddingBottom)
        list.clipToPadding = state.clip
        if (restoreBody && state.body.paddingTop == 0)
            state.body.setPadding(state.body.paddingLeft, state.bodyTop, state.body.paddingRight, state.body.paddingBottom)
    }

    private fun preserveAnchor(list: ViewGroup, state: FeedState) {
        if (anchorListeners.containsKey(list)) return
        val child = list.getChildAt(0) ?: return
        val previous = IntArray(2).also(child::getLocationInWindow)
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                list.removeOnLayoutChangeListener(this)
                anchorListeners.remove(list)
                list.post {
                    if (feeds[list] !== state || child.parent !== list || !child.isAttachedToWindow) return@post
                    val current = IntArray(2).also(child::getLocationInWindow)
                    val delta = current[1] - previous[1]
                    if (delta != 0) list.scrollBy(0, delta)
                }
            }
        }
        anchorListeners[list] = listener
        list.addOnLayoutChangeListener(listener)
    }

    private fun findVerticalFeed(view: View, density: Float): ViewGroup? {
        if (!view.isShown || !view.getGlobalVisibleRect(rect) || rect.isEmpty || view !is ViewGroup) return null
        if (view.height > 300f * density && rect.width() > view.rootView.width * .7f &&
            !view.javaClass.name.contains("ViewPager2") &&
            (view is ScrollView || generateSequence(view.javaClass as Class<*>?) { it.superclass }
                .any { it.name == "androidx.recyclerview.widget.RecyclerView" || it.name == "androidx.core.widget.NestedScrollView" })) {
            val vertical = view is ScrollView || view.canScrollVertically(-1) || view.canScrollVertically(1) || runCatching {
                val manager = view.javaClass.getMethod("getLayoutManager").invoke(view)
                manager != null && manager.javaClass.getMethod("canScrollVertically").invoke(manager) == true
            }.getOrDefault(false)
            if (vertical) return view
        }
        for (index in 0 until view.childCount) findVerticalFeed(view.getChildAt(index), density)?.let { return it }
        return null
    }
}
