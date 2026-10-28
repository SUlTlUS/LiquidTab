package io.github.offlineglass.hook.adapters.netease

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.NativeViewportGlass
import kotlin.math.min
import kotlin.math.roundToInt

/** Three independent optical surfaces; native controls retain their hit regions. */
internal class NeteaseTopGlass(private val target: View) : Drawable(), Drawable.Callback {
    private val surfaces = List(3) { NativeViewportGlass(target).apply { callback = this@NeteaseTopGlass } }
    private val origin = IntArray(2)
    private val controlPosition = IntArray(2)
    private fun control(name: String): View? = target.findViewById(
        target.resources.getIdentifier(name, "id", target.context.packageName))

    fun update(config: GlassConfig, dark: Boolean, source: View?) {
        val base = source?.let { generateSequence(it.parent as? View) { view -> view.parent as? View }
            .mapNotNull { view -> (view.background as? ColorDrawable)?.color }.firstOrNull() }
            ?: if (dark) 0xFF18191B.toInt() else 0xFFFFFFFF.toInt()
        surfaces.forEach { it.backdropBaseColor = base; it.update(config, dark, source) }
    }

    fun refreshBackdrop() = surfaces.forEach { it.refreshBackdrop() }
    fun release() = surfaces.forEach { it.release(); it.callback = null }

    override fun draw(canvas: Canvas) {
        val density = target.resources.displayMetrics.density
        val diameter = min(bounds.height() - 6f * density, 44f * density).roundToInt()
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
        val gap = (4f * density).roundToInt()
        val half = diameter / 2
        surfaces[0].setBounds(left - half, top, left - half + diameter, top + diameter)
        val middleHeight = min(diameter, (40f * density).roundToInt())
        val middleTop = bounds.top + (bounds.height() - middleHeight) / 2
        surfaces[1].setBounds(left - half + diameter + gap, middleTop, right - half - gap, middleTop + middleHeight)
        surfaces[2].setBounds(right - half, top, right - half + diameter, top + diameter)
        surfaces.forEach { it.draw(canvas) }
    }

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
