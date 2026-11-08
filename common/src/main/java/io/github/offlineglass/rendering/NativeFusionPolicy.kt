package io.github.offlineglass.rendering

import androidx.compose.ui.geometry.Rect
import dev.liquidglass.GlassStandard
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopBarStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal data class NativeGlassFusionBody(
    val bounds: Rect, val restWidth: Float, val restHeight: Float,
    val press: Float, val surfaceColor: Int,
)

internal data class NativeFusionOptics(
    val blurRadiusDp: Float, val refractionHeightDp: Float, val refractionAmountDp: Float,
    val saturation: Float, val depth: Boolean, val dispersion: Boolean,
)

internal fun nativeFusionEnabled(config: GlassConfig, hasSource: Boolean, bodies: Int): Boolean =
    config.enabled && config.backdropCapture && config.liquidGlassEnabled &&
        !config.solidBarEnabled && hasSource && bodies >= 2

internal fun nativeFusionBlend(a: NativeGlassFusionBody, b: NativeGlassFusionBody): Float =
    8f + 8f * max(a.press, b.press).coerceIn(0f, 1f)

/** Only adjacent capsules in the same row may share a connection. */
internal fun nativeFusionPairs(bodies: List<NativeGlassFusionBody>, density: Float):
    List<Pair<NativeGlassFusionBody, NativeGlassFusionBody>> = bodies.filter {
        it.bounds.width > 0f && it.bounds.height > 0f && it.restWidth > 0f && it.restHeight > 0f
    }.sortedBy { it.bounds.center.x }.zipWithNext().filter { (a, b) ->
        abs(a.bounds.center.y - b.bounds.center.y) < min(a.bounds.height, b.bounds.height) * .5f &&
            b.bounds.left - a.bounds.right < nativeFusionBlend(a, b) * density
    }

/** A connected chain must be painted once; pairwise overlays repaint the middle body's old rim. */
internal fun nativeFusionGroups(bodies: List<NativeGlassFusionBody>, density: Float): List<List<NativeGlassFusionBody>> {
    val groups = mutableListOf<MutableList<NativeGlassFusionBody>>()
    for ((a, b) in nativeFusionPairs(bodies, density)) {
        val last = groups.lastOrNull()
        if (last != null && last.last() == a && last.size < 6) last += b
        else groups += mutableListOf(a, b)
    }
    return groups
}

internal fun nativeFusionScale(body: NativeGlassFusionBody, standard: GlassStandard): Pair<Float, Float> =
    if (standard == GlassStandard.Ios26) body.bounds.width / body.restWidth to body.bounds.height / body.restHeight
    else 1f to 1f

internal fun nativeFusionStandard(config: GlassConfig): GlassStandard = when (config.topGlass.style) {
    TopBarStyle.IOS26 -> GlassStandard.Ios26
    TopBarStyle.IOS27 -> GlassStandard.Ios27
}

internal fun nativeFusionOptics(config: GlassConfig): NativeFusionOptics {
    val body = ViewportGlassStyle.from(config.topGlass)
    return NativeFusionOptics(config.topGlass.blurRadius, body.lensHeightDp, body.lensAmountDp,
        body.saturation, body.depth, body.dispersion)
}

internal fun nativeFusionBody(rest: Rect, sx: Float, sy: Float, dx: Float, dy: Float,
    press: Float, color: Int): NativeGlassFusionBody {
    val center = rest.center
    val hw = rest.width * sx / 2f
    val hh = rest.height * sy / 2f
    return NativeGlassFusionBody(Rect(center.x + dx - hw, center.y + dy - hh,
        center.x + dx + hw, center.y + dy + hh), rest.width, rest.height, press, color)
}
