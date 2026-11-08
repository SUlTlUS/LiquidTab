package io.github.offlineglass.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View

/** Translation that keeps visible icon pixels inside their original native clip windows. */
internal data class ViewportGlassDragRange(val minX: Float, val maxX: Float, val minY: Float, val maxY: Float) {
    fun intersect(other: ViewportGlassDragRange) = ViewportGlassDragRange(
        maxOf(minX, other.minX), minOf(maxX, other.maxX), maxOf(minY, other.minY), minOf(maxY, other.maxY))

    fun x(value: Float) = if (minX <= 0f && maxX >= 0f) value.coerceIn(minX, maxX) else 0f
    fun y(value: Float) = if (minY <= 0f && maxY >= 0f) value.coerceIn(minY, maxY) else 0f

    companion object {
        val NONE = ViewportGlassDragRange(0f, 0f, 0f, 0f)

        /** Once per press, before changing clipping or starting the native animation. */
        fun capture(views: List<View>, target: View, maxPixels: Float): ViewportGlassDragRange {
            var result = ViewportGlassDragRange(-maxPixels, maxPixels, -maxPixels, maxPixels)
            for (view in views) {
                if (view.width !in 1..512 || view.height !in 1..512) return NONE
                val ink = runCatching {
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                        view.draw(canvas)
                        val pixels = IntArray(view.width * view.height)
                        bitmap.getPixels(pixels, 0, view.width, 0, 0, view.width, view.height)
                        var left = view.width; var right = -1; var top = view.height; var bottom = -1
                        for (y in 0 until view.height) for (x in 0 until view.width) {
                            if (pixels[y * view.width + x] ushr 24 != 0) {
                                left = minOf(left, x); right = maxOf(right, x)
                                top = minOf(top, y); bottom = maxOf(bottom, y)
                            }
                        }
                        if (right < left) null else intArrayOf(left, top, right + 1, bottom + 1)
                    } finally { bitmap.recycle() }
                }.getOrNull() ?: return NONE
                result = result.intersect(ViewportGlassDragRange(-ink[0].toFloat(),
                    (view.width - ink[2]).toFloat(), -ink[1].toFloat(), (view.height - ink[3]).toFloat()))
                val location = IntArray(2).also(view::getLocationInWindow)
                var parent = view.parent as? View
                while (parent != null) {
                    val position = IntArray(2).also(parent::getLocationInWindow)
                    result = result.intersect(ViewportGlassDragRange(
                        (position[0] + parent.paddingLeft - location[0] - ink[0]).toFloat(),
                        (position[0] + parent.width - parent.paddingRight - location[0] - ink[2]).toFloat(),
                        (position[1] + parent.paddingTop - location[1] - ink[1]).toFloat(),
                        (position[1] + parent.height - parent.paddingBottom - location[1] - ink[3]).toFloat()))
                    if (parent === target) break
                    parent = parent.parent as? View
                }
            }
            return result
        }
    }
}
