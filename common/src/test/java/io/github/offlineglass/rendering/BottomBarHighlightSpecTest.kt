package io.github.offlineglass.rendering

import org.junit.Assert.assertEquals
import org.junit.Test

class BottomBarHighlightSpecTest {
    @Test fun fractionalDensitiesUseWholePixelInnerWidths() {
        // These are the visible inner widths after the doubled stroke is clipped.
        for ((density, visiblePixels) in listOf(1f to 1f, 1.5f to 1f, 2f to 1f, 2.75f to 2f, 3.5f to 2f)) {
            assertEquals(visiblePixels, BottomBarHighlightSpec.strokeWidthPx(density, 56f * density) / 2f, 0f)
        }
    }

    @Test fun narrowShapesClampBeforePixelRounding() {
        assertEquals(2f, BottomBarHighlightSpec.strokeWidthPx(8f, 1f), 0f)
        assertEquals(0f, BottomBarHighlightSpec.strokeWidthPx(3f, 0f), 0f)
    }
}
