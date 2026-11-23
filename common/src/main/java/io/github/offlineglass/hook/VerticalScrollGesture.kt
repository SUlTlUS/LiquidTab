package io.github.offlineglass.hook

import kotlin.math.abs

/** Locks a drag to its original axis and reports vertical direction after 18 px. */
internal class VerticalScrollGesture(private val touchSlop: Float) {
    private var active = false
    private var axis = 0 // 0 undecided, 1 vertical, 2 horizontal
    private var startX = 0f
    private var startY = 0f
    private var previousY = 0f
    private var distance = 0f

    fun begin(x: Float, y: Float) {
        active = true
        axis = 0
        startX = x
        startY = y
        previousY = y
        distance = 0f
    }

    /** True for upward finger motion, false for downward, null below the threshold. */
    fun move(x: Float, y: Float): Boolean? {
        if (!active || axis == 2) return null
        if (axis == 0) {
            val dx = abs(x - startX)
            val dy = abs(y - startY)
            if (maxOf(dx, dy) < touchSlop) return null
            axis = if (dy > dx) 1 else 2
            if (axis == 2) return null
        }
        val delta = previousY - y
        previousY = y
        if (delta == 0f) return null
        if (distance * delta < 0f) distance = 0f
        distance += delta
        if (abs(distance) < 18f) return null
        val upward = distance > 0f
        distance = 0f
        return upward
    }

    fun cancel() {
        active = false
        distance = 0f
    }
}
