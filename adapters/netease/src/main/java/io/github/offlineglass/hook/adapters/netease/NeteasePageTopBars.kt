package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.NativeViewportGlass
import io.github.offlineglass.rendering.NativeGlassFusion
import io.github.offlineglass.rendering.ProgressiveBackdropBlur
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Keep each cached page's native toolbar and touch owners intact. */
internal class NeteasePageTopBars(activity: Activity) {
    private val activityRef = WeakReference(activity)
    private val sessions = LinkedHashMap<ViewGroup, Session>()
    private var nextScan = 0L
    private val rect = Rect()
    private val decisions = HashMap<String, String>()
    init { de.robv.android.xposed.XposedBridge.log("[LiquidTab][PageTop] secondary bridge created") }
    private fun report(page: String, value: String) {
        if (decisions.put(page, value) != value) de.robv.android.xposed.XposedBridge.log("[LiquidTab][PageTop] $page $value")
    }

    fun update(enabled: Boolean, config: GlassConfig): Boolean {
        if (!enabled || !config.pageHooks.topBar) { restore(); return false }
        val activity = activityRef.get() ?: return false
        val now = android.os.SystemClock.uptimeMillis()
        var changed = false
        if (now >= nextScan) {
            nextScan = now + 180L
            for (name in listOf("socialRootContainer")) {
                val page = activity.findViewById<ViewGroup>(activity.resources.getIdentifier(name, "id", activity.packageName))
                if (page == null) { report(name, "no page"); continue }
                if (!visible(page)) { report(name, "offscreen"); continue }
                val feed = findFeed(page)
                if (feed == null) { report(name, "no vertical feed"); continue }
                val header = find(page, "socialAppbarContainer") as? ViewGroup
                if (header == null) { report(name, "no header feed=${feed.javaClass.name}"); continue }
                val old = sessions[page]
                if (old == null || old.header !== header || old.feed !== feed) {
                    old?.release()
                    val buttons = listOfNotNull(
                        find(header, "menuIconContainer"),
                        find(header, "searchIcon"), find(header, "postBtn"))
                    if (buttons.size >= 3) {
                        runCatching { Session(header, feed, page, buttons) }
                            .onSuccess { sessions[page] = it; changed = true }
                            .onFailure { report(name, "attach failed: $it") }
                    }
                    report(name, "buttons=${buttons.size} header=${header.javaClass.name}")
                }
            }
            sessions.entries.toList().filter { !it.key.isAttachedToWindow }.forEach { (page, session) ->
                session.release(); sessions.remove(page)
            }
        }
        sessions.forEach { (page, session) -> session.update(config, visible(page)) }
        return changed
    }

    private fun visible(view: View) = view.isShown && view.getGlobalVisibleRect(rect) &&
        rect.width() > view.rootView.width * .8f

    private fun findFeed(view: View): ViewGroup? {
        if (view !is ViewGroup || !view.isShown) return null
        if (verticalScroll(view) && view.height > 300f * density(view) && view.width > view.rootView.width * .8f) return view
        return children(view).firstNotNullOfOrNull(::findFeed)
    }

    fun restore() { sessions.values.forEach { it.release() }; sessions.clear() }

    private class Session(val header: ViewGroup, val feed: ViewGroup, page: ViewGroup, buttons: List<View>) {
        private val originals = LinkedHashMap<View, Drawable?>()
        private val alphas = LinkedHashMap<View, Float>()
        private val glass = ActionGlass(header, buttons)
        private val controls = NeteaseTopControls(header)
        private val blur = ProgressiveBackdropBlur(header.context, "netease-secondary")
        private val child = feed.getChildAt(0)
        private val body = generateSequence(feed.parent as? ViewGroup) { it.parent as? ViewGroup }
            .takeWhile { it !== page }.firstOrNull { it.paddingTop in 1..header.height }
        private val bodyTop = body?.paddingTop ?: 0
        private val feedTop = feed.paddingTop
        private val clip = feed.clipToPadding
        private val childTop = child?.top ?: 0
        private val childTranslation = child?.translationY ?: 0f
        private val position = IntArray(2)
        private val headerPosition = IntArray(2)
        private val blurOverlay = object : FrameLayout(header.context) {
            init {
                clipChildren = false
                clipToPadding = false
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(blur, LayoutParams(LayoutParams.MATCH_PARENT, 1))
            }

            override fun dispatchDraw(canvas: Canvas) {
                pinOverlay()
                super.dispatchDraw(canvas)
            }
        }
        private var scrollHooks = emptySet<XC_MethodHook.Unhook>()

