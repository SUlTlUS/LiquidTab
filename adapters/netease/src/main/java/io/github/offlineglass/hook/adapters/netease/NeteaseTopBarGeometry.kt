package io.github.offlineglass.hook.adapters.netease

/** Fit the middle surface inside its existing slot; side controls never participate in resizing. */
internal fun neteaseCompactCapsule(left: Float, right: Float, inkLeft: Float, inkRight: Float,
    padding: Float, minimum: Float): Pair<Float, Float> {
    val available = right - left
    if (available <= 0f || !inkLeft.isFinite() || !inkRight.isFinite() || inkRight <= inkLeft) return left to right
    val width = (inkRight - inkLeft + 2f * padding).coerceAtLeast(minimum).coerceAtMost(available)
    val center = ((inkLeft + inkRight) / 2f).coerceIn(left + width / 2f, right - width / 2f)
    return center - width / 2f to center + width / 2f
}
