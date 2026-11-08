package io.github.offlineglass.hook.adapters.heybox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeyboxOverlayPaddingTest {
    @Test fun repeatedFramesAndResizingDoNotAccumulateGlassPadding() {
        val lease = HeyboxOverlayPadding(24, true)
        assertEquals(240, lease.update(24, 216))
        assertEquals(240, lease.update(240, 216))
        assertEquals(192, lease.update(240, 168))
        assertEquals(24, lease.nativePadding)
    }

    @Test fun nativePaddingChangesBecomeTheNewRestoreValueWithoutLosingOriginalClip() {
        val lease = HeyboxOverlayPadding(24, true)
        lease.update(24, 216)
        assertEquals(228, lease.update(12, 216))
        assertEquals(228, lease.update(228, 216))
        assertEquals(12, lease.nativePadding)
        assertTrue(lease.originalClip)
    }

    @Test fun transitionalSizesCannotProduceNegativeOrOverflowedPadding() {
        val lease = HeyboxOverlayPadding(24, false)
        assertEquals(24, lease.update(24, -1))
        assertEquals(Int.MAX_VALUE, lease.update(24, Int.MAX_VALUE))
    }
}
