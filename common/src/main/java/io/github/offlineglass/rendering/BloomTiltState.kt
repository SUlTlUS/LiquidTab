package io.github.offlineglass.rendering

import kotlin.math.sqrt

/** A fresh visible session can publish immediately while rotation fusion starts. */
internal class BloomTiltState {
    var gravityX = 0f
        private set
    var gravityY = 0f
        private set
    var hasSample = false
        private set
    var hasRotation = false
        private set
    private var lastDirX = 0f
    private var lastDirY = -1f

    fun beginSession() {
        // Retain the last visible orientation until a new sample replaces it.
        hasSample = false
        hasRotation = false
    }

    fun acceleration(x: Float, y: Float, z: Float): Boolean {
        if (hasRotation || !x.isFinite() || !y.isFinite() || !z.isFinite()) return false
        val length = sqrt(x * x + y * y + z * z)
        if (length !in 4.9f..14.8f) return false
        return update(-x / length, -y / length)
    }

    fun rotation(x: Float, y: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || x * x + y * y > 1.01f) return false
        val handover = !hasRotation
        hasRotation = true
        return update(x, y, handover)
    }

    private fun update(x: Float, y: Float, force: Boolean = false): Boolean {
        val first = !hasSample
        if (first) {
            gravityX = x
            gravityY = y
            hasSample = true
        } else {
            gravityX += (x - gravityX) * 0.15f
            gravityY += (y - gravityY) * 0.15f
        }
        val magSq = gravityX * gravityX + gravityY * gravityY
        val inverse = if (magSq > 0.01f) 1f / sqrt(magSq) else 0f
        val dx = if (inverse > 0f) gravityX * inverse else 0f
        val dy = if (inverse > 0f) gravityY * inverse else -1f
        val deltaSq = (dx - lastDirX) * (dx - lastDirX) + (dy - lastDirY) * (dy - lastDirY)
        if (!first && !force && deltaSq < 0.0007f) return false
        lastDirX = dx
        lastDirY = dy
        return true
    }
}
