package io.github.offlineglass.hook.adapters.bilibili

import kotlin.math.ceil
import kotlin.math.roundToInt

/** Shared GlassButton top-bar metrics projected onto native Bilibili controls.
 * The Bilibili skin screen uses 44.dp square GlassButtons for its top actions.
 */
internal object BilibiliFavoritesTopBarGeometry {
    const val CONTROL_SIZE_DP = 44f
    const val LABEL_HORIZONTAL_PADDING_DP = 12f
    const val ROW_HORIZONTAL_INSET_DP = 12f
    const val ACTION_GAP_DP = 4f
    const val TAB_STRIP_HORIZONTAL_PADDING_DP = 6f
    const val SUB_TAB_TITLE_HORIZONTAL_PADDING_DP = 5f
    const val SUB_TAB_TITLE_MARGIN_DP = 2f
    const val SUB_TAB_DIVIDER_MARGIN_DP = 4f

    /**
     * Returns a centred [left, top, right, bottom] glass rect in the native
     * control's local coordinates. Icons are square; labels use intrinsic
     * text width plus the component button's horizontal content padding.
     */
    fun standardBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        density: Float,
        icon: Boolean,
        labelWidthPx: Float,
    ): IntArray? {
        if (right <= left || bottom <= top || density <= 0f) return null
        val size = (CONTROL_SIZE_DP * density).roundToInt().coerceAtLeast(1)
        val desiredWidth = if (icon) size else maxOf(
            size, ceil(labelWidthPx + LABEL_HORIZONTAL_PADDING_DP * 2f * density).toInt(),
        )
        val width = desiredWidth.coerceAtMost(right - left)
        val height = size.coerceAtMost(bottom - top)
        if (width <= 0 || height <= 0) return null
        val centreX = (left + right) / 2
        val centreY = (top + bottom) / 2
        val surfaceLeft = centreX - width / 2
        val surfaceTop = centreY - height / 2
        return intArrayOf(surfaceLeft, surfaceTop, surfaceLeft + width, surfaceTop + height)
    }

    /**
     * Returns a single [left, top, right, bottom] glass capsule rect wrapping
     * an entire native TabLayout's visible category items at the standard 44dp
     * top-bar height, clamped to the TabLayout's own bounds.
     */
    fun tabCapsuleBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        density: Float,
        contentLeftPx: Int,
        contentRightPx: Int,
    ): IntArray? {
        if (right <= left || bottom <= top || density <= 0f) return null
        val size = (CONTROL_SIZE_DP * density).roundToInt().coerceAtLeast(1)
        val height = size.coerceAtMost(bottom - top)
        if (height <= 0) return null
        val hasContentSpan = contentRightPx > contentLeftPx
        val spanLeft = if (hasContentSpan) contentLeftPx.coerceIn(left, right) else left
        val desiredRight = if (hasContentSpan) maxOf(spanLeft + size, contentRightPx) else right
        val spanRight = desiredRight.coerceIn(spanLeft, right)
        if (spanRight <= spanLeft) return null
        val centreY = (top + bottom) / 2
        val surfaceTop = centreY - height / 2
        return intArrayOf(spanLeft, surfaceTop, spanRight, surfaceTop + height)
    }

    /** Returns the high-contrast monochrome icon color matching the active bar palette. */
    fun iconForegroundColor(dark: Boolean): Int =
        if (dark) BilibiliVisualPolicy.DARK_FOREGROUND else BilibiliVisualPolicy.LIGHT_FOREGROUND
}
