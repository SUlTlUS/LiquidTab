package io.github.offlineglass.hook.adapters.netease

import org.junit.Assert.*
import org.junit.Test

class NeteaseTopBarGeometryTest {
    @Test fun middleFitsTextWithTwelvePixelsOnEitherSide() {
        assertEquals(88f to 312f, neteaseCompactCapsule(60f, 340f, 100f, 300f, 12f, 40f))
    }

    @Test fun wideOrOffCenterTextCannotPushTheGlassIntoStationarySideButtons() {
        assertEquals(60f to 340f, neteaseCompactCapsule(60f, 340f, 0f, 500f, 12f, 40f))
        val (left, right) = neteaseCompactCapsule(60f, 340f, 280f, 350f, 12f, 40f)
        assertTrue(left >= 60f)
        assertEquals(340f, right, 0f)
    }

    @Test fun missingTextKeepsThePreviousSlotAndTinyTextKeepsACapsule() {
        assertEquals(60f to 340f, neteaseCompactCapsule(60f, 340f, Float.NaN, Float.NaN, 12f, 40f))
        assertEquals(180f to 220f, neteaseCompactCapsule(60f, 340f, 199f, 201f, 2f, 40f))
    }
}
