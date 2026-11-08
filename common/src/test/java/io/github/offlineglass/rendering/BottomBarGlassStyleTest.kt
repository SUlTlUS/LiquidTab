package io.github.offlineglass.rendering

import dev.liquidglass.GlassEffects
import dev.liquidglass.GlassStandard
import io.github.offlineglass.config.*
import org.junit.Assert.*
import org.junit.Test

class BottomBarGlassStyleTest {
    private fun read(values: Map<String, Int>) = BottomBarStyle.read { key, fallback -> values[key] ?: fallback }

    @Test fun absentOrInvalidSettingsUseTheOriginal27Default() {
        assertEquals(BottomBarStyle.IOS27, read(emptyMap()))
        for (value in listOf(0, -1, 1, 2, 99, Int.MAX_VALUE)) {
            assertEquals(BottomBarStyle.IOS27, read(mapOf(ConfigContract.KEY_BOTTOM_BAR_STYLE to value)))
        }
        assertEquals(GlassStandard.Ios27, bottomBarGlassStandard(GlassConfig().bottomBarStyle))
    }

    @Test fun oldHighlightPreferencesAndIpcValuesMigrateToTheCompleteStyle() {
        for (style in BottomBarStyle.entries) {
            assertEquals(style, read(mapOf(ConfigContract.KEY_LEGACY_BOTTOM_BAR_HIGHLIGHT_STYLE to style.value)))
            assertEquals(style, read(mapOf(ConfigContract.KEY_BOTTOM_BAR_STYLE to style.value)))
        }
        assertEquals(BottomBarStyle.IOS26, BottomBarStyle.fromValue(26))
        assertEquals(BottomBarStyle.IOS27, BottomBarStyle.fromValue(27))
    }

    @Test fun newChoiceAndOldDefaultWinOverAnOldHighlightChoice() {
        for (style in BottomBarStyle.entries) {
            assertEquals(style, read(mapOf(ConfigContract.KEY_BOTTOM_BAR_STYLE to style.value,
                ConfigContract.KEY_LEGACY_BOTTOM_BAR_HIGHLIGHT_STYLE to 26)))
        }
        assertEquals(BottomBarStyle.IOS26, BottomBarStyle.read(BottomBarStyle.IOS26) { _, fallback -> fallback })
        assertEquals(BottomBarStyle.IOS27, read(mapOf(ConfigContract.KEY_BOTTOM_BAR_STYLE to 0,
            ConfigContract.KEY_LEGACY_BOTTOM_BAR_HIGHLIGHT_STYLE to 26)))
    }

    @Test fun materialAndHighlightFollowTheSameCompleteStandard() {
        for ((style, expected) in listOf(BottomBarStyle.IOS26 to GlassStandard.Ios26,
            BottomBarStyle.IOS27 to GlassStandard.Ios27)) {
            val standard = bottomBarGlassStandard(style)
            assertEquals(expected, standard)
            assertEquals(expected, GlassEffects().materialFor(standard))
            assertEquals(expected, GlassEffects().highlightFor(standard))
        }
    }

    @Test fun wholeBarSelectionAndTopGlassRemainIndependent() {
        val original = GlassConfig(topGlass = TopGlassConfig(TopBarStyle.IOS27))
        val selected = original.copy(bottomBarStyle = BottomBarStyle.IOS26).normalized()
        assertEquals(original.topGlass, selected.topGlass)
        assertEquals(original.copy(bottomBarStyle = BottomBarStyle.IOS26), selected)
        assertEquals(BottomBarStyle.IOS26, selected.copy(topGlass = TopGlassConfig()).normalized().bottomBarStyle)
    }
}
