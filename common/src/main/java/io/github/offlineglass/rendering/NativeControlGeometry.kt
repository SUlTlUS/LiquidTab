package io.github.offlineglass.rendering

import kotlin.math.*

/** Copyright The Flutter Authors. BSD-3-Clause; see META-INF/liquidtab/Flutter-LICENSE.
 * Flutter's RSuperellipse octant fit, adapted from the component source.
 * Local to the native View bridge: preserve fractional bounds instead of a radial profile.
 */
internal fun nativeCornerCurves(width: Float, height: Float, radius: Float): FloatArray {
    if (!width.isFinite() || !height.isFinite() || !radius.isFinite() || min(width, height) <= 0f)
        return FloatArray(12)
    val r = radius.coerceIn(0f, min(width, height) * .5f).toDouble()
    if (r <= .001) return FloatArray(12)
    val along = nativeCornerOctant(width * .5, r) ?: return FloatArray(12)
    val across = nativeCornerOctant(height * .5, r) ?: return FloatArray(12)
    return floatArrayOf(along[0], along[1], along[2], along[3],
        across[0], across[1], across[2], across[3], along[4], along[5], across[4], across[5])
}

private val ratios = doubleArrayOf(2.0, 2.1, 2.2, 2.3, 2.4, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0)
private val exponents = doubleArrayOf(2.0, 2.18349805, 2.33888662, 2.48660575, 2.62226596,
    2.75148990, 3.36298265, 4.08649929, 4.85481134, 5.62945551, 6.43023796)
private val joints = doubleArrayOf(1.13276676, 1.20311921, 1.28698796, 1.36351941, 1.44717976,
    1.53385819, 1.98288283, 2.23811846, 2.47563463, 2.72948597, 2.98020421)

private fun nativeCornerOctant(a: Double, radius: Double): FloatArray? {
    val ratio = 2 * a / radius
    val n: Double
    val joint: Double
    if (ratio > 5.0) {
        n = exponents.last() + 1.559599389 * (ratio - 5)
        joint = joints.last() + .522807185 * (ratio - 5)
    } else {
        val bounded = ratio.coerceIn(2.0, 5.0)
        var i = 0
        while (i < ratios.lastIndex - 1 && bounded > ratios[i + 1]) i++
        val t = ((bounded - ratios[i]) / (ratios[i + 1] - ratios[i])).coerceIn(0.0, 1.0)
        n = exponents[i] * (1 - t) + exponents[i + 1] * t
        joint = joints[i] * (1 - t) + joints[i + 1] * t
    }
    val x = (1 - 1 / joint) * a
    val y = (1 - (x / a).pow(n)).coerceAtLeast(0.0).pow(1 / n) * a
    if (y < .00001) return null
    val tangent = (x / y).pow(n - 1)
    val d = (x - tangent * y) / (1 - tangent)
    val arcRadius = (a - d - (1 - sqrt(.5)) * radius) * sqrt(2.0)
    val meet = a - (1 - sqrt(.5)) * radius
    val dx = meet - x
    val dy = meet - y
    val chord = hypot(dx, dy)
    val reach = arcRadius * arcRadius - chord * chord / 4
    if (chord <= 1e-9 || reach < -1e-6) return null
    val factor = sqrt(max(0.0, reach)) / chord
    val cx = (x + meet) * .5 + dy * factor
    val cy = (y + meet) * .5 - dx * factor
    return floatArrayOf(n.toFloat(), x.toFloat(), y.toFloat(), arcRadius.toFloat(),
        cx.toFloat(), cy.toFloat()).takeIf { result -> result.all { it.isFinite() } }
}
