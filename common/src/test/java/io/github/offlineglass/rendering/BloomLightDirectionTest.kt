package io.github.offlineglass.rendering

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class BloomLightDirectionTest {
    @Test fun flatAndUnavailableSamplesKeepTheUprightLight() {
        val reference = bloomLightDirection(0f, 0f, 0, -45f)
        assertArrayEquals(reference, bloomLightDirection(0.02f, -0.02f, 0, -45f), 0.00001f)
        assertArrayEquals(reference, bloomLightDirection(Float.NaN, Float.POSITIVE_INFINITY, 0, -45f), 0.00001f)
    }

    @Test fun screenRotationKeepsEquivalentPhysicalTiltsAligned() {
        val portrait = bloomLightDirection(0.4f, -0.7f, 0, -45f)
        assertArrayEquals(portrait, bloomLightDirection(-0.7f, -0.4f, 1, -45f), 0.00001f)
        assertArrayEquals(portrait, bloomLightDirection(-0.4f, 0.7f, 2, -45f), 0.00001f)
        assertArrayEquals(portrait, bloomLightDirection(0.7f, 0.4f, 3, -45f), 0.00001f)
    }

    @Test fun tiltStrengthDoesNotChangeTheDirectionOrBrightness() {
        assertArrayEquals(bloomLightDirection(0.2f, -0.3f, 0, 90f),
            bloomLightDirection(0.4f, -0.6f, 0, 90f), 0.00001f)
        for (rotation in 0..3) {
            val direction = bloomLightDirection(0.4f, -0.7f, rotation, -45f)
            assertEquals(1f, sqrt(direction.sumOf { (it * it).toDouble() }).toFloat(), 0.00001f)
            assertTrue(direction[2] < 0f)
        }
    }

    @Test fun panelAndSelectionUseTheOrdinaryBarsDistinctLightOffsets() {
        val panel = bloomLightDirection(0f, -1f, 0, -45f)
        val selection = bloomLightDirection(0f, -1f, 0, 90f)
        assertTrue(panel[0] < 0f && panel[1] < 0f)
        assertTrue(selection[0] > 0.99f)
        assertEquals(panel[2], selection[2], 0.00001f)
    }
}
