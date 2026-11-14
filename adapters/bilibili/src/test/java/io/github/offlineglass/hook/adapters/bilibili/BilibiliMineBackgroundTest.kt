package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliMineBackgroundTest {
    @Test fun theMatchingStaticImageWinsOverItsSiblingAndTheHeader() {
        assertEquals("squared", BilibiliMineBackground.staticPath("squared", "plain", "header"))
        assertEquals("plain", BilibiliMineBackground.staticPath("plain", "squared", "header"))
    }

    @Test fun aMissingMineImageFallsBackToItsSiblingThenTheThemeHeader() {
        assertEquals("sibling", BilibiliMineBackground.staticPath(null, "sibling", "header"))
        assertEquals("header", BilibiliMineBackground.staticPath(null, null, "header"))
        assertNull(BilibiliMineBackground.staticPath(null, null, null))
    }

    @Test fun blankPathsAreNotHandedToTheHost() {
        assertEquals("header", BilibiliMineBackground.staticPath("  ", "", "header"))
        assertNull(BilibiliMineBackground.staticPath("  ", "", null))
    }

    @Test fun withoutALocalSkinTheOfficialAnimatorIsLeftUntouched() {
        assertNull(BilibiliMineBackground.animatorPath(null, false))
        assertNull(BilibiliMineBackground.animatorPath("file:///clip", false))
    }

    @Test fun aLocalSkinWithoutAClipClearsTheAnimatorSoTheHostDrawsTheStaticBackground() {
        assertEquals(BilibiliMineBackground.EMPTY_ANIMATOR,
            BilibiliMineBackground.animatorPath(null, true))
        assertEquals(BilibiliMineBackground.EMPTY_ANIMATOR,
            BilibiliMineBackground.animatorPath("  ", true))
    }

    @Test fun aLocalClipIsPassedThrough() {
        assertEquals("file:///clip", BilibiliMineBackground.animatorPath("file:///clip", true))
    }
}
