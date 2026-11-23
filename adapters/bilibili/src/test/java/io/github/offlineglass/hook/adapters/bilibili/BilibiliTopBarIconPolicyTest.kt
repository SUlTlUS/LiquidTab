package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.*
import org.junit.Test

class BilibiliTopBarIconPolicyTest {
    @Test fun lightIconTintGetsTheSameForegroundAndKeepsAlpha() {
        assertEquals(BilibiliVisualPolicy.LIGHT_FOREGROUND, BilibiliVisualPolicy.topBarText(-1, false))
        assertEquals(0x402d2e32, BilibiliVisualPolicy.topBarText(0x40eeeeee, false))
        assertEquals(-1, BilibiliVisualPolicy.topBarText(-1, true))
    }

    @Test fun midGrayHotwordTextIsCorrectedOnTheGlass() {
        // #999-class rotating hotwords sat below the old light threshold and
        // stayed unreadable on the translucent glass.
        assertEquals(BilibiliVisualPolicy.LIGHT_FOREGROUND, BilibiliVisualPolicy.topBarText(0xff999999.toInt(), false))
        assertEquals(0x802d2e32.toInt(), BilibiliVisualPolicy.topBarText(0x80999999.toInt(), false))
        // Already-readable dark grays keep their intended hierarchy.
        assertEquals(0xff808080.toInt(), BilibiliVisualPolicy.topBarText(0xff808080.toInt(), false))
        // Dark mode already covered #999; keep it covered.
        assertEquals(BilibiliVisualPolicy.DARK_FOREGROUND, BilibiliVisualPolicy.topBarText(0xff999999.toInt(), true))
    }

    @Test fun transparentWhiteGlyphIsRecognizedWithoutTreatingOpaquePhotosAsMasks() {
        val whiteGlyph = IntArray(100) { if (it < 30) -1 else 0 }
        assertTrue(BilibiliVisualPolicy.isLightGlyph(whiteGlyph))
        assertFalse(BilibiliVisualPolicy.isLightGlyph(IntArray(100) { -1 }))
        assertFalse(BilibiliVisualPolicy.isLightGlyph(IntArray(100)))
        assertFalse(BilibiliVisualPolicy.isLightGlyph(IntArray(100) { if (it < 30) 0xff303030.toInt() else 0 }))
    }

    @Test fun evenOneColoredBadgePixelProtectsTheCompleteArtwork() {
        val glyph = IntArray(100) { if (it < 30) -1 else 0 }
        glyph[0] = 0xfffb7299.toInt()
        assertFalse(BilibiliVisualPolicy.isLightGlyph(glyph))
        assertEquals(0xfffb7299.toInt(), BilibiliVisualPolicy.topBarText(0xfffb7299.toInt(), false))
    }

    @Test fun avatarSkinAndBadgeResourcesAreExcluded() {
        for (name in listOf("top_avatar", "header_avatar_frame", "skin", "top_propaganda_background", "unread_badge", "game_logo", "cover")) {
            assertTrue(name, BilibiliVisualPolicy.protectsImage(name))
        }
        for (name in listOf("iv_search", "top_msg_container", "top_entry_icon", "iv_scan", "iv_download")) {
            assertFalse(name, BilibiliVisualPolicy.protectsImage(name))
        }
    }

    @Test fun sizeGateUsesDensityAndDoesNotIncludeWholeRowBackgrounds() {
        assertTrue(BilibiliVisualPolicy.isIconSize(96f, 96f, 3f))
        assertFalse(BilibiliVisualPolicy.isIconSize(960f, 144f, 3f))
        assertFalse(BilibiliVisualPolicy.isIconSize(0f, 96f, 3f))
        assertFalse(BilibiliVisualPolicy.isIconSize(96f, 96f, 0f))
    }

    @Test fun slimHorizontalIndicatorBarGateAndLightDarkContrast() {
        assertTrue(BilibiliVisualPolicy.isSlimHorizontalBar(60f, 9f, 3f))
        assertFalse(BilibiliVisualPolicy.isSlimHorizontalBar(36f, 36f, 3f))
        assertFalse(BilibiliVisualPolicy.isSlimHorizontalBar(240f, 132f, 3f))
        assertFalse(BilibiliVisualPolicy.isSlimHorizontalBar(900f, 3f, 3f))

        assertEquals(BilibiliVisualPolicy.LIGHT_FOREGROUND, BilibiliVisualPolicy.topBarText(-1, false))
        assertEquals(BilibiliVisualPolicy.DARK_FOREGROUND, BilibiliVisualPolicy.topBarText(0xff2d2e32.toInt(), true))
        assertEquals(0xfffb7299.toInt(), BilibiliVisualPolicy.topBarText(0xfffb7299.toInt(), false))
        assertEquals(0xfffb7299.toInt(), BilibiliVisualPolicy.topBarText(0xfffb7299.toInt(), true))
    }
}
