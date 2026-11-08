package io.github.offlineglass.hook.adapters.taptap

internal data class TaptapIconProjection(val scale: Float, val dx: Float, val dy: Float)

internal fun taptapIconProjection(
    left: Float, top: Float, right: Float, bottom: Float,
    centerX: Float, centerY: Float, size: Float,
): TaptapIconProjection? {
    if (!listOf(left, top, right, bottom, centerX, centerY, size).all(Float::isFinite) ||
        right <= left || bottom <= top || size <= 0f) return null
    val scale = minOf(size / (right - left), size / (bottom - top))
    return TaptapIconProjection(scale, centerX - (left + right) * .5f * scale,
        centerY - (top + bottom) * .5f * scale)
}
