package io.github.offlineglass.hook.adapters.anigamer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnigamerFloatingGeometryTest {
    @Test fun vipAndCategoryClearGlassWithTheSameGap() {
        val lift = anigamerFloatingTranslation(900, 72, 800, 12f)
        assertEquals(-40f, lift, 0f)
        assertEquals(788f, 900 - 72 + lift, 0f)
    }

    @Test fun secondaryActionsKeepTheirNativeStackSpacing() {
        val lift = anigamerFloatingTranslation(900, 72, 800, 12f)
        val primaryTop = 900 - 72 - 56 + lift
        val secondaryBottom = 900 - 144 + lift
        assertEquals(16f, primaryTop - secondaryBottom, 0f)
    }

    @Test fun matchingWindowAndNativeInsetsDoNotChangeTheLift() {
        assertEquals(
            anigamerFloatingTranslation(900, 72, 800, 12f),
            anigamerFloatingTranslation(924, 96, 800, 12f), 0f,
        )
    }

    @Test fun smallerGlassAndUpdatedNativeMarginsReleaseUnneededLift() {
        assertEquals(-20f, anigamerFloatingTranslation(900, 72, 820, 12f), 0f)
        assertEquals(0f, anigamerFloatingTranslation(900, 144, 800, 12f), 0f)
    }

    @Test fun repeatedFramesCannotAccumulateOffsetOrPushControlsDown() {
        repeat(100) {
            assertEquals(-40f, anigamerFloatingTranslation(900, 72, 800, 12f), 0f)
        }
        assertTrue(anigamerFloatingTranslation(900, 72, 880, 12f) <= 0f)
    }
}
