package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliThemeExtrasTest {
    @Test fun collectionComponentFieldsAreMappedToLocalAssetKeys() {
        val urls = BilibiliThemeExtras.urls(mapOf(
            "package_url" to "https://i0.hdslb.com/bfs/garb/zip/a.zip",
            "head_myself_mp4_bg" to "upos://panguxcodeboss/x.mp4",
            "head_myself_bg" to "https://i0.hdslb.com/mine.jpg",
            "loading_url" to "https://i0.hdslb.com/bfs/baselabs/op/loading",
            "loading_frame_url" to "https://i0.hdslb.com/bfs/baselabs/op/frame",
            "drag_left_png" to "https://i0.hdslb.com/left.png",
            "middle_png" to "https://i0.hdslb.com/middle.png",
            "drag_right_png" to "https://i0.hdslb.com/right.png",
            "static_icon_image" to "https://i0.hdslb.com/preview.png",
        ))
        assertEquals("https://i0.hdslb.com/bfs/garb/zip/a.zip", urls[BilibiliThemeExtras.PACKAGE])
        assertEquals("https://i0.hdslb.com/mine.jpg", urls[BilibiliThemeExtras.MINE_BG])
        assertEquals("https://i0.hdslb.com/bfs/baselabs/op/loading", urls[BilibiliThemeExtras.LOADING])
        assertEquals("https://i0.hdslb.com/middle.png", urls[BilibiliThemeExtras.PLAY_MIDDLE])
        assertFalse(urls.containsKey("head_myself_mp4_bg"))
        assertEquals(8, urls.size)
    }

    @Test fun blankValuesAreSkipped() {
        val urls = BilibiliThemeExtras.urls(mapOf(
            "head_myself_bg" to "  ", "loading_url" to "", "middle_png" to " https://x.png "))
        assertEquals("https://x.png", urls[BilibiliThemeExtras.PLAY_MIDDLE])
        assertEquals(1, urls.size)
    }

    @Test fun mergeKeepsTheFirstNonBlankComponentValue() {
        val merged = BilibiliThemeExtras.merge(listOf(
            mapOf(BilibiliThemeExtras.LOADING to "https://a/loading", BilibiliThemeExtras.PACKAGE to "https://a.zip"),
            mapOf(BilibiliThemeExtras.LOADING to "https://b/loading", BilibiliThemeExtras.PLAY_MIDDLE to "https://b/mid"),
        ))
        assertEquals("https://a/loading", merged[BilibiliThemeExtras.LOADING])
        assertEquals("https://a.zip", merged[BilibiliThemeExtras.PACKAGE])
        assertEquals("https://b/mid", merged[BilibiliThemeExtras.PLAY_MIDDLE])
    }

    @Test fun mineVideoLoopFollowsThePlayModeField() {
        assertTrue(BilibiliThemeExtras.mineLoop(mapOf("head_myself_mp4_play" to " loop ")))
        assertFalse(BilibiliThemeExtras.mineLoop(mapOf("head_myself_mp4_play" to "once")))
        assertFalse(BilibiliThemeExtras.mineLoop(emptyMap()))
    }

    @Test fun onlyKnownPackageEntriesAreExtractedAndPathsAreIgnored() {
        assertEquals(BilibiliThemeExtras.MINE_VIDEO,
            BilibiliThemeExtras.assetForZipEntry("head_myself_mp4_bg.mp4"))
        assertEquals(BilibiliThemeExtras.MINE_VIDEO,
            BilibiliThemeExtras.assetForZipEntry("../../evil/HEAD_MYSELF_MP4_BG.MP4"))
        assertEquals(BilibiliThemeExtras.MINE_BG,
            BilibiliThemeExtras.assetForZipEntry("head_myself_bg.jpg"))
        assertEquals(BilibiliThemeExtras.MINE_SQUARED,
            BilibiliThemeExtras.assetForZipEntry("nested/head_myself_squared_bg.png"))
        assertNull(BilibiliThemeExtras.assetForZipEntry("tail_bg.png"))
        assertNull(BilibiliThemeExtras.assetForZipEntry("head_myself_mp4_bg.exe"))
    }
}
