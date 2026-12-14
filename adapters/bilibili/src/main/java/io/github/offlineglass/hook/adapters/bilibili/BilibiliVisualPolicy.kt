package io.github.offlineglass.hook.adapters.bilibili

internal object BilibiliVisualPolicy {
    const val LIGHT_FOREGROUND = -13816270 // 0xff2d2e32
    const val DARK_FOREGROUND = -657931 // 0xfff5f5f5
    const val HOME_SECOND_ROW_CAPSULE_HEIGHT_DP = 44f

    data class ToolbarSpan(val left: Int, val right: Int) {
        val center get() = (left + right) / 2
        val width get() = right - left
        fun containsCenter(x: Int) = x in left until right
    }

    fun homeToolbarSpans(
        slots: List<ToolbarSpan>, centers: List<Int>, leadingCenter: Int, searchIndex: Int,
        diameter: Int, gap: Int, inset: Int,
    ): List<ToolbarSpan> {
        fun centered(center: Int, width: Int): ToolbarSpan {
            val left = center - width / 2
            return ToolbarSpan(left, left + width)
        }
        val spans = slots.mapIndexed { index, slot ->
            val center = if (index == 0) leadingCenter else centers[index]
            centered(center, if (index == searchIndex) slot.width - 2 * inset else diameter)
        }.toMutableList()
        for (index in 1 until searchIndex) {
            val center = spans[index - 1].right + gap + diameter / 2
            if (slots[index].containsCenter(center)) spans[index] = centered(center, diameter)
        }
        // The last button anchors this cluster even when the search field cannot be resized.
        for (index in spans.lastIndex - 1 downTo searchIndex + 1) {
            val center = spans[index + 1].left - gap - (diameter - diameter / 2)
            if (slots[index].containsCenter(center)) spans[index] = centered(center, diameter)
        }
        val original = spans[searchIndex]
        val search = ToolbarSpan(
            spans.getOrNull(searchIndex - 1)?.let { it.right + gap } ?: original.left,
            spans.getOrNull(searchIndex + 1)?.let { it.left - gap } ?: original.right,
        )
        if (search.width >= diameter && slots[searchIndex].containsCenter(search.center)) spans[searchIndex] = search
        return spans
    }

    private fun needsContrast(color: Int, dark: Boolean): Boolean {
        if (color ushr 24 == 0) return false
        val red = color ushr 16 and 255
        val green = color ushr 8 and 255
        val blue = color and 255
        if (maxOf(red, green, blue) - minOf(red, green, blue) > 32) return false
        val luminance = 0.2126f * red + 0.7152f * green + 0.0722f * blue
        return if (dark) luminance < 155f else luminance >= 160f
    }

    /**
     * Text tolerates slightly darker neutrals than glyph bitmaps do: the
     * home hotword rotates through #999-class grays, which sat below the old
     * light-mode threshold and stayed unreadable on the glass. Only draw-time
     * text uses this; glyph detection keeps [needsContrast].
     */
    private fun textNeedsContrast(color: Int, dark: Boolean): Boolean {
        if (color ushr 24 == 0) return false
        val red = color ushr 16 and 255
        val green = color ushr 8 and 255
        val blue = color and 255
        if (maxOf(red, green, blue) - minOf(red, green, blue) > 32) return false
        val luminance = 0.2126f * red + 0.7152f * green + 0.0722f * blue
        return if (dark) luminance < 155f else luminance >= 140f
    }

    fun isIconSize(width: Float, height: Float, density: Float): Boolean =
        density > 0f && width > 0f && height > 0f && width <= 64f * density && height <= 64f * density

    /** Matches slim horizontal tab-underline bars without catching square icons, pills or dividers. */
    fun isSlimHorizontalBar(width: Float, height: Float, density: Float): Boolean =
        density > 0f &&
            height > 0f && height <= 12f * density &&
            width >= 6f * density && width <= 200f * density &&
            width > height

    fun protectsImage(name: String?): Boolean = name?.lowercase()?.let { value ->
        listOf("avatar", "face", "skin", "background", "badge", "cover", "logo", "pendant").any(value::contains) ||
            value.endsWith("_bg")
    } ?: false

    /** Only a transparent, predominantly white glyph may receive an otherwise absent tint. */
    fun isLightGlyph(pixels: IntArray): Boolean = isLowContrastGlyph(pixels, false)

    fun isLowContrastGlyph(pixels: IntArray, dark: Boolean): Boolean {
        if (pixels.isEmpty()) return false
        var visible = 0
        var light = 0
        for (color in pixels) {
            if (color ushr 24 < 16) continue
            visible++
            val red = color ushr 16 and 255
            val green = color ushr 8 and 255
            val blue = color and 255
            if (maxOf(red, green, blue) - minOf(red, green, blue) > 32) return false
            if (needsContrast(color, dark)) light++
        }
        return visible >= 4 && visible * 4 <= pixels.size * 3 && light * 100 >= visible * 95
    }

    /** Correct light neutral skin text only; retain alpha and colored selection states. */
    fun topBarText(color: Int, dark: Boolean): Int {
        if (!textNeedsContrast(color, dark)) return color
        val foreground = if (dark) DARK_FOREGROUND else LIGHT_FOREGROUND
        return (color and -0x1000000) or (foreground and 0xffffff)
    }

    /**
     * The rotating home hotword also uses #b0..#e0 neutrals. Those sit above
     * the dark contrast threshold, so the regular text rule leaves them as a
     * washed-out gray on the dark glass. Only the home action row's Compose
     * text uses this narrower fallback; coloured words keep their tint.
     */
    fun homeKeywordText(color: Int, dark: Boolean): Int {
        val alpha = color ushr 24
        if (!dark || alpha == 0) return color
        val red = color ushr 16 and 255
        val green = color ushr 8 and 255
        val blue = color and 255
        if (maxOf(red, green, blue) - minOf(red, green, blue) > 32) return color
        val luminance = 0.2126f * red + 0.7152f * green + 0.0722f * blue
        // SearchBox dims near-white keywords with ~50% alpha, which washes out on
        // dark glass; promote translucent/mid-gray neutrals to opaque DARK_FOREGROUND
        // while keeping near-zero fade frames translucent.
        if (alpha >= 64) {
            if (luminance >= 244f && alpha >= 240) return color
            return DARK_FOREGROUND
        }
        if (luminance >= 244f) return color
        return (color and -0x1000000) or (DARK_FOREGROUND and 0xffffff)
    }
}
