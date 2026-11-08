package io.github.offlineglass.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportGlassDragRangeTest {
    @Test fun extremeGestureNeverExceedsMaximum() {
        val range = ViewportGlassDragRange(-4f, 4f, -4f, 4f)
        for (value in listOf(-10000f, -5f, 0f, 5f, 10000f)) {
            assertTrue(range.x(value) in -4f..4f)
            assertTrue(range.y(value) in -4f..4f)
        }
    }

    @Test fun everyVisiblePixelStaysInsideItsOriginalWindow() {
        // A 40px icon with asymmetric empty margins, inside a tighter parent.
        val range = ViewportGlassDragRange(-4f, 4f, -4f, 4f)
            .intersect(ViewportGlassDragRange(-3f, 1f, -2f, 6f))
            .intersect(ViewportGlassDragRange(-1f, 4f, -4f, 1f))
        for (value in -100..100) {
            val dx = range.x(value.toFloat()); val dy = range.y(value.toFloat())
            assertTrue(3f + dx >= 0f && 39f + dx <= 40f)
            assertTrue(2f + dy >= 0f && 34f + dy <= 40f)
            assertTrue(dx >= -1f && dy <= 1f)
        }
    }

    @Test fun fullSizePublishIconDoesNotMove() {
        val range = ViewportGlassDragRange(-4f, 4f, -4f, 4f).intersect(ViewportGlassDragRange.NONE)
        assertEquals(0f, range.x(100f), 0f)
        assertEquals(0f, range.y(-100f), 0f)
    }

    @Test fun inconsistentExistingClipsDoNotForceAnIconJump() {
        val range = ViewportGlassDragRange(2f, 1f, -1f, -2f)
        assertEquals(0f, range.x(10f), 0f)
        assertEquals(0f, range.y(-10f), 0f)
    }
}
