package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.NativeGlassFusion
import kotlin.math.roundToInt

/**
 * One canvas for the collapsed playback comment bar: the input capsule and the
 * emoji button share one static glass material. Native controls keep their own text,
 * icons, hit boxes and padding; only their backgrounds are taken over.
 *
 * Both surfaces are normalised to the standard 44 dp capsule height, centred
 * on the native control. This changes no layout measurement, IME geometry or
 * click target.
 */
internal class BilibiliCommentBarGlass(private val row: View, compose: Boolean = false) :
    Drawable(), Drawable.Callback {

    private val composeHost = compose
    private val fieldGlass = BilibiliTopBarGlass(row).apply {
        callback = this@BilibiliCommentBarGlass
        fusionCapsule = true
        inputSurface = true
        useOriginalSketchMotion = true
        clipContentToSurface = true
        if (composeHost) canvasContentMotion = true
    }
    private val emojiGlass = BilibiliTopBarGlass(row).apply {
        callback = this@BilibiliCommentBarGlass
        fusionCapsule = true
        inputSurface = true
        useOriginalSketchMotion = true
        clipContentToSurface = true
        if (composeHost) canvasContentMotion = true
    }
    val surfaces = listOf(fieldGlass, emojiGlass)
    private val fusion = NativeGlassFusion(row, allowColorBackdrop = true) {
        surfaces.mapNotNull { it.fusionBody() }
    }
    private val geometry = Rect()

    /** Keep native ink attached to its own capsule during the shared drag gesture. */
    fun bindNativeContent(field: View?, emoji: View?) {
        if (composeHost) return
        fieldGlass.setMotionContent(listOfNotNull(field))
        emojiGlass.setMotionContent(listOfNotNull(emoji))
    }

    private fun standardHeight(): Int = standardHeightPx(row.resources.displayMetrics.density)

    /** [field] / [emoji] are native control rects in the shared canvas coordinates. */
    fun setGeometry(field: Rect, emoji: Rect?) {
        val height = standardHeight()
        val density = row.resources.displayMetrics.density
        // The emoji rect describes the narrow glyph; its glass is a centred
        // square. Measure the resting gap from the glass edge, not the glyph.
        val emojiGlassLeft = emoji?.takeUnless { it.isEmpty }
            ?.let { (it.left + it.right) / 2 - height / 2 }
        val bridge = if (field.isEmpty || emojiGlassLeft == null) 0
            else fusionBridge(field.right, emojiGlassLeft, density)
        val fieldRect = if (bridge > 0) Rect(field.left, field.top, field.right + bridge, field.bottom) else field
        val emojiRect = emoji?.let {
            if (bridge > 0) Rect(it.left - bridge, it.top, it.right, it.bottom) else it
        }
        val fieldBounds = standardRect(fieldRect, height)
        fieldGlass.bounds = fieldBounds
        // The native Icon scope is only the glyph (24dp) inside a 44dp button.
        // Keeping its width while normalising the height would draw a narrow
        // vertical capsule and visually squash the emoji. Build a square
        // surface centred on the glyph, vertically aligned with the input.
        emojiGlass.bounds = emojiRect?.let { square ->
            standardSquare(square.left, square.top, square.right, square.bottom,
                fieldBounds.centerY().takeUnless { fieldBounds.isEmpty }, height)
                ?.let { box -> Rect(box[0], box[1], box[2], box[3]) }
        } ?: Rect(0, 0, 0, 0)
        geometry.set(0, 0, fieldGlass.bounds.right.coerceAtLeast(emojiGlass.bounds.right),
            fieldGlass.bounds.bottom.coerceAtLeast(emojiGlass.bounds.bottom))
        // setBounds() already invalidates only when the rect actually changes.
        // An unconditional invalidate here would pump a redraw every frame.
    }

    private fun standardRect(native: Rect, height: Int): Rect {
        val box = standardCapsule(native.left, native.top, native.right, native.bottom, height)
            ?: return Rect(0, 0, 0, 0)
        return Rect(box[0], box[1], box[2], box[3])
    }

    /** Native collapsed bar: sample the real comment list behind the glass. */
    fun update(config: GlassConfig, dark: Boolean, source: View?, base: Int) {
        surfaces.forEach { surface ->
            surface.backdropBaseColor = base
            surface.update(config, dark, source)
            if (source?.isDirty == true) surface.refreshBackdrop()
        }
        fusion.update(config, dark, source, base)
    }

    /** Compose comment bar: the list display list is recorded without the input. */
    fun updateRecorded(config: GlassConfig, dark: Boolean, view: View, recording: RenderNode, base: Int) {
        surfaces.forEach { surface ->
            surface.updateRecorded(config, dark, view, recording)
        }
        // The recorded node lives in the Compose canvas, not in a View that the
        // fusion host can look up as an ancestor. Fused material uses the page
        // base colour; the separated resting surfaces still sample the list.
        fusion.update(config, dark, null, base)
    }

    override fun draw(canvas: Canvas) = draw(canvas, bounds.takeUnless { it.isEmpty } ?: geometry)

    fun draw(canvas: Canvas, area: Rect) {
        val visible = surfaces.filterNot { it.bounds.isEmpty }
        if (visible.isEmpty() || area.isEmpty) return
        if (visible.size == 2 && visible.any { it.motionActive }) {
            fusion.drawSurfaces(canvas, area, visible)
        } else {
            visible.forEach { it.draw(canvas) }
        }
    }

    fun release() {
        row.removeOnAttachStateChangeListener(fusion)
        surfaces.forEach { surface ->
            surface.release()
            surface.callback = null
        }
        fusion.release()
    }

    // The Compose path never installs this Drawable as a View background, so
    // invalidateSelf() has no callback chain to drive a frame. Forward motion
    // frames to the host View explicitly; idle frames must not pump a redraw.
    override fun invalidateDrawable(who: Drawable) {
        invalidateSelf()
        if (composeHost && surfaces.any { it.motionActive }) row.invalidate()
    }
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        if (composeHost) {
            row.postDelayed(what, (`when` - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L))
        } else scheduleSelf(what, `when`)
    }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        if (composeHost) row.removeCallbacks(what) else unscheduleSelf(what)
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** Breathing room below the floating bar, so it never sits on the edge. */
        const val BOTTOM_PADDING_DP = 8f
        /** Right margin: the emoji button must not touch the screen edge. */
        const val SIDE_PADDING_DP = 12f
        /** Resting gap between the input capsule and the emoji button. */
        const val GAP_DP = 8f
        fun bottomPaddingPx(density: Float): Int =
            (BOTTOM_PADDING_DP * density).roundToInt().coerceAtLeast(0)
        fun sidePaddingPx(density: Float): Int =
            (SIDE_PADDING_DP * density).roundToInt().coerceAtLeast(0)
        fun gapPx(density: Float): Int =
            (GAP_DP * density).roundToInt().coerceAtLeast(0)

        /**
         * Horizontal layout of the floating bar in the capsule canvas.
         * Returns [fieldRight, emojiLeft, emojiRight, emojiShiftX]. The input
         * capsule is shortened to make room for a right margin and a resting
         * gap; the whole emoji button (glass + native glyph) shifts left by
         * [rightPaddingPx]. Pure geometry for off-device checks.
         */
        fun barLayout(nativeFieldRight: Int, emojiCentre: Int, sizePx: Int,
            rightPaddingPx: Int, gapPx: Int): IntArray {
            val shift = -rightPaddingPx.coerceAtLeast(0)
            val emojiLeft = emojiCentre - sizePx / 2 + shift
            val emojiRight = emojiLeft + sizePx
            val fieldRight = minOf(nativeFieldRight, emojiLeft - gapPx.coerceAtLeast(0))
                .coerceAtLeast(1)
            return intArrayOf(fieldRight, emojiLeft, emojiRight, shift)
        }

        /** The same 44 dp capsule height used by the home/search toolbars. */
        fun standardHeightPx(density: Float): Int =
            (BilibiliVisualPolicy.HOME_SECOND_ROW_CAPSULE_HEIGHT_DP * density)
                .roundToInt().coerceAtLeast(1)

        /**
         * Keep the native control's horizontal span and vertical centre, but
         * normalise its height. Pure geometry so the contract can be checked
         * off-device; null for degenerate rects.
         */
        fun standardCapsule(left: Int, top: Int, right: Int, bottom: Int, heightPx: Int): IntArray? {
            if (right <= left || bottom <= top || heightPx <= 0) return null
            val centre = (top + bottom) / 2
            val topEdge = centre - heightPx / 2
            return intArrayOf(left, topEdge, right, topEdge + heightPx)
        }

        /**
         * The emoji control is a square 44dp button: centre it on the native
         * glyph but take the row's vertical centre so it lines up with the
         * input capsule. Never stretch a narrow glyph into a tall capsule.
         */
        fun standardSquare(left: Int, top: Int, right: Int, bottom: Int,
            rowCentreY: Int?, sizePx: Int): IntArray? {
            if (right <= left || bottom <= top || sizePx <= 0) return null
            val cx = (left + right) / 2
            val cy = rowCentreY ?: (top + bottom) / 2
            val squareLeft = cx - sizePx / 2
            val squareTop = cy - sizePx / 2
            return intArrayOf(squareLeft, squareTop, squareLeft + sizePx, squareTop + sizePx)
        }

        /**
         * Some hosts leave a gap wider than the 16dp pressed blend, which would
         * make fusion unreachable. Extend both capsule edges towards each other,
         * capped at 6dp, so a press drag can still join them. Normal layouts
         * (gap <= 16dp) are left untouched: they stay separated at rest.
         */
        fun fusionBridge(fieldRight: Int, emojiLeft: Int, density: Float): Int {
            val gap = emojiLeft - fieldRight
            val pressedBlend = 16f * density
            if (gap <= pressedBlend) return 0
            return minOf(((gap - pressedBlend) / 2f).roundToInt() + 1,
                (6f * density).roundToInt()).coerceAtLeast(0)
        }

        fun baseColor(source: View?, dark: Boolean): Int {
            generateSequence(source) { it.parent as? View }.forEach { view ->
                val color = (view.background as? android.graphics.drawable.ColorDrawable)?.color
                if (color != null && Color.alpha(color) == 255) return color
            }
            val fallback = source?.let {
                runCatching { it.context.getColor(BilibiliApkContract.resource(it.context, "Bg1", "color")) }
                    .getOrNull()
            }
            return fallback?.takeIf { Color.alpha(it) == 255 }
                ?: if (dark) 0xff17181a.toInt() else Color.WHITE
        }

        private val rowOrigin = IntArray(2)
        private val viewPosition = IntArray(2)

        /** View rect expressed in the coordinate system of [row]'s background canvas. */
        fun rectIn(row: View, view: View): Rect {
            row.getLocationInWindow(rowOrigin)
            view.getLocationInWindow(viewPosition)
            val left = viewPosition[0] - rowOrigin[0]
            val top = viewPosition[1] - rowOrigin[1]
            return Rect(left, top, left + view.width, top + view.height)
        }
    }
}
