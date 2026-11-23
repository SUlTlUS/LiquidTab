package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliMineLoopTest {
    private val injected =
        "file:///data/user/0/tv.danmaku.bili/no_backup/liquidtab-bilibili-extras/ab12cd34ef567890/mine_video"

    @Test fun injectedClipsAreRecognisedWithAndWithoutTheFileScheme() {
        assertTrue(BilibiliMineLoopContract.isMineVideoSource(injected))
        assertTrue(BilibiliMineLoopContract.isMineVideoSource(injected.removePrefix("file://")))
    }

    @Test fun otherSourcesAreLeftToTheHostRestartPath() {
        assertFalse(BilibiliMineLoopContract.isMineVideoSource(
            "https://upos.example.com/garb/mine.mp4"))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource(
            "file:///data/user/0/tv.danmaku.bili/no_backup/liquidtab-bilibili-extras/ab12/loading"))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource(
            "file:///data/user/0/tv.danmaku.bili/no_backup/liquidtab-bilibili-mine-static/ab12/head_bg"))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource("/sdcard/video.mp4"))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource("mine_video"))
    }

    @Test fun blankAndMissingSourcesNeverMatch() {
        assertFalse(BilibiliMineLoopContract.isMineVideoSource(null))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource(""))
        assertFalse(BilibiliMineLoopContract.isMineVideoSource("  "))
    }

    @Test fun hostContractNamesStayStable() {
        assertEquals("tv.danmaku.ijk.media.player.IjkMediaPlayer",
            BilibiliMineLoopContract.IJK_PLAYER)
        assertEquals("/liquidtab-bilibili-extras/", BilibiliMineLoopContract.EXTRAS_DIR_MARK)
        assertEquals("mine_video", BilibiliMineLoopContract.MINE_VIDEO_ASSET)
    }

    @Test fun steadyPlaybackOptionsApplyOnlyToPlayerCategory() {
        assertEquals(0L, BilibiliMineLoopContract.overridePlayerOption(4, "packet-buffering", forceLoop = true))
        assertEquals(0L, BilibiliMineLoopContract.overridePlayerOption(4, "framedrop", forceLoop = true))
        assertEquals(0L, BilibiliMineLoopContract.overridePlayerOption(4, "sync-av-start", forceLoop = true))
        assertEquals(0L, BilibiliMineLoopContract.overridePlayerOption(4, "loop", forceLoop = true))
        assertNull(BilibiliMineLoopContract.overridePlayerOption(4, "loop", forceLoop = false))
        assertNull(BilibiliMineLoopContract.overridePlayerOption(1, "packet-buffering", forceLoop = true))
        assertNull(BilibiliMineLoopContract.overridePlayerOption(4, "mediacodec", forceLoop = true))
    }

    @Test fun detectsStaleMineVideoSourcesAcrossSchemeAndThemeSwitches() {
        val other =
            "file:///data/user/0/tv.danmaku.bili/no_backup/liquidtab-bilibili-extras/9999999999999999/mine_video"
        assertFalse(BilibiliMineLoopContract.isStaleMineSource(injected, injected))
        assertFalse(BilibiliMineLoopContract.isStaleMineSource(injected.removePrefix("file://"), injected))
        assertTrue(BilibiliMineLoopContract.isStaleMineSource(injected, other))
        assertTrue(BilibiliMineLoopContract.isStaleMineSource(injected, null))
        assertFalse(BilibiliMineLoopContract.isStaleMineSource("https://upos.example.com/garb/mine.mp4", other))
    }
}