        private fun pinOverlay() {
            feed.getLocationInWindow(position)
            // Pin the OUTER RenderNode too: a wrapper left at content Y=0 is
            // culled after one viewport, even when its child draws outside it.
            blurOverlay.translationX = feed.scrollX.toFloat()
            blurOverlay.translationY = feed.scrollY.toFloat()
            blur.translationY = -position[1].toFloat()
        }

        init {
            fun clear(view: View) {
                if (view.width >= header.width * .9f && view.height >= header.height) {
                    if (view.background != null) { originals[view] = view.background; background(view, null) }
                    if (view is ImageView) { alphas[view] = view.alpha; view.alpha = 0f }
                }
                if (view is ViewGroup) children(view).forEach(::clear)
            }
            originals[header] = header.background
            children(header).forEach(::clear)
            background(header, glass)
            find(header, "tab_bottom_line")?.let { alphas[it] = it.alpha; it.alpha = 0f }
            // Overlay only the scrolling branch: native toolbar siblings still
            // draw above it; the source child excludes this effect and the glass.
            feed.overlay.add(blurOverlay)
            // Observe the actual instance's scroll callback synchronously.
            // This runs during computeScroll, before overlay visibility/culling.
            runCatching {
                val method = generateSequence(feed.javaClass as Class<*>?) { it.superclass }
                    .firstNotNullOfOrNull { type -> runCatching {
                        type.getDeclaredMethod("onScrollChanged", Int::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    }.getOrNull() } ?: error("Native scroll callback unavailable")
                scrollHooks = XposedBridge.hookAllMethods(method.declaringClass, method.name, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.thisObject === feed) pinOverlay()
                    }
                })
            }.onFailure { XposedBridge.log("[LiquidTab][PageTop] scroll pin unavailable: $it") }
            if (bodyTop > 0) {
                body?.setPadding(body.paddingLeft, 0, body.paddingRight, body.paddingBottom)
                feed.setPadding(feed.paddingLeft, feedTop + bodyTop, feed.paddingRight, feed.paddingBottom)
                feed.clipToPadding = false
            }
        }

        fun update(config: GlassConfig, visible: Boolean) {
            blurOverlay.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            if (!visible) return
            controls.alignMenuIcon()
            if (bodyTop > 0) {
                body?.let { if (it.paddingTop != 0) it.setPadding(it.paddingLeft, 0, it.paddingRight, it.paddingBottom) }
                if (feed.paddingTop != feedTop + bodyTop) feed.setPadding(feed.paddingLeft, feedTop + bodyTop, feed.paddingRight, feed.paddingBottom)
                child?.let { it.translationY = childTranslation + bodyTop - (it.top - childTop) }
            }
            header.getLocationInWindow(headerPosition)
            val height = headerPosition[1] + header.height + (24f * density(header)).toInt()
            if (blurOverlay.width != feed.width || blurOverlay.height != feed.height || blur.height != height) {
                blur.layoutParams = (blur.layoutParams as FrameLayout.LayoutParams).apply { this.height = height }
                blurOverlay.measure(View.MeasureSpec.makeMeasureSpec(feed.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(feed.height, View.MeasureSpec.EXACTLY))
                blurOverlay.layout(0, 0, feed.width, feed.height)
            }
            pinOverlay()
            val base = generateSequence(feed as View?) { it.parent as? View }
                .mapNotNull { (it.background as? ColorDrawable)?.color }.firstOrNull()
            val dark = base?.let { ColorUtils.calculateLuminance(it) < .5 }
                ?: text(header)?.let { ColorUtils.calculateLuminance(it.currentTextColor) > .5 } ?: false
            blur.update(dark, child)
            blur.invalidate()
            // Re-record dispatchDraw even when only the native scroller moved.
            blurOverlay.invalidate()
            glass.update(config, dark, feed, base)
        }

        fun release() {
            scrollHooks.forEach { it.unhook() }; scrollHooks = emptySet()
            feed.overlay.remove(blurOverlay); blur.release()
            background(header, originals[header])
            originals.filterKeys { it !== header }.forEach { (view, old) -> if (view.background == null) background(view, old) }
            alphas.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
            glass.release()
            controls.restore()
            if (bodyTop > 0) {
                body?.setPadding(body.paddingLeft, bodyTop, body.paddingRight, body.paddingBottom)
                feed.setPadding(feed.paddingLeft, feedTop, feed.paddingRight, feed.paddingBottom)
                feed.clipToPadding = clip
                child?.translationY = childTranslation
            }
        }
    }

    private class ActionGlass(val target: View, val buttons: List<View>) : Drawable(), Drawable.Callback {
        private val origin = IntArray(2)
        private val location = IntArray(2)
        private val fusion: NativeGlassFusion = NativeGlassFusion(target) { surfaces.mapNotNull { it.fusionBody() } }
        private val surfaces: List<NativeViewportGlass> = buttons.map { NativeViewportGlass(target).apply {
            useOriginalSketchMotion = true
            setMotionContent(emptyList()); callback = this@ActionGlass
            onFusionGeometryChanged = fusion::refresh
            fusionCapsule = true
        } }
        fun update(config: GlassConfig, dark: Boolean, source: View, base: Int?) {
            surfaces.forEach { it.backdropBaseColor = base ?: if (dark) 0xFF18191B.toInt() else -1; it.update(config, dark, source); it.refreshBackdrop() }
            fusion.update(config, dark, source, base ?: if (dark) 0xFF18191B.toInt() else -1)
        }
        override fun draw(canvas: Canvas) {
            target.getLocationInWindow(origin)
            val d = density(target)
            val boxes = buttons.filter { it.isAttachedToWindow && it.isShown }.map { button ->
                button.getLocationInWindow(location)
                val height = (44f * d).roundToInt()
                val width = if (button is TextView) (button.width + 16f * d).roundToInt().coerceAtLeast(height) else height
                val x = location[0] - origin[0] + button.width / 2
                val y = location[1] - origin[1] + button.height / 2
                Rect(x - width / 2, y - height / 2, x + width / 2, y + height / 2) to mutableListOf(button)
            }.sortedBy { it.first.left }
            val groups = ArrayList<Pair<Rect, MutableList<View>>>()
            boxes.forEach { (box, members) ->
                val last = groups.lastOrNull()
                if (last != null && box.left < last.first.right + 4f * d && kotlin.math.abs(box.centerY() - last.first.centerY()) < 8f * d) {
                    last.first.union(box)
                    last.second.addAll(members)
                } else groups += box to members
            }
            surfaces.drop(groups.size).forEach { it.setMotionContent(emptyList()); it.setBounds(0, 0, 0, 0) }
            groups.forEachIndexed { index, (box, members) ->
                surfaces[index].setMotionContent(members, animateWholeView = true)
                surfaces[index].bounds = box
            }
            fusion.drawSurfaces(canvas, bounds, surfaces)
        }
        fun release() { fusion.release(); surfaces.forEach { it.release(); it.callback = null } }
        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private fun density(view: View) = view.resources.displayMetrics.density
        private fun verticalScroll(view: View) = view is ScrollView || generateSequence(view.javaClass as Class<*>?) { it.superclass }
            .any { it.name == "com.facebook.react.views.scroll.ReactScrollView" || it.name == "androidx.core.widget.NestedScrollView" || it.name == "androidx.core.widget.AbstractOverScrollView" }
        internal fun background(view: View, value: Drawable?) {
            val type = generateSequence(view.javaClass as Class<*>?) { it.superclass }
                .firstOrNull { it.name == "com.facebook.react.views.view.ReactViewGroup" }
            if (type == null) view.background = value
            else type.getDeclaredMethod("updateBackgroundDrawable", Drawable::class.java).apply { isAccessible = true }.invoke(view, value)
        }
        private fun children(view: ViewGroup) = (0 until view.childCount).map(view::getChildAt)
        private fun find(view: View, name: String): View? = view.findViewById(view.resources.getIdentifier(name, "id", view.context.packageName))
        private fun text(view: View?): TextView? = when (view) {
            is TextView -> view.takeIf { it.text.isNotEmpty() }
            is ViewGroup -> children(view).firstNotNullOfOrNull(::text)
            else -> null
        }
    }
}
