package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliSkinPartsTest {
    @Test fun aMissingOrBlankConfigKeepsEveryPartEnabled() {
        assertEquals(BilibiliSkinParts.all(), BilibiliSkinParts.decode(null))
        assertEquals(BilibiliSkinParts.all(), BilibiliSkinParts.decode(""))
        assertEquals(BilibiliSkinParts.all(), BilibiliSkinParts.decode("   "))
    }

    @Test fun disabledPartsSurviveAnEncodeDecodeRoundTrip() {
        val enabled = BilibiliSkinParts.all() - BilibiliSkinParts.MINE_VIDEO - BilibiliSkinParts.PLAYER
        val state = BilibiliSkinParts.decode(BilibiliSkinParts.encode(enabled))
        assertEquals(enabled, state)
        assertFalse(BilibiliSkinParts.enabled(state, BilibiliSkinParts.MINE_VIDEO))
        assertTrue(BilibiliSkinParts.enabled(state, BilibiliSkinParts.HEADER))
    }

    @Test fun unknownKeysAreIgnoredAndNewPartsDefaultOn() {
        val state = BilibiliSkinParts.decode("header=0,bogus=0,typo=1")
        assertEquals(BilibiliSkinParts.all() - BilibiliSkinParts.HEADER, state)
        assertTrue(BilibiliSkinParts.enabled(state, "brand_new_part"))
    }

    @Test fun malformedEntriesDoNotDisableAnything() {
        assertEquals(BilibiliSkinParts.all(), BilibiliSkinParts.decode("header,=0,refresh="))
    }

    @Test fun everyStoredAssetIsMappedToExactlyOnePart() {
        BilibiliThemeExtras.ASSETS.forEach { asset ->
            assertTrue("$asset has no part", BilibiliSkinParts.partFor(asset) in BilibiliSkinParts.ORDER)
        }
        assertEquals(BilibiliSkinParts.MINE_STATIC,
            BilibiliSkinParts.partFor(BilibiliThemeExtras.MINE_BG))
        assertEquals(BilibiliSkinParts.MINE_STATIC,
            BilibiliSkinParts.partFor(BilibiliThemeExtras.MINE_SQUARED))
        assertEquals(BilibiliSkinParts.MINE_VIDEO,
            BilibiliSkinParts.partFor(BilibiliThemeExtras.MINE_VIDEO))
        assertEquals(BilibiliSkinParts.REFRESH,
            BilibiliSkinParts.partFor(BilibiliThemeExtras.LOADING))
        assertEquals(BilibiliSkinParts.PLAYER,
            BilibiliSkinParts.partFor(BilibiliThemeExtras.PLAY_MIDDLE))
        assertNull(BilibiliSkinParts.partFor(BilibiliThemeExtras.PACKAGE))
    }

    @Test fun anUnknownPartIsNeverGated() {
        assertTrue(BilibiliSkinParts.enabled(emptySet(), "unknown_part"))
    }
}
