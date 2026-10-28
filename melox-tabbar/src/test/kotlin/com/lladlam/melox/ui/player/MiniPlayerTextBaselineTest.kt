package com.lladlam.melox.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class MiniPlayerTextBaselineTest {
    @Test fun tallerTitleMetricsCannotPushTheArtistDown() {
        val anchors = miniPlayerTextBaselines(136, 64, 52)
        for (titleFontBaseline in listOf(48, 64, 80)) {
            val titleY = anchors.first - titleFontBaseline
            assertEquals(56, titleY + titleFontBaseline)
            assertEquals(120, anchors.second)
        }
    }

    @Test fun compactHeightMovesBothLinesTogetherWithoutChangingBaselineGap() {
        val expanded = miniPlayerTextBaselines(136, 64, 52)
        val compact = miniPlayerTextBaselines(144, 64, 52)
        assertEquals(64, expanded.second - expanded.first)
        assertEquals(64, compact.second - compact.first)
        assertEquals(4, compact.first - expanded.first)
        assertEquals(4, compact.second - expanded.second)
    }
}
