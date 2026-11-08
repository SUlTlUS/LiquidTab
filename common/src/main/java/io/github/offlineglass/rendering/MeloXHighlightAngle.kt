package io.github.offlineglass.rendering

import kotlin.math.PI
import kotlin.math.atan2

internal const val MeloXInitialHighlightAngle = 90f

/** Start at the top/bottom axis, then rotate that light with device tilt. */
internal fun meloXHighlightAngle(
    gravityX: Float, gravityY: Float, displayRotation: Int,
): Float {
    val direction = bloomLightDirection(gravityX, gravityY, displayRotation, 0f)
    val delta = atan2(direction[1], direction[0]) * (180f / PI.toFloat()) + 90f
    val angle = (MeloXInitialHighlightAngle + delta) % 360f
    return if (angle < 0f) angle + 360f else angle
}
