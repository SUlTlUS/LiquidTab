package io.github.offlineglass.hook.adapters.taptap

import org.junit.Assert.*
import org.junit.Test

class TaptapIconProjectionTest {
    @Test fun imageInsideWideNativeButtonFillsTheMeloXIconBox() {
        // A 60px icon inside a 240px button must fill a 72px destination.
        val p = taptapIconProjection(90f, 12f, 150f, 72f, 36f, 36f, 72f)!!
        assertEquals(72f, 60f * p.scale, .001f)
        assertEquals(36f, 120f * p.scale + p.dx, .001f)
        assertEquals(36f, 42f * p.scale + p.dy, .001f)
    }

    @Test fun rectangularAnimatedArtworkKeepsItsAspectRatioAndCenter() {
        val p = taptapIconProjection(20f, 8f, 100f, 48f, 12f, 12f, 24f)!!
        assertEquals(24f, 80f * p.scale, .001f)
        assertEquals(12f, 40f * p.scale, .001f)
        assertEquals(12f, 60f * p.scale + p.dx, .001f)
        assertEquals(12f, 28f * p.scale + p.dy, .001f)
    }

    @Test fun unavailableArtworkNeverProducesAnInvalidCanvasTransform() {
        assertNull(taptapIconProjection(0f, 0f, 0f, 40f, 12f, 12f, 24f))
        assertNull(taptapIconProjection(0f, 0f, 40f, 40f, 12f, 12f, 0f))
        assertNull(taptapIconProjection(0f, Float.NaN, 40f, 40f, 12f, 12f, 24f))
    }
}
