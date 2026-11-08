package io.github.offlineglass.hook.adapters.netease

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.NativeViewportGlass
import io.github.offlineglass.rendering.NativeGlassFusion
import kotlin.math.min
import kotlin.math.roundToInt

/** Three independent optical surfaces; native controls retain their hit regions. */
internal class NeteaseTopGlass(private val target: View) : Drawable(), Drawable.Callback {
    private val fusion: NativeGlassFusion = NativeGlassFusion(target) { surfaces.mapNotNull { it.fusionBody() } }
    private val surfaces: List<NativeViewportGlass> = List(3) { NativeViewportGlass(target).apply {
        useOriginalSketchMotion = true
        setMotionContent(emptyList()); callback = this@NeteaseTopGlass
        onFusionGeometryChanged = fusion::refresh
        fusionCapsule = true
    } }
    private val origin = IntArray(2)
    private val controlPosition = IntArray(2)
    private val ink = RectF()
    private val labelInk = RectF()
    private val targetMatrix = Matrix()
    private val inverseTarget = Matrix()
    private val labelMatrix = Matrix()
    private val relativeMatrix = Matrix()
    private fun control(name: String): View? = target.findViewById(
        target.resources.getIdentifier(name, "id", target.context.packageName))

    private fun categoryInkBounds(): Boolean {
        val categories = control("tl_custom_theme") ?: return false
        targetMatrix.reset()
        target.transformMatrixToGlobal(targetMatrix)
        if (!targetMatrix.invert(inverseTarget)) return false
        ink.setEmpty()
        fun visit(view: View) {
            if (!view.isShown) return
            if (view is TextView && !view.text.isNullOrBlank()) {
                val layout = view.layout ?: return
                if (layout.lineCount == 0) return
                val left = (0 until layout.lineCount).minOf { layout.getLineLeft(it) }
                val right = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
                if (right <= left) return
                labelInk.set(view.compoundPaddingLeft + left - view.scrollX,
                    (view.totalPaddingTop - view.scrollY).toFloat(),
                    view.compoundPaddingLeft + right - view.scrollX,
                    (view.totalPaddingTop + layout.height - view.scrollY).toFloat())
                labelMatrix.reset()
                view.transformMatrixToGlobal(labelMatrix)
                relativeMatrix.setConcat(inverseTarget, labelMatrix)
                relativeMatrix.mapRect(labelInk)
                if (ink.isEmpty) ink.set(labelInk) else ink.union(labelInk)
            } else if (view is ViewGroup) {
                for (i in 0 until view.childCount) visit(view.getChildAt(i))
            }
        }
        visit(categories)
        return !ink.isEmpty
    }

    fun update(config: GlassConfig, dark: Boolean, source: View?) {
        listOf("menu_icon_container", "tl_custom_theme", "iv_custom_theme_icon").forEachIndexed { index, name ->
            surfaces[index].setMotionContent(listOfNotNull(control(name)))
        }
        val base = source?.let { generateSequence(it.parent as? View) { view -> view.parent as? View }
            .mapNotNull { view -> (view.background as? ColorDrawable)?.color }.firstOrNull() }
            ?: if (dark) 0xFF18191B.toInt() else 0xFFFFFFFF.toInt()
        surfaces.forEach { it.backdropBaseColor = base; it.update(config, dark, source) }
        fusion.update(config, dark, source, base)
    }

    fun refreshBackdrop() = surfaces.forEach { it.refreshBackdrop() }
    fun release() {
        fusion.release()
        surfaces.forEach { it.release(); it.callback = null }
    }

    override fun draw(canvas: Canvas) {
        val density = target.resources.displayMetrics.density
        val diameter = min(bounds.height() - 6f * density, NeteaseTopBarMetrics.HEIGHT_DP * density).roundToInt()
        if (diameter <= 0) return
        target.getLocationInWindow(origin)
        fun center(view: View?, fallback: Float): Int {
            if (view == null || view.width == 0) return fallback.roundToInt()
            view.getLocationInWindow(controlPosition)
            return controlPosition[0] - origin[0] + view.width / 2
        }
        val left = center(control("menu_icon_container"), 28f * density)
        val right = center(control("iv_custom_theme_icon"), bounds.right - 28f * density)
        val top = bounds.top + (bounds.height() - diameter) / 2
        val gap = (NeteaseTopBarMetrics.GAP_DP * density).roundToInt()
        val half = diameter / 2
        surfaces[0].setBounds(left - half, top, left - half + diameter, top + diameter)
        val middleHeight = diameter
        val middleTop = bounds.top + (bounds.height() - middleHeight) / 2
        val fullLeft = (left - half + diameter + gap).toFloat()
        val fullRight = (right - half - gap).toFloat()
        val middle = if (categoryInkBounds()) neteaseCompactCapsule(fullLeft, fullRight, ink.left, ink.right,
            NeteaseTopBarMetrics.CONTENT_INSET_DP * density, diameter.toFloat()) else fullLeft to fullRight
        surfaces[1].setBounds(middle.first.roundToInt(), middleTop, middle.second.roundToInt(), middleTop + middleHeight)
        surfaces[2].setBounds(right - half, top, right - half + diameter, top + diameter)
        fusion.drawSurfaces(canvas, bounds, surfaces)
    }

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
