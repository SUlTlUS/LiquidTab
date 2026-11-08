package io.github.offlineglass.rendering

import kotlin.math.ceil
import kotlin.math.min

/** Matches Kyant Backdrop Highlight.Default and HighlightNode's inner stroke. */
internal object BottomBarHighlightSpec {
    const val WidthDp = 0.5f
    const val BlurRadiusDp = WidthDp / 2f

    fun strokeWidthPx(density: Float, minDimensionPx: Float): Float =
        ceil(min(WidthDp * density, minDimensionPx / 2f)) * 2f
}
