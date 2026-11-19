package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliPlaybackTabsTest {
    @Test fun capsuleWidthAdaptsToIntrinsicTabStripWidth() {
        // Short tabs ("简介" + "评论"): strip = 304px with zero outer TabLayout padding -> width = 304px.
        val compact = checkNotNull(
            BilibiliPlaybackTabs.computeAdaptiveLayout(
                stripWidth = 304,
                tabsPaddingHorizontal = 0,
                availableWidth = 660,
            ),
        )
        assertEquals(304, compact.width)
        assertFalse(compact.overflows)

        // Expanded comment count ("简介" + "评论 4916"): strip grows to 369px -> capsule grows proportionally.
        val expanded = checkNotNull(
            BilibiliPlaybackTabs.computeAdaptiveLayout(
                stripWidth = 369,
                tabsPaddingHorizontal = 0,
                availableWidth = 660,
            ),
        )
        assertEquals(369, expanded.width)
        assertFalse(expanded.overflows)
    }

    @Test fun capsuleClampsToAvailableSpaceBeforeDanmakuInput() {
        val clamped = checkNotNull(
            BilibiliPlaybackTabs.computeAdaptiveLayout(
                stripWidth = 720,
                tabsPaddingHorizontal = 0,
                availableWidth = 600,
            ),
        )
        assertEquals(600, clamped.width)
        assertTrue(clamped.overflows)
    }

    @Test fun rejectsUnmeasuredOrZeroAvailableGeometry() {
        assertNull(BilibiliPlaybackTabs.computeAdaptiveLayout(0, 0, 600))
        assertNull(BilibiliPlaybackTabs.computeAdaptiveLayout(304, 0, 0))
    }
}
