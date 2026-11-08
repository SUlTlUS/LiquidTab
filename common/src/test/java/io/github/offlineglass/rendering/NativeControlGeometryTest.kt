package io.github.offlineglass.rendering

import org.junit.Assert.*
import org.junit.Test

class NativeControlGeometryTest {
    @Test fun fractionalLongControlsKeepAnalyticCornerCoordinates() {
        val actual = nativeCornerCurves(1067.25f, 113.5f, 50f)
        assertEquals(12, actual.size)
        assertTrue(actual.all { it.isFinite() })
        assertTrue(actual[0] > actual[4])
        assertFalse(actual.contentEquals(nativeCornerCurves(1068f, 114f, 50f)))
    }

    @Test fun rotatedControlsExchangeTheirOctantsAndCircles() {
        val wide = nativeCornerCurves(360f, 114f, 50f)
        val tall = nativeCornerCurves(114f, 360f, 50f)
        assertArrayEquals(wide.copyOfRange(0, 4), tall.copyOfRange(4, 8), 0f)
        assertArrayEquals(wide.copyOfRange(8, 10), tall.copyOfRange(10, 12), 0f)
    }

    @Test fun invalidSizesAndExcessiveRadiiCannotProduceNaN() {
        assertArrayEquals(FloatArray(12), nativeCornerCurves(Float.NaN, 40f, 20f), 0f)
        assertArrayEquals(FloatArray(12), nativeCornerCurves(40f, 0f, 20f), 0f)
        assertArrayEquals(nativeCornerCurves(48f, 360f, 24f), nativeCornerCurves(48f, 360f, 400f), 0f)
    }
}
