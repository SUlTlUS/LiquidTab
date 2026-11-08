package io.github.offlineglass.rendering

import kotlin.math.ceil
import io.github.offlineglass.config.TopGlassConfig

/** Sketch Button's 12/24dp lens and Backdrop's 24dp shadow, adapted to native headers.
 * Depth, dispersion and the 8dp inner shadow are local header defaults, not Figma tokens.
 */
internal data class ViewportGlassStyle(
    val lensHeightDp: Float = 12f,
    val lensAmountDp: Float = 24f,
    val depth: Boolean = true,
    val dispersion: Boolean = true,
    val saturation: Float = 1.5f,
    val highlight: Highlight = Highlight.DIRECTIONAL,
    val highlightWidthDp: Float = 0.5f,
    val highlightAngleDegrees: Float = 45f,
    val highlightFalloff: Float = 1f,
    val shadowRadiusDp: Float = 24f,
    val innerShadowRadiusDp: Float = 8f,
    val pressedExpansionDp: Float = 4f,
    val dragStrength: Float = .15f,
) {
    enum class Highlight { DIRECTIONAL, AMBIENT, PLAIN }

    companion object {
        fun from(config: TopGlassConfig) = when (config.style) {
            io.github.offlineglass.config.TopBarStyle.IOS26 -> ViewportGlassStyle()
            // GlassButton 27 uses shared Sketch 2dp blur, 12/24dp lens and vibrancy;
            // contour, tint and lighting are supplied by NativeGlassControlSurface.
            io.github.offlineglass.config.TopBarStyle.IOS27 -> ViewportGlassStyle(
                depth = false, dispersion = false, highlightWidthDp = 0f,
                shadowRadiusDp = 0f, innerShadowRadiusDp = 0f,
            )
        }
    }

    /** Blur needs its footprint beyond the furthest dispersed lens sample. */
    fun samplePadding(blurPx: Float, density: Float, liquid: Boolean): Int = ceil(
        blurPx.coerceAtLeast(0f) * 3f + if (liquid) {
            lensAmountDp.coerceAtLeast(0f) * density * if (dispersion) 2f else 1f
        } else 0f,
    ).toInt()
}
