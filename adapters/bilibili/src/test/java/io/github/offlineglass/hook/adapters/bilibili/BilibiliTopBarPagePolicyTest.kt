package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.*
import org.junit.Test
import io.github.offlineglass.hook.adapters.bilibili.BilibiliVisualPolicy.ToolbarSpan

class BilibiliTopBarPagePolicyTest {
    @Test fun onlyTheSearchEntryActivityReceivesItsOwnGlassSession() {
        assertTrue(BilibiliTopBarHooks.isBiliSearchActivity("com.bilibili.search2.main.BiliMainSearchActivity"))
        assertTrue(BilibiliTopBarHooks.isBiliSearchActivity("tv.danmaku.bili.BiliMainSearchActivity"))
        assertFalse(BilibiliTopBarHooks.isBiliSearchActivity("tv.danmaku.bili.MainActivityV2"))
        assertFalse(BilibiliTopBarHooks.isBiliSearchActivity("com.bilibili.search2.main.SearchResultActivity"))
    }

    @Test fun searchPageCapsulesUseTheStandardToolbarMetrics() {
        // 1272px wide at 2.75 density: 44dp = 121px, 10dp = 28px, 12dp = 33px.
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.capsuleGeometry(1272, 2.75f, 228))
        assertEquals(121, geometry.height)
        assertEquals(168, geometry.top)
        assertEquals(
            listOf(ToolbarSpan(33, 154), ToolbarSpan(182, 1090), ToolbarSpan(1118, 1239)),
            geometry.spans,
        )
    }

    @Test fun searchActionReservesRoomForItsLabel() {
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.capsuleGeometry(360, 1f, 24, 56))
        assertEquals(listOf(ToolbarSpan(12, 56), ToolbarSpan(66, 282), ToolbarSpan(292, 348)), geometry.spans)
        assertNull(BilibiliSearchVisualPolicy.capsuleGeometry(160, 1f, 24, 56))
    }

    @Test fun underlapLiftsContentBehindTheWholeChrome() {
        // 720x1600 @2x: row bottom 152, content native top 152, strip 80px tall.
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 80, 2f))
        assertEquals(152, geometry.contentShift)
        assertEquals(160, geometry.stripTop)
        assertEquals(248, geometry.filterTop)
        assertEquals(248, geometry.blurHeight)
        // tail 8dp + first-item gap 16dp = 48px at 2x.
        assertEquals(296, geometry.listPaddingTop)
    }

    @Test fun filterWordsSitBelowTheBandAndReserveListSpace() {
        // Same page with its 40dp filter row present: band stays above the words.
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 80, 2f, 80))
        assertEquals(248, geometry.filterTop)
        assertEquals(248, geometry.blurHeight)
        assertEquals(376, geometry.listPaddingTop)
    }

    @Test fun firstResultKeepsClearSpaceBelowTheFade() {
        val plain = checkNotNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 80, 2f))
        val filtered = checkNotNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 80, 2f, 80))
        // The band (or band + filter row) ends well before the first card.
        assertEquals(48, plain.listPaddingTop - plain.blurHeight)
        assertEquals(48, filtered.listPaddingTop - (filtered.blurHeight + 80))
        assertTrue(plain.listPaddingTop > plain.blurHeight)
    }

    @Test fun categoryStripMatchesTheHomeSecondRowVisualHeight() {
        // Home's second row is 36dp / 126px; the first-row capsule stays 44dp.
        assertEquals(72, BilibiliSearchVisualPolicy.categoryStripHeight(2f))
        assertEquals(99, BilibiliSearchVisualPolicy.categoryStripHeight(2.75f))
        assertTrue(
            BilibiliSearchVisualPolicy.categoryStripHeight(2f) <
                checkNotNull(BilibiliSearchVisualPolicy.capsuleGeometry(720, 2f, 0)).height,
        )
        // The band and the first row follow the shorter strip.
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 72, 2f))
        assertEquals(240, geometry.blurHeight)
        assertEquals(288, geometry.listPaddingTop)
    }

    @Test fun mergedFieldCapsuleSpansBothControls() {
        assertEquals(988, BilibiliSearchVisualPolicy.mergedFieldWidth(800, 28, 160))
        // A zero gap still includes the action button's own width.
        assertEquals(960, BilibiliSearchVisualPolicy.mergedFieldWidth(800, 0, 160))
        assertEquals(0, BilibiliSearchVisualPolicy.mergedFieldWidth(-1, -1, -1))
    }

    @Test fun underlapLiftPutsTheOpaquePlateAtWindowTop() {
        // Cold open: content container at 316, then the host stacks a 154px
        // AppBar and a 140px filter AppBar above the SwipeRefreshLayout plate.
        // Lifting only the container leaves that plate (the visible boundary)
        // at y=294; lifting by both puts it at y=0.
        assertEquals(316, BilibiliSearchVisualPolicy.underlapLift(316, 0))
        assertEquals(610, BilibiliSearchVisualPolicy.underlapLift(316, 294))
        assertEquals(0, 316 + 294 - BilibiliSearchVisualPolicy.underlapLift(316, 294))
        // Negative/invalid inputs can never grow the lift.
        assertEquals(294, BilibiliSearchVisualPolicy.underlapLift(-8, 294))
        assertEquals(0, BilibiliSearchVisualPolicy.underlapLift(-8, -8))
    }

    @Test fun underlapRejectsMissingOrAlreadyLiftedContent() {
        assertNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 0, 80, 2f))
        assertNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 0, 2f))
        assertNull(BilibiliSearchVisualPolicy.underlapGeometry(-1, 152, 80, 2f))
        assertNull(BilibiliSearchVisualPolicy.underlapGeometry(152, 152, 80, 2f, -1))
    }

    @Test fun geometryGuardMapsRelativePaddingAndMarginsForLtrAndRtl() {
        assertArrayEquals(
            intArrayOf(33, 12, 44, 8),
            BilibiliSearchGeometryGuard.resolvePhysicalPadding(33, 12, 44, 8, rtl = false),
        )
        assertArrayEquals(
            intArrayOf(44, 12, 33, 8),
            BilibiliSearchGeometryGuard.resolvePhysicalPadding(33, 12, 44, 8, rtl = true),
        )
        assertArrayEquals(
            intArrayOf(28, 0, 16, 0),
            BilibiliSearchGeometryGuard.resolvePhysicalMargins(28, 0, 16, 0, rtl = false),
        )
        assertArrayEquals(
            intArrayOf(16, 0, 28, 0),
            BilibiliSearchGeometryGuard.resolvePhysicalMargins(28, 0, 16, 0, rtl = true),
        )
    }

    @Test fun headerControlsPaddedCheckDetectsHostEdgeToEdgeReset() {
        assertTrue(
            BilibiliSearchVisualPolicy.areHeaderControlsPadded(
                rowWidth = 1272,
                expectedInset = 33,
                rowPaddingStart = 33,
                rowPaddingEnd = 33,
                backLeft = 33,
                backRight = 154,
                fieldLeft = 182,
                fieldRight = 1090,
                actionLeft = 1118,
                actionRight = 1239,
            ),
        )
        assertFalse(
            BilibiliSearchVisualPolicy.areHeaderControlsPadded(
                rowWidth = 1272,
                expectedInset = 33,
                rowPaddingStart = 0,
                rowPaddingEnd = 0,
                backLeft = 0,
                backRight = 121,
                fieldLeft = 121,
                fieldRight = 1151,
                actionLeft = 1151,
                actionRight = 1272,
            ),
        )
        assertFalse(
            BilibiliSearchVisualPolicy.areHeaderControlsPadded(
                rowWidth = 1272,
                expectedInset = 33,
                rowPaddingStart = 33,
                rowPaddingEnd = 33,
                backLeft = 0,
                backRight = 121,
                fieldLeft = 149,
                fieldRight = 1090,
                actionLeft = 1118,
                actionRight = 1239,
            ),
        )
    }

    @Test fun fallbackHeaderBoundsMatchesStandardCapsuleGeometry() {
        val geometry = checkNotNull(BilibiliSearchVisualPolicy.capsuleGeometry(1272, 2.75f, 228))
        val bounds = checkNotNull(BilibiliSearchVisualPolicy.fallbackHeaderBounds(geometry))
        assertEquals(33, bounds.backLeft)
        assertEquals(168, bounds.backTop)
        assertEquals(154, bounds.backRight)
        assertEquals(289, bounds.backBottom)
        assertEquals(182, bounds.fieldLeft)
        assertEquals(168, bounds.fieldTop)
        assertEquals(1239, bounds.fieldRight)
        assertEquals(289, bounds.fieldBottom)
        assertNull(
            BilibiliSearchVisualPolicy.fallbackHeaderBounds(
                BilibiliSearchVisualPolicy.CapsuleGeometry(0, 0, emptyList()),
            ),
        )
    }
}

