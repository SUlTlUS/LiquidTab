package io.github.offlineglass.rendering

import org.junit.Assert.assertEquals
import org.junit.Test

class MeloXHighlightAngleTest {
    @Test fun uprightAndFlatDevicesStartOnTheTopBottomAxis() {
        assertEquals(90f, meloXHighlightAngle(0f, -1f, 0), 0.0001f)
        assertEquals(90f, meloXHighlightAngle(0f, 0f, 0), 0.0001f)
    }

    @Test fun tiltRotatesTheLightRelativeToTheVerticalBaseline() {
        assertEquals(180f, meloXHighlightAngle(1f, 0f, 0), 0.0001f)
        assertEquals(0f, meloXHighlightAngle(-1f, 0f, 0), 0.0001f)
        assertEquals(270f, meloXHighlightAngle(0f, 1f, 0), 0.0001f)
    }

    @Test fun screenRotationKeepsEquivalentPhysicalTiltsAligned() {
        val portrait = meloXHighlightAngle(0.4f, -0.7f, 0)
        assertEquals(portrait, meloXHighlightAngle(-0.7f, -0.4f, 1), 0.0001f)
        assertEquals(portrait, meloXHighlightAngle(-0.4f, 0.7f, 2), 0.0001f)
        assertEquals(portrait, meloXHighlightAngle(0.7f, 0.4f, 3), 0.0001f)
    }

    @Test fun unavailableSamplesFallBackToTheVerticalAngle() {
        assertEquals(90f, meloXHighlightAngle(Float.NaN, Float.POSITIVE_INFINITY, 0), 0.0001f)
    }
}
