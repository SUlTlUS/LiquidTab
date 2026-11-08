package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.*
import org.junit.Test

class BilibiliPlaybackAdContractTest {
    @Test fun acceptsOnlyDedicatedUnderPlayerSlots() {
        assertTrue(BilibiliPlaybackAdContract.isContainer("underplayer_container"))
        assertTrue(BilibiliPlaybackAdContract.isLayout("bili_ad_under_player_container_view"))
        assertTrue(BilibiliPlaybackAdContract.isLayout("bili_ad_videodetail_underplayer_banner"))
        for (name in listOf("ad_container", "comment_ad_container", "content_container", "pager", "tabs", "广告")) {
            assertFalse(BilibiliPlaybackAdContract.isContainer(name))
            assertFalse(BilibiliPlaybackAdContract.isLayout(name))
        }
        assertFalse(BilibiliPlaybackAdContract.isLayout("bili_ad_video_detail_relate_card_4"))
    }

    @Test fun scopesRemovalToNativePlaybackActivities() {
        assertTrue(BilibiliPlaybackAdContract.isActivity("com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"))
        assertTrue(BilibiliPlaybackAdContract.isActivity("com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity"))
        assertFalse(BilibiliPlaybackAdContract.isActivity("tv.danmaku.bili.MainActivityV2"))
        assertFalse(BilibiliPlaybackAdContract.isActivity("com.example.UnitedBizDetailsActivity"))
    }
}
