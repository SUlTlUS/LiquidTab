package io.github.offlineglass.hook.adapters.bilibili

/** Fit within a bounding box without cropping or distorting the poster ratio. */
internal object BilibiliPosterGeometry {
    fun fit(sourceWidth: Int, sourceHeight: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        require(sourceWidth > 0 && sourceHeight > 0 && maxWidth > 0 && maxHeight > 0)
        val scale = minOf(maxWidth.toDouble() / sourceWidth, maxHeight.toDouble() / sourceHeight)
        return maxOf(1, (sourceWidth * scale + .5).toInt()) to
            maxOf(1, (sourceHeight * scale + .5).toInt())
    }
}
