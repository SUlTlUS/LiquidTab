package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliPosterGeometryTest {
    @Test fun portraitPosterKeepsOriginalRatio() {
        val (width, height) = BilibiliPosterGeometry.fit(1125, 1620, 240, 420)
        assertEquals(240, width)
        assertEquals(346, height)
        assertTrue(height > width)
    }

    @Test fun landscapePosterDoesNotBecomeASquare() {
        val (width, height) = BilibiliPosterGeometry.fit(1600, 900, 240, 420)
        assertEquals(240, width)
        assertEquals(135, height)
    }

    @Test fun veryTallPosterShrinksBothDimensions() {
        val (width, height) = BilibiliPosterGeometry.fit(200, 1000, 240, 420)
        assertEquals(84, width)
        assertEquals(420, height)
    }
}
