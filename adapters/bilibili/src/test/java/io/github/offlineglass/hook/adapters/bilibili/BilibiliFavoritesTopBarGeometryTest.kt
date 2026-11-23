package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliFavoritesTopBarGeometryTest {
    @Test
    fun iconSurfaceUsesTheComponentSquareSizeNotNativeSlotSize() {
        // 3x density: native slot is 36x40dp; component action is 44x44dp.
        assertArrayEquals(
            intArrayOf(0, 0, 132, 132),
            BilibiliFavoritesTopBarGeometry.standardBounds(
                0, 0, 132, 132, 3f, icon = true, labelWidthPx = 0f,
            ),
        )
    }

    @Test
    fun labelSurfaceUsesStandardHeightAndIntrinsicWidthWithComponentPadding() {
        // 30dp label + 24dp horizontal content padding = 54dp.
        assertArrayEquals(
            intArrayOf(39, 9, 201, 141),
            BilibiliFavoritesTopBarGeometry.standardBounds(
                0, 0, 240, 150, 3f, icon = false, labelWidthPx = 90f,
            ),
        )
    }

    @Test
    fun shortLabelStillGetsTheMinimumComponentButtonWidth() {
        assertArrayEquals(
            intArrayOf(24, 9, 156, 141),
            BilibiliFavoritesTopBarGeometry.standardBounds(
                0, 0, 180, 150, 3f, icon = false, labelWidthPx = 24f,
            ),
        )
    }

    @Test
    fun degenerateNativeSlotHasNoSurface() {
        assertNull(BilibiliFavoritesTopBarGeometry.standardBounds(
            10, 10, 10, 80, 3f, icon = true, labelWidthPx = 0f,
        ))
    }

    @Test
    fun firstRowTabCapsuleWrapsAllThreeCategoriesAsOnePill() {
        assertArrayEquals(
            intArrayOf(0, 0, 648, 132),
            BilibiliFavoritesTopBarGeometry.tabCapsuleBounds(
                0, 0, 648, 132, 3f, contentLeftPx = 0, contentRightPx = 648,
            ),
        )
    }

    @Test
    fun secondRowTabCapsuleWrapsFourCategoriesWithoutStretchingAcrossEmptySlot() {
        // 52dp tall container (156px at 3x), 4 categories occupy 654px inside an 840px wide TabLayout.
        assertArrayEquals(
            intArrayOf(0, 12, 654, 144),
            BilibiliFavoritesTopBarGeometry.tabCapsuleBounds(
                0, 0, 840, 156, 3f, contentLeftPx = 0, contentRightPx = 654,
            ),
        )
    }

    @Test
    fun iconForegroundFollowsLightAndDarkPalette() {
        assertEquals(
            BilibiliVisualPolicy.LIGHT_FOREGROUND,
            BilibiliFavoritesTopBarGeometry.iconForegroundColor(dark = false),
        )
        assertEquals(
            BilibiliVisualPolicy.DARK_FOREGROUND,
            BilibiliFavoritesTopBarGeometry.iconForegroundColor(dark = true),
        )
    }
}
