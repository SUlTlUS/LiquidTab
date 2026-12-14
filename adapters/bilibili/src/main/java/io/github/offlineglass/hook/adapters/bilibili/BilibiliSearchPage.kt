package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.PixelFormat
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
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.RelativeLayout
import android.widget.TextView
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopBarStyle
import io.github.offlineglass.config.TopGlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.rendering.NativeGlassFusion
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The native search rows own measurement, input, scrolling and their glass.
 *
 * Architecture: this is a PERSISTENT takeover, not a per-frame overlay. All
 * structural writes (background, padding, margins, blur view, ink recorder)
 * are installed once in the first pre-draw and then simply stay on the views.
 * A paused/transitioning Activity therefore still draws the modified chrome,
 * which removes the "flashes back to stock" frame on enter/exit.
 *
 * Work is event-driven: onPreDraw normally costs one O(1) guard; a full sync
 * runs only when a layout/attach/config event marks the state dirty. Scrolling
 * only invalidates the already-installed surfaces and re-checks two pinned
 * translations. No tree walk, no IPC poll and no debug trace runs while idle.
 */
internal class BilibiliSearchPage(private val activity: Activity) :
    ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnScrollChangedListener,
    ViewTreeObserver.OnGlobalLayoutListener {
    companion object {
        /** Compile-time switch: with false, R8 removes the geometry trace and
         *  its repeated findViewById / getLocationInWindow work entirely. */
        const val TRACE_GEOMETRY = false
        val searchTopGlass = TopGlassConfig(TopBarStyle.IOS27)

        /** Blur-band height from window y=0; the refresh indicator must clear it. */
        @Volatile
        var headerInsetPx = 0
            private set

        fun publishHeaderInset(value: Int) {
            headerInsetPx = value.coerceAtLeast(0)
        }
    }

    private val root = activity.window.decorView as ViewGroup
    private val ids = HashMap<String, Int>()
    private val saved = LinkedHashMap<View, NativeState>()
    private var header: LinearLayout? = null
    private var controls = emptyList<View>()
    private var headerBlur: BilibiliProgressiveBlur? = null
    private var nativeOverwrites = 0
    private var lastOverwriteLog = 0L
    /** Geometry we own. The host zeroes the row's horizontal padding on IME
     *  toggle; asserting only backgrounds left one frame of edge-to-edge stock
     *  layout on screen -- the flash that looks almost, but not quite, native. */
    private val desiredPadding = LinkedHashMap<View, IntArray>()
    private val desiredMargins = LinkedHashMap<View, IntArray>()
    private val guardedViews = LinkedHashSet<View>()
    private var geometryRepairs = 0
    private var lastGeometryLog = 0L
    private var geometryDeferrals = 0
    private var backdropSource: View? = null
    private var backdropChanged = true
    private var category: ViewGroup? = null
    private var categoryCapsules: CategoryCapsules? = null
    private var hiddenCategoryDivider: View? = null
    private var filterPopup: BilibiliSearchFilterPopup? = null
    /** Row-owned glass plus the RenderNode foreground, like the home split row. */
    private var headerInk: SearchHeaderInk? = null
    private var config = HookConfigReader.read(activity, activity.packageName).copy(topGlass = searchTopGlass)
    /** Push-based config replaces the 2s polling IPC entirely. */
    private var configSubscription: AutoCloseable? = null
    /** Observers go in during onCreate, before the first traversal. Once the
     *  modified state is installed it is never torn down by pause(). */
    private var observing = false
    /** onCreate may hand out a not-yet-alive ViewTreeObserver; onPostResume
     *  retries registration instead of silently losing the whole takeover. */
    private var observersAttached = false
    private var resumed = false
    private var dirty = true
    /** Set only when the module is switched off at runtime; blocks all work. */
    private var disabled = false
    private val hostPosition = IntArray(2)
    private val categoryPosition = IntArray(2)
    private val contentPosition = IntArray(2)
    private val blurPosition = IntArray(2)
    private val listPosition = IntArray(2)
    private val filterPosition = IntArray(2)
    private val pinPosition = IntArray(2)
    private var layoutChanged = false
    private var deferredLayoutFrame = false
    private var lastImeBottom: Int? = null
    private var statusAppearance: Int? = null
    /** Latched once the window actually has its status-bar insets. On a cold
     *  open insets arrive a few frames late (0 -> 141), which used to change the
     *  whole header geometry mid-scroll. A lock/unlock rebuild has them from
     *  the first frame, which is why that path looked stable. */
    private var stableStatusBottom = 0
    private var stableRowLayoutTop: Int? = null
    /** Once a result page owns a filter-word row, keep its reserved height for
     *  this whole window: a page swipe can detach the row for a few frames and
     *  must not shrink the geometry (which would move the first result). */
    private var filterRowSeen = false
    private var scrollFlags: ScrollFlagState? = null
    /** Kept so the native AppBar behavior can be put back on release. */
    private var appBarBehavior: CoordinatorBehaviorState? = null
    private var underlapContent: View? = null
    /** Native window y of the content container, latched before any lift. */
    private var nativeContentTop = 0
    /** Layout-space distance from the container top to the opaque result plate.
     *  Latching it (instead of reading the plate's live window y) keeps the
     *  boundary pinned while the host scrolls. */
    private var plateOffset = 0
    private var lastGeometry: BilibiliSearchVisualPolicy.UnderlapGeometry? = null
    private var appliedKey: UnderlapKey? = null
    private var appliedPadding = -1
    /** O(1) guard targets: the exact values we last wrote plus their owners. */
    private var appliedTopMargin: Int? = null
    private var cachedLists = emptyList<ViewGroup>()
    /** Only a layout event may invalidate the RecyclerView cache; idle frames
     *  never walk the pager subtree. */
    private var listsStale = true
    private var nextListScan = 0L
    private var nextGeoLog = 0L
    private var lastGeoLog = ""
    /** The filter-word row belongs to a pager page, but must behave as chrome. */
    private var filterBar: View? = null
    private var filterWords: View? = null
    private var filterFlags: ScrollFlagState? = null
    private val filterDecor = LinkedHashMap<View, Float>()
    private val filterChips = LinkedHashMap<View, FilterChip>()

    private class CategoryCapsules(
        private val strip: View,
        val tabs: View,
        val tabStrip: View,
        val filter: View,
        val icon: View?,
    ) : Drawable(), Drawable.Callback {
        private val surfaces = listOf(tabs, filter).map { view ->
            view to BilibiliTopBarGlass(strip).apply {
                callback = this@CategoryCapsules
                setMotionContent(listOf(view))
                clipContentToSurface = true
                requireVisibleBoundsForTouch = true
                useOriginalSketchMotion = true
                fusionCapsule = true
                outerShadowEnabled = view !== tabs
                if (view === tabs) restingContentInsetDp = 4f
            }
        }
        private val glass = surfaces.map { it.second }
        private val fusion = NativeGlassFusion(strip) { glass.mapNotNull { it.fusionBody() } }
        private var nativeEndInset = 0

        fun needsUpdate(): Boolean =
            strip.background !== this || tabs.background != null || filter.background != null ||
                (icon?.isShown == true && icon.background != null)

        fun apply(nativeEndInset: Int) {
            this.nativeEndInset = nativeEndInset
            if (strip.background !== this) strip.background = this
            invalidateSelf()
        }

        fun update(config: GlassConfig, dark: Boolean, source: View?, base: Int, sample: RenderNode?) {
            glass.forEach { surface ->
                surface.backdropBaseColor = base
                surface.update(config, dark, source, sample)
            }
            fusion.update(config, dark, source, base, sample)
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            for ((view, surface) in surfaces) {
                if (!view.isShown || view.alpha <= 0f || view.transitionAlpha <= 0f) {
                    surface.setBounds(0, 0, 0, 0)
                    continue
                }
                val x = view.x.roundToInt()
                val y = view.y.roundToInt()
                val inset = if (view === tabs) nativeEndInset.coerceIn(0, view.width) else 0
                val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val left = x + if (rtl) inset else 0
                val right = x + view.width - if (rtl) 0 else inset
                surface.setBounds(left, y, right, y + view.height)
            }
            val visible = glass.filterNot { it.bounds.isEmpty }
            // Pixel rounding may make an 8 dp gap slightly narrower.
            // Only deformation can start a fusion on this row.
            if (visible.size == 2 && visible.any { it.motionActive }) fusion.drawSurfaces(canvas, bounds, visible)
            else visible.forEach { it.draw(canvas) }
        }

        fun release() {
            if (strip.background === this) strip.background = null
            glass.forEach { surface ->
                surface.release()
                surface.callback = null
            }
            strip.removeOnAttachStateChangeListener(fusion)
            fusion.release()
        }

        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class FilterChip(val view: View, label: View) {
        private var nativeBackground = view.background
        val glass = BilibiliTopBarGlass(view).apply {
            requireVisibleBoundsForTouch = true
            outerShadowEnabled = false
            // Match the category capsules: the sketch motion drives the glass,
            // and the label is bound as motion content so its text transforms
            // and clips with the capsule. Without the binding the glass
            // followed the finger while the text stayed behind, which read as
            // the label vanishing from the chip during a press-drag.
            useOriginalSketchMotion = true
            clipContentToSurface = true
            setMotionContent(listOf(label))
        }

        fun apply() {
            if (view.background === glass) return
            nativeBackground = view.background
            view.background = glass
        }

        fun release() {
            if (view.background === glass) view.background = nativeBackground
            glass.release()
        }
    }

    /** Structural writes happen once per stable geometry, never once per frame. */
    private data class UnderlapKey(
        val content: View, val rowBottom: Int, val shift: Int, val plateOffset: Int,
        val stripHeight: Int, val filterHeight: Int, val density: Float,
    )

    private class NativeState(val view: View) {
        val params = view.layoutParams
        val width = params.width
        val height = params.height
        val margins = (params as? ViewGroup.MarginLayoutParams)?.let {
            intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin,
                it.marginStart, it.marginEnd)
        }
        val weight = (params as? LinearLayout.LayoutParams)?.weight
        val gravity = (params as? LinearLayout.LayoutParams)?.gravity
        val padding = intArrayOf(view.paddingStart, view.paddingTop, view.paddingEnd, view.paddingBottom)
        val background = view.background
        val foreground = view.foreground
        val elevation = view.elevation
        val ambientShadowColor = view.outlineAmbientShadowColor
        val spotShadowColor = view.outlineSpotShadowColor
        val animator = view.stateListAnimator
        val clipChildren = (view as? ViewGroup)?.clipChildren
        val clipPadding = (view as? ViewGroup)?.clipToPadding
        val translationY = view.translationY
        val translationZ = view.translationZ
        val visibility = view.visibility

        fun restore() {
            view.background = background
            view.foreground = foreground
            view.elevation = elevation
            view.outlineAmbientShadowColor = ambientShadowColor
            view.outlineSpotShadowColor = spotShadowColor
            view.stateListAnimator = animator
            view.translationY = translationY
            view.translationZ = translationZ
            if (view.visibility != visibility) view.visibility = visibility
            view.setPaddingRelative(padding[0], padding[1], padding[2], padding[3])
            params.width = width
            params.height = height
            (params as? ViewGroup.MarginLayoutParams)?.let { p ->
                margins?.let {
                    p.setMargins(it[0], it[1], it[2], it[3])
                    p.marginStart = it[4]
                    p.marginEnd = it[5]
                }
            }
            (params as? LinearLayout.LayoutParams)?.let {
                weight?.let { value -> it.weight = value }
                gravity?.let { value -> it.gravity = value }
            }
            view.layoutParams = params
            (view as? ViewGroup)?.let {
                clipChildren?.let { value -> it.clipChildren = value }
                clipPadding?.let { value -> it.clipToPadding = value }
            }
        }
    }

    /**
     * Material's AppBarLayout.LayoutParams owns the scroll flags that collapse
     * the category strip out from under the floating chrome. Access them by
     * reflection: the class is host-side AndroidX, not a compile dependency.
     */
    private class ScrollFlagState(view: View) {
        private val params = view.layoutParams
        private val setter = runCatching {
            params.javaClass.getMethod("setScrollFlags", Int::class.javaPrimitiveType)
        }.getOrNull()
        private val getter = runCatching { params.javaClass.getMethod("getScrollFlags") }.getOrNull()
        val native = runCatching { getter?.invoke(params) as? Int }.getOrNull() ?: 0

        private fun write(value: Int): Boolean {
            val method = setter ?: return false
            return runCatching { method.invoke(params, value); true }.getOrDefault(false)
        }

        fun clear(): Boolean = native == 0 || write(0)
        fun restore() { if (native != 0) write(native) }
    }

    /**
     * The host's AppBarLayout.Behavior collapses the top AppBar during a
     * nested scroll and drags the pager (and its opaque SwipeRefreshLayout
     * plate) up with it. That plate's top edge is the boundary visible behind
     * the progressive band, and it is exactly what moved with the swipe.
     * Removing only the AppBar's behavior freezes that edge while leaving the
     * pager's ScrollingViewBehavior (and therefore list scrolling) intact.
     * Method names on AndroidX CoordinatorLayout.LayoutParams are not
     * obfuscated, unlike the host's own behavior subclass.
     */
    private class CoordinatorBehaviorState(private val view: View) {
        private val params = view.layoutParams
        private val setter = params.javaClass.methods.firstOrNull {
            it.name == "setBehavior" && it.parameterTypes.size == 1
        }
        private val getter = params.javaClass.methods.firstOrNull {
            it.name == "getBehavior" && it.parameterTypes.isEmpty()
        }
        val native = runCatching { getter?.invoke(params) }.getOrNull()
        val nativeName = native?.javaClass?.name ?: "none"

        fun clear(): Boolean {
            if (native == null) return true
            val method = setter ?: return false
            return runCatching {
                // A bare null would be interpreted by reflection as an empty
                // argument array; setBehavior needs exactly one null argument.
                method.invoke(params, *arrayOfNulls<Any>(1))
                view.layoutParams = params
                true
            }.getOrDefault(false)
        }

        fun restore() {
            if (native == null) return
            runCatching {
                setter?.invoke(params, *arrayOf<Any?>(native))
                view.layoutParams = params
            }
        }
    }

    /**
     * Home-equivalent header drawing.
     *
     * Both capsules are owned by the ROW's background (not by the child views),
     * so they are painted before dispatchDraw and never enter the recorded
     * display list -- otherwise the glass would be transformed twice. The row's
     * dispatchDraw is captured into a RenderNode and replayed: stationary ink
     * once, moving capsules again through surface.drawContent(). Native
     * EditText, cursor, IME, click targets and layout are untouched.
     *
     * The merged field capsule is simply a wider bounds rect in row
     * coordinates; no reparenting and no synthetic drawable bounds hacks.
     */
    private class SearchHeaderInk(val row: View) : Drawable(), Drawable.Callback, BilibiliInkRecorder {
        val backGlass = BilibiliTopBarGlass(row).apply {
            callback = this@SearchHeaderInk
            canvasContentMotion = true
            useOriginalSketchMotion = true
            fusionCapsule = true
        }
        val fieldGlass = BilibiliTopBarGlass(row).apply {
            callback = this@SearchHeaderInk
            canvasContentMotion = true
            useOriginalSketchMotion = true
            fusionCapsule = true
            inputSurface = true
        }
        private val surfaces = listOf(backGlass, fieldGlass)
        private val fusion = NativeGlassFusion(row) { surfaces.mapNotNull { it.fusionBody() } }
        private val backInk = Rect()
        private val fieldInk = Rect()
        private var foreground: RenderNode? = null
        private var recording = false

        fun setGeometry(back: Rect, field: Rect) {
            backInk.set(back)
            fieldInk.set(field)
            if (backGlass.bounds != backInk) backGlass.bounds = backInk
            if (fieldGlass.bounds != fieldInk) fieldGlass.bounds = fieldInk
        }

        fun update(config: GlassConfig, dark: Boolean, source: View?, base: Int, recording: RenderNode?) {
            surfaces.forEach { glass ->
                glass.backdropBaseColor = base
                glass.update(config, dark, source, recording)
                glass.refreshBackdrop()
            }
            fusion.update(config, dark, source, base, recording)
        }

        override fun refreshBackdrop() = surfaces.forEach { it.refreshBackdrop() }

        fun release() {
            surfaces.forEach { it.release() }
            row.removeOnAttachStateChangeListener(fusion)
            fusion.release()
            foreground?.discardDisplayList()
            foreground = null
        }

        override fun draw(canvas: Canvas) {
            if (surfaces.any { it.motionActive }) fusion.drawSurfaces(canvas, bounds, surfaces)
            else surfaces.forEach { it.draw(canvas) }
        }

        override fun beginForeground(canvas: Canvas): Canvas? {
            if (recording || !canvas.isHardwareAccelerated ||
                surfaces.none { it.motionActive } || row.width <= 0 || row.height <= 0) return null
            val node = foreground ?: RenderNode("LiquidTabBilibiliSearchInk").also { foreground = it }
            node.setPosition(0, 0, row.width, row.height)
            return node.beginRecording(row.width, row.height).also {
                recording = true
                it.translate(-row.scrollX.toFloat(), -row.scrollY.toFloat())
            }
        }

        override fun finishForeground(canvas: Canvas, draw: Boolean) {
            val node = foreground ?: return
            recording = false
            node.endRecording()
            if (!draw) return
            val save = canvas.save()
            try {
                canvas.translate(row.scrollX.toFloat(), row.scrollY.toFloat())
                val stationary = canvas.save()
                val moving = surfaces.filter { it.motionActive }
                moving.forEach { canvas.clipOutRect(Rect(it.bounds)) }
                canvas.drawRenderNode(node)
                canvas.restoreToCount(stationary)
                for (surface in moving) {
                    val ink = Rect(surface.bounds)
                    surface.drawContent(canvas) {
                        canvas.clipRect(ink)
                        canvas.drawRenderNode(node)
                    }
                }
            } finally {
                canvas.restoreToCount(save)
            }
        }

        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
        override fun getOutline(outline: Outline) = outline.setRect(bounds)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun find(name: String): View? {
        val id = ids.getOrPut(name) { activity.resources.getIdentifier(name, "id", activity.packageName) }
        return if (id == 0) null else root.findViewById(id)
    }

    private fun remember(view: View) = saved.getOrPut(view) { NativeState(view) }
    private fun dp(value: Float) = (value * root.resources.displayMetrics.density).roundToInt()

    // Keep the Z order used to composite the search chrome and its blur.
    private fun View.hideOutlineShadow() {
        if (outlineAmbientShadowColor != Color.TRANSPARENT) outlineAmbientShadowColor = Color.TRANSPARENT
        if (outlineSpotShadowColor != Color.TRANSPARENT) outlineSpotShadowColor = Color.TRANSPARENT
    }

    private fun size(view: View, width: Int, height: Int) {
        remember(view)
        guardedViews.add(view)
        BilibiliSearchGeometryGuard.lockSize(view, width, height)
        val p = view.layoutParams
        if (p.width == width && p.height == height) return
        p.width = width
        p.height = height
        view.layoutParams = p
        layoutChanged = true
    }

    private fun padding(view: View, start: Int, top: Int, end: Int, bottom: Int) {
        remember(view)
        guardedViews.add(view)
        BilibiliSearchGeometryGuard.lockPadding(view, start, top, end, bottom)
        val target = desiredPadding[view] ?: IntArray(4).also { desiredPadding[view] = it }
        target[0] = start; target[1] = top; target[2] = end; target[3] = bottom
        if (view.paddingStart != start || view.paddingTop != top ||
            view.paddingEnd != end || view.paddingBottom != bottom) {
            view.setPaddingRelative(start, top, end, bottom)
            layoutChanged = true
        }
    }

    private fun margins(view: View, start: Int, top: Int, end: Int, bottom: Int) {
        val p = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        remember(view)
        guardedViews.add(view)
        BilibiliSearchGeometryGuard.lockMargins(view, start, top, end, bottom)
        val target = desiredMargins[view] ?: IntArray(4).also { desiredMargins[view] = it }
        target[0] = start; target[1] = top; target[2] = end; target[3] = bottom
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = if (rtl) end else start
        val right = if (rtl) start else end
        if (p.marginStart == start && p.topMargin == top &&
            p.marginEnd == end && p.bottomMargin == bottom &&
            p.leftMargin == left && p.rightMargin == right) return
        p.setMargins(left, top, right, bottom)
        p.marginStart = start
        p.marginEnd = end
        p.resolveLayoutDirection(view.layoutDirection)
        view.layoutParams = p
        layoutChanged = true
    }

    private fun clearBackground(view: View) {
        if (view.background == null) return
        remember(view)
        view.background = null
    }

    /**
     * Cheap per-frame guard: the host clears the row's horizontal padding on
     * every IME toggle and may reset its ink while re-laying out the header.
     * Geometry is asserted here, never by clearing backgrounds -- the
     * category strip owns a CategoryCapsules drawable that must survive.
     */
    private fun assertHeaderGlass(phase: String = "pre"): Boolean {
        val ink = headerInk ?: return false
        val row = ink.row
        if (!row.isAttachedToWindow) return false
        var repaired = false
        if (row.background !== ink) {
            logNativeOverwrite(row, row.background, phase)
            row.background = ink
            // The host usually resets LayoutParams/padding in the same pass;
            // let sync() repair those in this very frame too.
            dirty = true
            repaired = true
        }
        if (row.clipToOutline) {
            row.clipToOutline = false
            repaired = true
        }
        if (assertGeometry(phase)) repaired = true
        return repaired
    }

    /**
     * Put our horizontal padding/margins back on EVERY frame. The host clears
     * the row's start/end padding while the IME resizes, so a frame painted
     * before sync() runs shows the edge-to-edge native layout. A padding write
     * only moves children on the next layout pass, so the caller defers that
     * frame rather than letting it reach the pixels.
     */
    private fun assertGeometry(phase: String): Boolean {
        var repaired = false
        for ((view, target) in desiredPadding) {
            if (!view.isAttachedToWindow) continue
            if (view.paddingStart == target[0] && view.paddingTop == target[1] &&
                view.paddingEnd == target[2] && view.paddingBottom == target[3]) continue
            logGeometryRepair(
                view, "padding", phase,
                "${view.paddingStart}/${view.paddingTop}/${view.paddingEnd}/${view.paddingBottom}",
                "${target[0]}/${target[1]}/${target[2]}/${target[3]}",
            )
            view.setPaddingRelative(target[0], target[1], target[2], target[3])
            dirty = true
            repaired = true
        }
        for ((view, target) in desiredMargins) {
            if (!view.isAttachedToWindow) continue
            val p = view.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val left = if (rtl) target[2] else target[0]
            val right = if (rtl) target[0] else target[2]
            if (p.marginStart == target[0] && p.topMargin == target[1] &&
                p.marginEnd == target[2] && p.bottomMargin == target[3] &&
                p.leftMargin == left && p.rightMargin == right) continue
            logGeometryRepair(
                view, "margins", phase,
                "${p.marginStart}/${p.topMargin}/${p.marginEnd}/${p.bottomMargin}",
                "${target[0]}/${target[1]}/${target[2]}/${target[3]}",
            )
            p.setMargins(left, target[1], right, target[3])
            p.marginStart = target[0]
            p.marginEnd = target[2]
            p.resolveLayoutDirection(view.layoutDirection)
            view.layoutParams = p
            dirty = true
            repaired = true
        }
        return repaired
    }

    /** Throttled text-only trace of geometry writes the host tried to undo. */
    private fun logGeometryRepair(
        view: View, kind: String, phase: String, from: String, to: String,
    ) {
        geometryRepairs++
        val now = SystemClock.uptimeMillis()
        if (now - lastGeometryLog < 120L) return
        lastGeometryLog = now
        XposedBridge.log(
            "[LiquidTab][SearchGlass] geometry repaired #$geometryRepairs" +
                " $kind on ${view.javaClass.simpleName} from=$from to=$to" +
                " phase=$phase ime=$lastImeBottom"
        )
    }

    /** Throttled text-only trace: proves whether/where the host writes back. */
    private fun logNativeOverwrite(view: View, bg: android.graphics.drawable.Drawable?, phase: String) {
        nativeOverwrites++
        val now = SystemClock.uptimeMillis()
        if (now - lastOverwriteLog < 180L) return
        lastOverwriteLog = now
        XposedBridge.log(
            "[LiquidTab][SearchGlass] host native chrome on ${view.javaClass.simpleName}" +
                " bg=${bg?.javaClass?.simpleName} total=$nativeOverwrites ime=$lastImeBottom" +
                " phase=$phase isRow=${view === header}"
        )
    }

    /** Strip the host's nested plates but leave the root: our glass owns its background. */
    private fun clearFieldContainers(view: View, lock: Boolean = false) {
        if (view !is ViewGroup) return
        for (index in 0 until view.childCount) {
            val child = view.getChildAt(index)
            if (lock) {
                remember(child)
                guardedViews.add(child)
                BilibiliSearchGeometryGuard.lockBackground(child, null)
            }
            clearBackground(child)
            clearFieldContainers(child, lock)
        }
    }

    /**
     * Called from Activity.onCreate (after setContentView). Installing the
     * observers here means the FIRST pre-draw already has measured views, so
     * the very first frame of the enter animation shows the modified chrome.
     * Nothing is written yet: sync() runs in that first pre-draw.
     */
    fun prepare() {
        if (observing) {
            attachObservers()
            return
        }
        observing = true
        dirty = true
        attachObservers()
        // Push instead of a 2s polling IPC: zero work while the config is idle.
        if (configSubscription == null) {
            configSubscription = HookConfigReader.observe(activity, activity.packageName) { value ->
                val searchConfig = value.copy(topGlass = searchTopGlass)
                if (searchConfig == config) return@observe
                config = searchConfig
                disabled = false
                dirty = true
                root.invalidate()
            }
        }
    }

    private fun attachObservers() {
        if (observersAttached) return
        val observer = root.viewTreeObserver
        if (!observer.isAlive) return
        observer.addOnPreDrawListener(this)
        observer.addOnGlobalLayoutListener(this)
        observer.addOnScrollChangedListener(this)
        observersAttached = true
    }

    fun start() {
        resumed = true
        if (!observing) prepare() else attachObservers()
        // Re-entering reuses the latched geometry and the already-installed
        // view state, so there is no "rebuild from zero" gap.
        dirty = true
        root.invalidate()
    }

    /** Pause must be a no-op for appearance. The exit/return animation keeps
     *  drawing the installed glass; a hidden window produces no traversals, so
     *  leaving the observers attached costs nothing and avoids a re-register
     *  race on the next resume. */
    fun pause() {
        resumed = false
        closeFilterPopup()
    }

    val acceptsFilterPopup: Boolean get() = resumed && root.isAttachedToWindow &&
        !disabled && config.enabled && config.pageHooks.search

    fun ownsFilterPanel(panel: View): Boolean =
        panel.applicationWindowToken?.let { it == root.applicationWindowToken } == true

    fun openFilterPopup(panel: ViewGroup) {
        if (!acceptsFilterPopup || filterPopup?.isOpen == true) return
        val anchor = find("filter_icon_container") ?: return
        filterPopup = BilibiliSearchFilterPopup.open(activity, panel, anchor, BilibiliTopBarHooks.topBarDark(config, root))
    }

    private fun closeFilterPopup() {
        filterPopup?.close()
        filterPopup = null
    }

    fun onTransitionComplete() {
        if (!observing || disabled) return
        dirty = true
        root.invalidate()
    }

    /** Activity teardown: stop observing, but deliberately leave every
     *  installed drawable, margin and blur view in place. Touching them here
     *  blinks the stock header during the final frame of the exit animation;
     *  the whole view tree is reclaimed with the Activity anyway, and the
     *  inkRows registry is a WeakHashMap. */
    fun dispose() {
        closeFilterPopup()
        observing = false
        resumed = false
        if (observersAttached && root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.removeOnPreDrawListener(this)
            root.viewTreeObserver.removeOnGlobalLayoutListener(this)
            root.viewTreeObserver.removeOnScrollChangedListener(this)
        }
        observersAttached = false
        configSubscription?.close()
        configSubscription = null
        filterChips.clear()
        BilibiliSearchGeometryGuard.unlockAll(guardedViews)
        guardedViews.clear()
        desiredPadding.clear()
        desiredMargins.clear()
        geometryDeferrals = 0
        headerBlur = null
        header = null
        controls = emptyList()
        saved.clear()
    }

    override fun onGlobalLayout() {
        if (!observing || disabled) return
        // The host adds its own pre-draw hooks when the IME / suggest state
        // flips. Keep ours last in the list so assertHeaderGlass() also runs
        // AFTER anything those hooks write, never before.
        if (observersAttached && root.viewTreeObserver.isAlive) {
            val observer = root.viewTreeObserver
            observer.removeOnPreDrawListener(this)
            observer.addOnPreDrawListener(this)
        }
        dirty = true
        listsStale = true
    }

    /** Coalesce scroll callbacks into one backdrop update before drawing. */
    override fun onScrollChanged() {
        if (!observing || !resumed || disabled) return
        backdropChanged = true
        headerBlur?.invalidate()
        val geometry = lastGeometry ?: return
        find("top_appbar")?.let { pinAtWindowY(it, geometry.stripTop) }
        filterBar?.let { pinAtWindowY(it, geometry.filterTop) }
    }

    override fun onPreDraw(): Boolean {
        if (!observing || disabled) return true
        // Unconditional: sync() is gated and has early returns, any of which
        // used to leave one frame of the stock search bar on IME toggle.
        val geometryRepaired = assertHeaderGlass()
        val imeBottom = root.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom
        val imeResizing = lastImeBottom != null && imeBottom != lastImeBottom
        lastImeBottom = imeBottom
        layoutChanged = false
        // Normal frame: one O(1) consistency guard. A full sync happens only
        // when an event marked us dirty or the host overwrote our state.
        if (dirty || hostOverwrote()) {
            dirty = false
            runCatching { sync() }.onFailure {
                XposedBridge.log("[LiquidTab][SearchLayout] $it")
                // Never tear the chrome down on a transient failure: that would
                // reintroduce a stock-header frame. Retry on the next frame.
                dirty = true
            }
        }
        // Only hook-owned layout changes can defer drawing. An IME resize by
        // itself can draw normally. Limit deferral to one consecutive frame
        // even if the host and hook keep writing competing layout params.
        if (layoutChanged && !deferredLayoutFrame && !imeResizing) {
            deferredLayoutFrame = true
            dirty = true
            return false
        }
        deferredLayoutFrame = false
        // A padding/margin repair only moves children on the NEXT layout pass.
        // Painting this frame would show the host's edge-to-edge geometry, so
        // take one fresh traversal. Cap consecutive deferrals so a host that
        // rewrites every frame cannot freeze the UI.
        if (geometryRepaired && geometryDeferrals < 2) {
            geometryDeferrals++
            dirty = true
            return false
        }
        geometryDeferrals = 0
        if (!disabled && (backdropChanged || backdropSource?.isDirty == true)) updateGlassBackdrop()
        return true
    }

    /** Text-only diagnostic: which view the glass is currently sampling. */
    private fun glassSceneName(): String = when (val scene = backdropSource) {
        null -> "none"
        else -> "${scene.javaClass.simpleName}@${scene.id.toString(16)} shown=${scene.isShown}"
    }

    /** Cheap invariant check: did the host reset anything we installed? */
    private fun hostOverwrote(): Boolean {
        val row = header ?: return true
        val ink = headerInk ?: return true
        if (!row.isAttachedToWindow || row.background !== ink) return true
        if (controls.size < 3 || controls.any { it.parent !== row || it.background != null }) return true
        category?.let { strip ->
            if (strip.isShown && categoryCapsules?.needsUpdate() == true) return true
        }
        if (hiddenCategoryDivider?.background != null || filterBar?.background != null ||
            filterDecor.keys.any { it.transitionAlpha != 0f }) return true
        val content = underlapContent
        val margin = appliedTopMargin
        if (content != null && margin != null) {
            val params = content.layoutParams as? ViewGroup.MarginLayoutParams
            if (params == null || params.topMargin != margin) return true
        }
        if (appliedPadding >= 0 && cachedLists.any { it.paddingTop != appliedPadding }) return true
        return false
    }

    /** The only path that returns every native value: the user switched the
     *  module off at runtime, while this window is still alive and visible. */
    private fun disable() {
        if (disabled) return
        disabled = true
        closeFilterPopup()
        restore()
    }

    private fun sync() {
        if (!config.enabled || !config.pageHooks.search) {
            disable()
            return
        }
        val row = find("search_input_layout") as? LinearLayout ?: return
        val parent = row.parent as? RelativeLayout ?: return
        val back = find("iv_back_arrow") ?: return
        val field = (find("search_bar_input") ?: find("search_bar")?.parent) as? ViewGroup ?: return
        val action = find("action_search") as? TextView ?: return
        if (listOf(back, field, action).any { it.parent !== row } || row.width <= 0) return
        if (header !== row) {
            // A rebuilt view tree (entry -> results) detached the old views.
            // Restoring them was both pointless and the reason the stock header
            // flashed mid-transition. Detach our resources only, keep the
            // latched geometry, and install on the new tree in this same frame.
            suspendUnderlap()
            detachViews()
            header = row
            XposedBridge.log("[LiquidTab][SearchLayout] native LinearLayout header attached")
        }
        if (controls.getOrNull(0) !== back || controls.getOrNull(1) !== field ||
            controls.getOrNull(2) !== action) {
            controls = listOf(back, field, action)
        }
        val actionWidth = ceil(android.text.Layout.getDesiredWidth(action.text, action.paint) + dp(16f)).toInt()
        val geometry = BilibiliSearchVisualPolicy.capsuleGeometry(
            row.width, row.resources.displayMetrics.density, 0, actionWidth,
        ) ?: return
        val height = geometry.height
        val edge = geometry.spans.first().left
        val gap = geometry.spans[1].left - geometry.spans[0].right
        // A cold open publishes status-bar insets a few frames late (0 -> 141),
        // while a lock/unlock rebuild has them from frame one. Waiting for them
        // left a ~1.5s gap in which the host could scroll before our geometry
        // existed -- exactly the "top edge moves until I lock the screen" case.
        // The platform status_bar_height dimen is available on frame one, so
        // latch the geometry immediately and never chase a later inset change.
        if (stableStatusBottom == 0) {
            val live = root.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
            val platform = runCatching {
                val id = root.resources.getIdentifier("status_bar_height", "dimen", "android")
                if (id > 0) root.resources.getDimensionPixelSize(id) else 0
            }.getOrDefault(0)
            maxOf(live, platform).takeIf { it > 0 }?.let { stableStatusBottom = it }
        }
        // Layout coordinates instead of getLocationInWindow(): the latter
        // includes the host's scroll translation and made the header geometry
        // (and with it the content's top edge) follow the swipe.
        parent.getLocationInWindow(hostPosition)
        val rowLayoutTop = stableRowLayoutTop
            ?: (hostPosition[1] + row.top).also { stableRowLayoutTop = it }
        val statusPadding = (stableStatusBottom.coerceAtLeast(0) - rowLayoutTop).coerceAtLeast(0)
        val rowHeight = statusPadding + height + dp(8f)
        size(row, row.layoutParams.width, rowHeight)
        padding(row, edge, statusPadding + dp(4f), edge, dp(4f))
        val rowBottom = rowLayoutTop + rowHeight
        // The blur composites over the scrolling content, below the native input controls.
        row.elevation = dp(2f).toFloat()
        row.hideOutlineShadow()
        row.stateListAnimator = null
        row.clipChildren = false
        row.clipToPadding = false
        controls.forEachIndexed { index, view ->
            remember(view)
            val p = view.layoutParams as LinearLayout.LayoutParams
            val weight = if (index == 1) 1f else 0f
            if (p.weight != weight || p.gravity != Gravity.CENTER_VERTICAL) {
                p.weight = weight
                p.gravity = Gravity.CENTER_VERTICAL
                view.layoutParams = p
                layoutChanged = true
            }
            size(view, if (index == 1) 0 else geometry.spans[index].width, height)
            margins(view, if (index == 1) gap else 0, 0, if (index == 1) gap else 0, 0)
        }
        padding(back, dp(12f), dp(12f), dp(12f), dp(12f))
        padding(action, dp(8f), 0, dp(8f), 0)
        // Child backgrounds are cleared once, inside updateHeaderGlass(), so
        // the row-owned ink drawable is never mistaken for a host plate.
        val resultsHost = (find("pager_layout") as? ViewGroup)?.takeIf { it.isShown }
        val resultsPager = resultsHost?.let { host ->
            find("pager")?.takeIf { pager ->
                pager.isShown && generateSequence(pager.parent as? View) { it.parent as? View }.any { it === host }
            }
        }
        val source = find("suggest_list")?.takeIf { it.isShown }
            ?: resultsPager
            ?: find("search_discover_list")?.takeIf { it.isShown }
        val dark = BilibiliTopBarHooks.topBarDark(config, root)
        activity.window.insetsController?.let { controller ->
            if (statusAppearance == null) statusAppearance = controller.systemBarsAppearance
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val desired = if (dark) 0 else mask
            if (controller.systemBarsAppearance and mask != desired) {
                controller.setSystemBarsAppearance(desired, mask)
            }
        }
        BilibiliTopBarContrast.register(row, dark)
        updateHeaderGlass(geometry)
        // Detach the native AppBar container from layout, then put the blur
        // between the underlapped content and the floating chrome.
        val underlap = if (BilibiliSearchVisualPolicy.UNDERLAP_ENABLED && resultsPager != null && source === resultsPager) {
            applyUnderlap(parent, rowBottom, resultsPager)
        } else {
            suspendUnderlap()
            null
        }
        val blurHost = if (underlap != null) resultsHost else parent
        ensureBlur(blurHost ?: parent, row)
        updateCategories(dark, if (underlap != null) 0 else dp(4f))
        if (underlap != null) {
            maintainChrome(underlap)
            maintainFilterBar(underlap, dark)
        }
        updateCategoryDivider(resultsHost)
        updateHeaderBlur(row, source, dark, underlap, rowBottom)
        if (TRACE_GEOMETRY && underlap != null) logGeometry()
    }

    /** Throttled, change-only trace: appbarTop,appbarY,pagerTop,pagerY,
     *  layoutH,plateTop,plateWindowY,listPadding,sampleOffset.
     *  plateWindowY is the boundary behind the band; it must stay 0. */
    private fun logGeometry() {
        val now = SystemClock.uptimeMillis()
        if (now < nextGeoLog) return
        nextGeoLog = now + 200L
        val plateY = find("refresh_layout")?.let { view ->
            view.getLocationInWindow(listPosition)
            listPosition[1]
        }
        val key = listOf(
            find("top_appbar")?.top,
            find("top_appbar")?.translationY?.roundToInt(),
            find("pager")?.top,
            find("pager")?.translationY?.roundToInt(),
            find("pager_layout")?.height,
            find("refresh_layout")?.top,
            plateY,
            find("recycler_view")?.paddingTop,
            headerBlur?.sampleContentOffsetY,
        ).joinToString(",")
        if (key == lastGeoLog) return
        lastGeoLog = key
        XposedBridge.log("[LiquidTab][Geo] $key")
    }

    /** Keep the band as a sibling of the pager, not of the search row, so the
     *  category strip can stay above it without reparenting native views.
     *  A mode switch destroys and recreates it; addView converts the plain
     *  LayoutParams to the host's own type, so re-parenting is never needed. */
    private fun ensureBlur(host: ViewGroup, row: LinearLayout) {
        val current = headerBlur
        if (current != null && current.parent === host) return
        current?.let(::removeBlur)
        val blur = BilibiliProgressiveBlur(row.context, "search").apply {
            sampleVisibleContentOnly = true
            clipSkinToViewport = true
            elevation = dp(1f).toFloat()
            hideOutlineShadow()
        }
        val params = if (host is RelativeLayout) RelativeLayout.LayoutParams(row.width, 1).apply {
            addRule(RelativeLayout.ALIGN_LEFT, row.id)
            addRule(RelativeLayout.ALIGN_TOP, row.id)
        } else ViewGroup.LayoutParams(row.width, 1)
        host.addView(blur, params)
        headerBlur = blur
        layoutChanged = true
        XposedBridge.log("[LiquidTab][SearchLayout] blur host=${host.javaClass.simpleName}")
    }

    private fun removeBlur(blur: BilibiliProgressiveBlur) {
        blur.release()
        (blur.parent as? ViewGroup)?.removeView(blur)
    }

    /**
     * Lift the native content to window y=0 without touching the pager's layout
     * or the host's ScrollingViewBehavior. Every structural write is gated by a
     * stable geometry key: the host can scroll, page and collapse freely while
     * OnPreDraw only performs idempotent checks.
     */
    private fun applyUnderlap(
        root: RelativeLayout, rowBottom: Int, pager: View,
    ): BilibiliSearchVisualPolicy.UnderlapGeometry? {
        val content = find("content_container") as? ViewGroup ?: return lastGeometry
        val layout = find("pager_layout") as? ViewGroup ?: return lastGeometry
        val appBar = find("top_appbar") as? ViewGroup ?: return lastGeometry
        val strip = find("container_strip") as? ViewGroup ?: return lastGeometry
        val plate = find("refresh_layout") ?: return lastGeometry
        if (content.parent !== root || appBar.parent !== layout || strip.parent !== appBar) return lastGeometry

        val marginParams = content.layoutParams as? ViewGroup.MarginLayoutParams
        // Latch the native geometry ONCE. Re-deriving the lift from the current
        // negative top margin fed our own write back into the next traversal,
        // growing the lift by plateOffset every frame.
        if (nativeContentTop == 0) {
            content.getLocationInWindow(contentPosition)
            (contentPosition[1] - content.translationY.roundToInt())
                .takeIf { it > 0 }?.let { nativeContentTop = it }
        }
        if (nativeContentTop == 0) return lastGeometry
        val shift = nativeContentTop
        // Layout coordinates only: pager's top (AppBar reservation) plus the
        // plate's top (filter AppBar reservation) is the constant that keeps the
        // opaque plate 294px below the container top. Reading the plate's live
        // window y is what used to make this boundary follow the scroll.
        if (plateOffset == 0 && pager.top > 0) {
            plateOffset = pager.top + plate.top.coerceAtLeast(0)
        }
        // A negative top margin lifts ONLY the top edge; translating the whole
        // container also lifted its bottom edge and left a black strip at the
        // foot of the screen. MATCH_PARENT keeps the bottom edge pinned.
        val lift = BilibiliSearchVisualPolicy.underlapLift(shift, plateOffset)
        val density = root.resources.displayMetrics.density
        // A fixed target height keeps our own writes out of the geometry key.
        // Feeding strip.height back in made the key change every single frame.
        // Home's second row is 36dp; the 44dp capsule constant belongs to the
        // first row and would make this strip taller than home, not equal.
        val stripHeight = BilibiliSearchVisualPolicy.categoryStripHeight(density)
        // Keep the reserved space stable during a page swipe: an off-screen
        // page still owns its filter row, so resolve() may briefly return null.
        if (filterBar != null || resolveFilterBar() != null) filterRowSeen = true
        val filterHeight = if (filterRowSeen) dp(40f) else 0
        val geometry = BilibiliSearchVisualPolicy.underlapGeometry(
            rowBottom, lift, stripHeight, density, filterHeight,
        ) ?: return lastGeometry
        val key = UnderlapKey(content, rowBottom, shift, plateOffset, stripHeight, filterHeight, density)
        if (appliedKey == key && underlapContent === content) {
            // Stable geometry: no structural writes. Still repair a value the
            // host may have reset, so the O(1) guard converges in one frame.
            val params = content.layoutParams as? ViewGroup.MarginLayoutParams
            if (params != null) {
                if (params.topMargin != -lift) {
                    margins(content, params.leftMargin, -lift,
                        params.rightMargin, params.bottomMargin)
                }
            } else if (content.translationY != -lift.toFloat()) {
                content.translationY = -lift.toFloat()
            }
            appliedTopMargin = if (params != null) -lift else null
            applyListPadding(pager, geometry.listPaddingTop)
            return geometry
        }
        appliedKey = key
        // Geometry changed: rescan the lists immediately so the new padding
        // target lands on the next frame instead of after the throttle.
        appliedPadding = -1

        if (underlapContent !== content) {
            releaseUnderlap()
            appliedKey = key
            underlapContent = content
            val flags = ScrollFlagState(strip)
            if (flags.clear()) {
                scrollFlags = flags
                if (flags.native != 0) {
                    appBar.requestLayout()
                    layoutChanged = true
                }
            }
            val behavior = CoordinatorBehaviorState(appBar)
            if (behavior.clear()) {
                appBarBehavior = behavior
                if (behavior.native != null) layoutChanged = true
            }
            XposedBridge.log(
                "[LiquidTab][SearchLayout] underlap once shift=$shift plateOffset=$plateOffset" +
                    " lift=$lift stripTop=${geometry.stripTop}" +
                    " flags=${flags.native} behavior=${behavior.nativeName}" +
                    " frozen=${appBarBehavior != null}",
            )
        }
        lastGeometry = geometry
        filterRowSeen = filterHeight > 0
        remember(content); remember(appBar); remember(strip); remember(pager)

        // Lift only the top edge. MATCH_PARENT keeps the bottom edge pinned to
        // the root's bottom, so the list still fills the whole window. No
        // translation, no fixed height for the host to measure away.
        appliedTopMargin = if (marginParams == null) null else -lift
        if (marginParams == null) {
            if (content.translationY != -lift.toFloat()) content.translationY = -lift.toFloat()
        } else {
            if (content.translationY != 0f) content.translationY = 0f
            margins(content, marginParams.leftMargin, -lift,
                marginParams.rightMargin, marginParams.bottomMargin)
        }

        // Transparent, non-collapsing chrome above the blur. The AppBar keeps
        // its native height so the strip stays a real, clickable child of it.
        appBar.translationZ = dp(2f).toFloat()
        appBar.elevation = 0f
        appBar.hideOutlineShadow()
        appBar.stateListAnimator = null
        clearBackground(appBar)

        applyListPadding(pager, geometry.listPaddingTop)
        return geometry
    }

    /**
     * Pin a chrome view at a fixed window y using layout-space anchors.
     *
     * The content container's negative top margin lands one traversal later
     * than this write. A window position latched on that first frame is ~316px
     * stale, which put the whole category strip behind the search row on a cold
     * open (the black gap in the screenshot). Reading the parent's CURRENT
     * position plus view.top every frame is idempotent, compensates the host's
     * offsetTopAndBottom collapse and never chases the list's scroll offset.
     * translationY writes invalidate only, so no layout loop is possible.
     */
    private fun pinAtWindowY(view: View, windowY: Int) {
        val parent = view.parent as? View ?: return
        parent.getLocationInWindow(pinPosition)
        val target = (windowY - pinPosition[1] - view.top).toFloat()
        if (kotlin.math.abs(view.translationY - target) > 1f) {
            remember(view)
            view.translationY = target
        }
    }

    private fun maintainChrome(geometry: BilibiliSearchVisualPolicy.UnderlapGeometry) {
        val appBar = find("top_appbar") as? View ?: return
        pinAtWindowY(appBar, geometry.stripTop)
    }

    /**
     * The host keeps off-screen pager pages attached. Only the row that is
     * actually on screen (window x near 0) may be promoted to chrome.
     */
    private fun resolveFilterBar(): View? {
        val words = find("search_extra_list") ?: return null
        if (!words.isShown || words.width <= 0 || words.height <= 0) return null
        if (words is ViewGroup && words.childCount == 0) return null
        words.getLocationInWindow(filterPosition)
        if (kotlin.math.abs(filterPosition[0]) > words.width / 2) return null
        val parent = words.parent as? View ?: return words
        return if (parent.javaClass.name.contains("AppBarLayout")) parent else words
    }

    /**
     * Lift the filter-word row out of the content layer visually. One
     * translation pins it directly under the category strip, and a higher Z
     * keeps it above the opaque SwipeRefreshLayout plate that starts at the
     * pager's native top. No reparenting: host lookups, dropdown anchors and
     * the horizontal filter tabs keep their original touch chain.
     */
    private fun maintainFilterBar(geometry: BilibiliSearchVisualPolicy.UnderlapGeometry, dark: Boolean) {
        val bar = resolveFilterBar() ?: run { releaseFilterBar(); return }
        val words = find("search_extra_list")
        if (filterBar !== bar || filterWords !== words) {
            releaseFilterBar()
            filterBar = bar
            filterRowSeen = true
            filterWords = words
            remember(bar)
            if (words != null && words.parent === bar) {
                val flags = ScrollFlagState(words)
                if (flags.clear()) filterFlags = flags
            }
            bar.elevation = 0f
            bar.stateListAnimator = null
            bar.translationZ = dp(3f).toFloat()
            XposedBridge.log("[LiquidTab][SearchLayout] filter words promoted to chrome")
        }
        clearBackground(bar)
        bar.hideOutlineShadow()
        (words as? ViewGroup)?.let { group ->
            for (index in 0 until group.childCount) {
                val child = group.getChildAt(index)
                if (child.id != View.NO_ID || child.layoutParams.width != ViewGroup.LayoutParams.MATCH_PARENT) continue
                if (child is ViewGroup) {
                    clearBackground(child)
                } else if (!child.isClickable) {
                    // SearchExtraTabView draws its color plate, gradient and
                    // bottom rule as independent siblings of the scroller.
                    filterDecor.getOrPut(child) { child.transitionAlpha }
                    child.transitionAlpha = 0f
                }
            }
        }
        BilibiliTopBarContrast.register(bar, dark)
        pinAtWindowY(bar, geometry.filterTop)
    }

    private fun releaseFilterBar() {
        filterChips.values.forEach(FilterChip::release)
        filterChips.clear()
        filterDecor.forEach { (view, alpha) -> view.transitionAlpha = alpha }
        filterDecor.clear()
        filterFlags?.restore()
        filterFlags = null
        filterBar?.let { BilibiliTopBarContrast.remove(it) }
        filterBar = null
        filterWords = null
    }

    private fun updateCategoryDivider(resultsHost: ViewGroup?) {
        val appBar = (find("top_appbar") as? ViewGroup)?.takeIf { it.parent === resultsHost }
        val id = ids.getOrPut("line") { activity.resources.getIdentifier("line", "id", activity.packageName) }
        val divider = if (id == 0) null else
            appBar?.findViewById<View>(id)?.takeIf { it.parent === appBar }
        val previous = hiddenCategoryDivider
        if (previous !== divider) {
            if (previous != null && previous.background == null) {
                previous.background = saved[previous]?.background
            }
            hiddenCategoryDivider = divider
        }
        divider?.let(::clearBackground)
    }

    /** The result plate is lifted to window y=0, so a list's own top IS its
     *  window origin and the padding target is a layout constant. A cached set
     *  of RecyclerViews means idle frames do zero tree walking; only a layout
     *  event can invalidate the cache, and even then the scan is throttled. */
    private fun applyListPadding(pager: View, paddingTop: Int) {
        val top = paddingTop.coerceAtLeast(0)
        val now = SystemClock.uptimeMillis()
        val cached = cachedLists.filter { it.isAttachedToWindow }
        val lists = if (cached.isEmpty() || listsStale) {
            if (now < nextListScan) cached else {
                nextListScan = now + 500L
                listsStale = false
                (cached + scanLists(pager)).distinct().also { cachedLists = it }
            }
        } else cached
        for (view in lists) {
            if (view.paddingTop != top || view.clipToPadding) {
                // Re-apply if the host resets it, but never change the value
                // because of a scroll offset.
                remember(view)
                view.setPaddingRelative(view.paddingStart, top, view.paddingEnd, view.paddingBottom)
                view.clipToPadding = false
                layoutChanged = true
                // RecyclerView keeps children laid out at their old offsets
                // when ONLY padding changes: item 0 stayed at y=14, behind the
                // band, until the user's first swipe re-anchored it.
                runCatching {
                    view.javaClass.getMethod("scrollToPosition", Int::class.javaPrimitiveType)
                        .invoke(view, 0)
                }
            }
        }
        appliedPadding = top
    }

    /** Find each page's outer results list, without traversing its cards. */
    private fun scanLists(pager: View): List<ViewGroup> {
        val id = ids.getOrPut("recycler_view") {
            activity.resources.getIdentifier("recycler_view", "id", activity.packageName)
        }
        if (id == 0) return emptyList()
        val found = ArrayList<ViewGroup>(4)
        val stack = ArrayDeque<View>()
        stack.addLast(pager)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 4_000) {
            val view = stack.removeLast()
            if (view.id == id && view is ViewGroup) {
                found.add(view)
                // Some result cards reuse recycler_view for their own videos.
                // The outer list alone reserves space for the floating header.
                continue
            }
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) stack.addLast(view.getChildAt(index))
            }
        }
        return found
    }

    private fun suspendUnderlap() {
        val content = underlapContent ?: return
        val state = saved[content]
        if (content.isAttachedToWindow && state != null) {
            val params = content.layoutParams as? ViewGroup.MarginLayoutParams
            val originalTop = state.margins?.get(1)
            if (params != null && originalTop != null && params.topMargin != originalTop) {
                val lifted = params.topMargin
                // The per-frame geometry assertion owns this view while the
                // result page is underlapped. Forget that -lift target BEFORE
                // restoring the native margin, otherwise assertGeometry()
                // writes it back on the next traversal -- and because
                // releaseUnderlap() clears underlapContent, nothing restores
                // the native margin again. The discover/suggest list then sits
                // at window y=0 with its first line behind the search row.
                desiredMargins.remove(content)
                desiredPadding.remove(content)
                BilibiliSearchGeometryGuard.unlockPaddingAndMargins(content)
                params.topMargin = originalTop
                content.layoutParams = params
                layoutChanged = true
                XposedBridge.log(
                    "[LiquidTab][SearchLayout] underlap suspended contentTop " +
                        "$lifted -> $originalTop, geometry guard released"
                )
            }
            val appliedTranslation = if (appliedTopMargin == null)
                -(lastGeometry?.contentShift ?: 0).toFloat() else 0f
            if (content.translationY == appliedTranslation) content.translationY = state.translationY
        }
        releaseUnderlap(restoreNative = true)
    }

    /** Restore result-only behavior when leaving results or disabling the hook. */
    private fun releaseUnderlap(restoreNative: Boolean = false) {
        if (restoreNative) {
            scrollFlags?.let { flags ->
                flags.restore()
                find("top_appbar")?.requestLayout()
            }
            appBarBehavior?.restore()
        }
        // Belt and braces: leaving the result page must never leave the -lift
        // margin in the per-frame assertion table, or the discover page's
        // first line is pulled back under the floating search bar.
        underlapContent?.let { content ->
            desiredMargins.remove(content)
            desiredPadding.remove(content)
            BilibiliSearchGeometryGuard.unlockPaddingAndMargins(content)
        }
        appBarBehavior = null
        releaseFilterBar()
        scrollFlags = null
        underlapContent = null
        lastGeometry = null
        appliedKey = null
        appliedPadding = -1
        appliedTopMargin = null
        cachedLists = emptyList()
        listsStale = true
        nextListScan = 0L
        filterRowSeen = false
    }

    private fun updateHeaderBlur(row: LinearLayout, source: View?, dark: Boolean,
                                 underlap: BilibiliSearchVisualPolicy.UnderlapGeometry?,
                                 rowBottom: Int) {
        val blur = headerBlur ?: return
        blur.applyTopBlurConfig(config.searchBlur, dark)
        var bottom = underlap?.blurHeight ?: rowBottom + dp(28f)
        if (underlap == null) category?.let { strip ->
            strip.getLocationInWindow(categoryPosition)
            val top = categoryPosition[1]
            if (top + strip.height > rowBottom) bottom = top.coerceIn(rowBottom, bottom)
        }
        val height = bottom.coerceAtLeast(1)
        publishHeaderInset(height)
        val params = blur.layoutParams
        if (params.width != row.width || params.height != height) {
            params.width = row.width
            params.height = height
            blur.layoutParams = params
            layoutChanged = true
        }
        // The band always starts at window y = 0, independent of where its
        // host sits in the native hierarchy. A 1px dead zone avoids a
        // translation feedback loop with the host's own layout passes.
        blur.getLocationInWindow(blurPosition)
        if (kotlin.math.abs(blurPosition[1]) > 1) blur.translationY -= blurPosition[1].toFloat()
        blur.setBlurViewport(0, height)
        blur.excludedSampleRoots = listOfNotNull(row, category, filterBar).toSet()
        blur.update(dark, source)
        backdropSource = source
        backdropChanged = true
    }

    private fun updateGlassBackdrop() {
        val blur = headerBlur
        // A newly inserted band starts at 1 px until the next layout. Drawing
        // it as the sample during IME resize would flatten the rest of the bar.
        if (blur != null && (blur.width != blur.layoutParams.width || blur.height != blur.layoutParams.height)) return
        val bar = filterBar
        val sampleHeight = if (blur != null && bar != null) {
            blur.getLocationInWindow(blurPosition)
            bar.getLocationInWindow(filterPosition)
            (filterPosition[1] - blurPosition[1] + bar.height).coerceIn(0, root.height)
        } else 0
        val sample = blur?.sampleForGlass(config, refresh = backdropChanged, minimumHeight = sampleHeight)
        backdropChanged = false
        // The sample is in the blur view's local coordinates, so use that
        // view as the anchor. Fall back to the content while it is unmeasured.
        val source = if (sample == null) backdropSource else blur
        val dark = BilibiliTopBarHooks.topBarDark(config, root)
        val base = backdropBaseColor(dark)
        headerInk?.update(config, dark, source, base, sample)
        categoryCapsules?.update(config, dark, source, base, sample)
        updateFilterChips(dark, if (sample == null) null else blur, base, sample)
    }

    private fun updateFilterChips(dark: Boolean, source: View?, base: Int, sample: RenderNode?) {
        val words = filterWords as? ViewGroup ?: return
        val labelId = ids.getOrPut("name") { activity.resources.getIdentifier("name", "id", activity.packageName) }
        if (labelId == 0) return
        val visible = HashSet<View>(words.childCount)
        val pending = ArrayDeque<View>()
        pending.addLast(words)
        while (pending.isNotEmpty()) {
            val view = pending.removeLast()
            if (view.visibility != View.VISIBLE) continue
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) pending.addLast(view.getChildAt(index))
                continue
            }
            val label = (view as? TextView)?.takeIf { it.id == labelId } ?: continue
            val parent = label.parent as? ViewGroup
            val owner = when {
                label.background != null || label in filterChips -> label
                parent != null && parent !== words && parent.childCount == 1 &&
                    (parent.background != null || parent in filterChips) -> parent
                else -> label
            }
            visible.add(owner)
            val chip = filterChips.getOrPut(owner) { FilterChip(owner, label) }
            chip.apply()
            chip.glass.backdropBaseColor = base
            chip.glass.update(config, dark, source, sample)
            chip.glass.refreshBackdrop()
        }
        val entries = filterChips.entries.iterator()
        while (entries.hasNext()) {
            val (view, chip) = entries.next()
            if (view in visible) continue
            chip.release()
            entries.remove()
        }
    }

    private fun backdropBaseColor(dark: Boolean): Int = if (dark) 0xff17181a.toInt() else Color.WHITE

    /**
     * The row owns both capsules (back + merged field/action) and the
     * RenderNode foreground, exactly like BilibiliSegmentedTopBar on home.
     * Child views keep their EditText, listeners and hit boxes but lose their
     * backgrounds, so their ink alone is recorded during dispatchDraw.
     */
    private fun updateHeaderGlass(geometry: BilibiliSearchVisualPolicy.CapsuleGeometry) {
        if (controls.size < 3) return
        val row = header ?: return
        val back = controls[0]
        val field = controls[1]
        val action = controls[2]
        val ink = headerInk?.takeIf { it.row === row } ?: SearchHeaderInk(row).also {
            headerInk = it
            BilibiliTopBarHooks.registerInk(row, it)
            XposedBridge.log("[LiquidTab][SearchLayout] home-style ink foreground attached")
        }
        controls.forEach { view ->
            remember(view)
            guardedViews.add(view)
            BilibiliSearchGeometryGuard.lockBackground(view, null)
            clearBackground(view)
        }
        clearFieldContainers(field, lock = true)
        remember(row)
        guardedViews.add(row)
        BilibiliSearchGeometryGuard.lockBackground(row, ink)
        if (row.background !== ink) {
            row.background = ink
        }
        // A view-owned background would otherwise clip its children to an
        // empty outline; home does the same for its split row.
        if (row.clipToOutline) row.clipToOutline = false
        val expectedInset = geometry.spans.firstOrNull()?.left ?: 0
        val padded = BilibiliSearchVisualPolicy.areHeaderControlsPadded(
            rowWidth = row.width,
            expectedInset = expectedInset,
            rowPaddingStart = row.paddingStart,
            rowPaddingEnd = row.paddingEnd,
            backLeft = back.left,
            backRight = back.right,
            fieldLeft = field.left,
            fieldRight = field.right,
            actionLeft = action.left,
            actionRight = action.right,
        )
        val fallback = if (!padded) BilibiliSearchVisualPolicy.fallbackHeaderBounds(geometry) else null
        if (fallback != null) {
            val top = if (back.bottom - back.top == geometry.height && back.top >= row.paddingTop) {
                back.top
            } else {
                row.paddingTop
            }
            val bottom = top + geometry.height
            ink.setGeometry(
                Rect(fallback.backLeft, top, fallback.backRight, bottom),
                Rect(fallback.fieldLeft, top, fallback.fieldRight, bottom),
            )
        } else {
            ink.setGeometry(
                Rect(back.left, back.top, back.right, back.bottom),
                Rect(
                    field.left, field.top,
                    field.left + BilibiliSearchVisualPolicy.mergedFieldWidth(
                        field.width, action.left - field.right, action.width,
                    ),
                    field.bottom,
                ),
            )
        }
    }

    private fun releaseHeaderGlass() {
        headerInk?.let { ink ->
            BilibiliSearchGeometryGuard.unlockBackground(ink.row)
            BilibiliTopBarHooks.registerInk(ink.row, null)
            ink.release()
        }
        headerInk = null
    }

    private fun updateCategories(dark: Boolean, stripTopMargin: Int) {
        val strip = find("container_strip") as? ViewGroup
        val tabs = find("tabs_container") as? ViewGroup
        val filter = find("filter_icon_container") as? ViewGroup
        if (strip == null || tabs?.parent !== strip || filter?.parent !== strip) {
            if (category?.isAttachedToWindow == true) return
            releaseCategory()
            return
        }
        // A temporarily hidden strip still owns its glass. Reuse it when the
        // host reveals the existing results again after an IME transition.
        if (!strip.isShown) return
        val tabStrip = find("tabs")?.takeIf { it.parent === tabs } as? ViewGroup
        val tabItems = if (tabStrip is HorizontalScrollView) tabStrip.getChildAt(0) as? ViewGroup else tabStrip
        if (tabStrip == null || tabItems == null || tabItems.childCount == 0) {
            clearBackground(strip)
            releaseCategory()
            return
        }
        val icon = find("filter_icon")?.takeIf { it.parent === filter }
        val previous = categoryCapsules
        if (category !== strip || previous?.tabs !== tabs || previous.tabStrip !== tabStrip || previous.filter !== filter ||
            previous.icon !== icon) {
            releaseCategory()
            category = strip
            remember(strip)
            remember(tabs)
            remember(filter)
            categoryCapsules = CategoryCapsules(strip, tabs, tabStrip, filter, icon)
            XposedBridge.log("[LiquidTab][SearchLayout] native category strip attached")
        }
        clearBackground(tabs)
        clearBackground(filter)
        val height = BilibiliSearchVisualPolicy.categoryStripHeight(
            strip.resources.displayMetrics.density,
        )
        size(strip, ViewGroup.LayoutParams.MATCH_PARENT, height)
        margins(strip, dp(12f), stripTopMargin, dp(12f), dp(4f))
        // The glass expands beyond the strip while the inner scroller keeps
        // its own viewport. Do not restore clipping during a layout sync.
        strip.clipChildren = false
        strip.clipToPadding = false
        (strip.parent as? View)?.let {
            remember(it)
            clearBackground(it)
            it.hideOutlineShadow()
            it.elevation = 0f
            it.stateListAnimator = null
        }
        val filterWidth = dp(44f)
        val filterSpace = if (filter.visibility == View.VISIBLE) filterWidth + dp(8f) else 0
        val nativeEndInset = (tabStrip.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
            val physicalEnd = if (tabs.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                params.leftMargin else params.rightMargin
            maxOf(params.marginEnd, physicalEnd, 0)
        } ?: 0
        size(tabs, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        // The host can already reserve part of the space on the inner strip.
        margins(tabs, 0, 0, (filterSpace - nativeEndInset).coerceAtLeast(0), 0)
        size(tabStrip, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        size(filter, filterWidth, ViewGroup.LayoutParams.MATCH_PARENT)
        icon?.let {
            size(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            padding(it, dp(12f), dp(10f), dp(12f), dp(10f))
            clearBackground(it)
        }
        BilibiliTopBarContrast.register(strip, dark)
        categoryCapsules?.apply(nativeEndInset)
    }

    private fun releaseCategory() {
        categoryCapsules?.release()
        category?.let { BilibiliTopBarContrast.remove(it) }
        categoryCapsules = null
        category = null
    }

    /** Detach everything we own WITHOUT putting stock drawables back. Used on
     *  view-tree rebuild and Activity destroy; neither path may ever draw a
     *  native header frame. Latched geometry deliberately survives rebuilds. */
    private fun detachViews(restoreNative: Boolean = false) {
        publishHeaderInset(0)
        headerBlur?.let(::removeBlur)
        BilibiliSearchGeometryGuard.unlockAll(guardedViews)
        guardedViews.clear()
        desiredPadding.clear()
        desiredMargins.clear()
        geometryDeferrals = 0
        headerBlur = null
        backdropSource = null
        header?.let { BilibiliTopBarContrast.remove(it) }
        header = null
        controls = emptyList()
        releaseHeaderGlass()
        releaseCategory()
        hiddenCategoryDivider = null
        releaseUnderlap(restoreNative)
        saved.clear()
    }

    private fun restoreStatusBarAppearance() {
        statusAppearance?.let {
            activity.window.insetsController?.setSystemBarsAppearance(
                it, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            )
        }
        statusAppearance = null
    }

    /** Only the runtime-disable path: the window stays visible, so every
     *  native value must be put back exactly once. */
    private fun restore() {
        stableStatusBottom = 0
        stableRowLayoutTop = null
        nativeContentTop = 0
        plateOffset = 0
        // detachViews() clears saved, so snapshot the states first.
        val states = saved.values.toList().asReversed()
        detachViews(restoreNative = true)
        states.forEach { it.restore() }
        restoreStatusBarAppearance()
    }
}
