package io.github.offlineglass.hook.adapters.bilibili

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pure-JVM sprite-strip frame geometry for Bilibili theme loading frame sheets. */
internal object BilibiliThemeAnimation {
    data class SpriteStrip(
        val frameWidthPx: Int,
        val frameHeightPx: Int,
        val frameCount: Int,
        val horizontal: Boolean,
    )

    fun detectSpriteStrip(widthPx: Int, heightPx: Int): SpriteStrip? {
        if (widthPx <= 0 || heightPx <= 0) return null
        if (widthPx >= heightPx * 2) {
            val count = (widthPx.toFloat() / heightPx).roundToInt()
            if (count < 2) return null
            val tolerance = maxOf(count, (heightPx * 0.12f).roundToInt())
            if (abs(widthPx - count * heightPx) > tolerance) return null
            val frameWidth = widthPx / count
            if (frameWidth <= 0) return null
            return SpriteStrip(frameWidth, heightPx, count, horizontal = true)
        }
        if (heightPx >= widthPx * 2) {
            val count = (heightPx.toFloat() / widthPx).roundToInt()
            if (count < 2) return null
            val tolerance = maxOf(count, (widthPx * 0.12f).roundToInt())
            if (abs(heightPx - count * widthPx) > tolerance) return null
            val frameHeight = heightPx / count
            if (frameHeight <= 0) return null
            return SpriteStrip(widthPx, frameHeight, count, horizontal = false)
        }
        return null
    }
}
