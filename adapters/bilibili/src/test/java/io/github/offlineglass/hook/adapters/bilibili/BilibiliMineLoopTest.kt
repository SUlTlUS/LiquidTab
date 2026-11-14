package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun theWatcherSeeksOnlyInsideTheTailWindowOfARealClip() {
        assertTrue(BilibiliMineLoopContract.shouldEarlySeek(9850L, 10000L))
        assertTrue(BilibiliMineLoopContract.shouldEarlySeek(9999L, 10000L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(9849L, 10000L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(0L, 10000L))
    }

    @Test fun tooShortOrUnknownClipsAreLeftToTheHostLoop() {
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(500L, 600L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(450L, 500L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(0L, 0L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(-1L, 10000L))
    }

    @Test fun unknownTelemetryNeverTriggersASeek() {
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(-1L, -1L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(9850L, -1L))
        assertFalse(BilibiliMineLoopContract.shouldEarlySeek(-1L, 10000L))
    }
}
