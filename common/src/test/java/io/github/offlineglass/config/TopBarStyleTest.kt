package io.github.offlineglass.config

import io.github.offlineglass.rendering.ViewportGlassStyle
import org.junit.Assert.*
import org.junit.Test

class TopBarStyleTest {
    @Test fun oldCustomValuesAreNotReadAsAStyle() {
        val old = mapOf("top_highlight_style" to 2, "top_blur" to 16, "top_shadow" to 0)
        val reads = mutableListOf<String>()
        val result = TopGlassConfig.read { key, default -> reads.add(key); old[key] ?: default }
        assertEquals(TopBarStyle.IOS26, result.style)
        assertEquals(listOf(TopGlassConfig.KEY_STYLE), reads)
    }

    @Test fun bothStandardsSurvivePreferencesAndIpcWithoutCustomParameters() {
        for (style in TopBarStyle.entries) {
            val saved = mutableMapOf<String, Int>()
            val value = TopGlassConfig(style)
            value.write { key, v -> saved[key] = v }
            assertEquals(mapOf("top_bar_style" to style.value), saved)
            assertEquals(value, TopGlassConfig.read { key, fallback -> saved[key] ?: fallback })
        }
    }

    @Test fun corruptStyleCannotSelectAnInvalidRenderer() {
        for (value in listOf(Int.MIN_VALUE, 0, 1, 2, 99, Int.MAX_VALUE)) {
            assertEquals(TopBarStyle.IOS26, TopGlassConfig.read { _, _ -> value }.style)
        }
    }

    @Test fun switchingTo27ChangesTheWholeOpticalPresetAndRemoves26Decorations() {
        val legacy = ViewportGlassStyle.from(TopGlassConfig(TopBarStyle.IOS26))
        val modern = ViewportGlassStyle.from(TopGlassConfig(TopBarStyle.IOS27))
        assertTrue(legacy.depth && legacy.dispersion)
        assertFalse(modern.depth || modern.dispersion)
        assertEquals(0f, modern.highlightWidthDp, 0f)
        assertEquals(0f, modern.innerShadowRadiusDp, 0f)
        assertEquals(0f, modern.shadowRadiusDp, 0f)
        assertEquals(12f, modern.lensHeightDp, 0f)
        assertEquals(24f, modern.lensAmountDp, 0f)
        assertEquals(1.5f, modern.saturation, 0f)
    }
}
