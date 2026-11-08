package io.github.offlineglass.rendering

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Primary bloom light shared by the native and MeloX bars; rotation is Surface.ROTATION_*. */
internal fun bloomLightDirection(
    gravityX: Float,
    gravityY: Float,
    displayRotation: Int,
    extraDegrees: Float,
): FloatArray {
    var gx = gravityX.takeIf { it.isFinite() } ?: 0f
    var gy = gravityY.takeIf { it.isFinite() } ?: 0f
    when (displayRotation) {
        1 -> { val x = gx; gx = -gy; gy = x }
        2 -> { gx = -gx; gy = -gy }
        3 -> { val x = gx; gx = gy; gy = -x }
    }
    val magSq = gx * gx + gy * gy
    val inverse = if (magSq > 0.01f) 1f / sqrt(magSq) else 0f
    val x = if (inverse > 0f) gx * inverse else 0f
    val y = if (inverse > 0f) gy * inverse else -1f
    val radians = Math.toRadians(extraDegrees.toDouble())
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    val dx = c * x - s * y
    val dy = s * x + c * y
    val dz = -0.05f
    val length = sqrt(dx * dx + dy * dy + dz * dz)
    return floatArrayOf(dx / length, dy / length, dz / length)
}
