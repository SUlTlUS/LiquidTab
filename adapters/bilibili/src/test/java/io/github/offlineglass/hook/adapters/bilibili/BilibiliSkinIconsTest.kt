package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliSkinIconsTest {
    private val keys = listOf(
        "tail_bg", "tail_icon_channel", BilibiliSkinIcons.DYNAMIC,
        "tail_icon_selected_channel", BilibiliSkinIcons.DYNAMIC_SELECTED,
    )

    @Test fun publishArtworkReplacesDuplicatedDynamicIcons() {
        val urls = BilibiliSkinIcons.urls(keys, mapOf(
            "tail_bg" to "https://i0.hdslb.com/bfs/garb/tail.png",
            "tail_icon_channel" to "https://i0.hdslb.com/bfs/garb/channel.png",
            BilibiliSkinIcons.DYNAMIC to "https://i0.hdslb.com/bfs/garb/channel.png",
            "tail_icon_selected_channel" to "https://i0.hdslb.com/bfs/garb/channel-on.png",
            BilibiliSkinIcons.DYNAMIC_SELECTED to "https://i0.hdslb.com/bfs/garb/channel-on.png",
            BilibiliSkinIcons.PUBLISH to "https://i0.hdslb.com/bfs/garb/publish.png",
            BilibiliSkinIcons.PUBLISH_SELECTED to "https://i0.hdslb.com/bfs/garb/publish-on.png",
        ))
        assertEquals("https://i0.hdslb.com/bfs/garb/publish.png", urls[BilibiliSkinIcons.DYNAMIC])
        assertEquals("https://i0.hdslb.com/bfs/garb/publish-on.png", urls[BilibiliSkinIcons.DYNAMIC_SELECTED])
        assertEquals("https://i0.hdslb.com/bfs/garb/channel.png", urls["tail_icon_channel"])
        assertEquals("https://i0.hdslb.com/bfs/garb/channel-on.png", urls["tail_icon_selected_channel"])
        assertFalse(urls.containsKey(BilibiliSkinIcons.PUBLISH))
    }

    @Test fun missingPublishArtworkFallsBackToOfficialDynamicUrls() {
        val urls = BilibiliSkinIcons.urls(keys, mapOf(
            BilibiliSkinIcons.DYNAMIC to "https://i0.hdslb.com/bfs/garb/dynamic.png",
            BilibiliSkinIcons.DYNAMIC_SELECTED to "https://i0.hdslb.com/bfs/garb/dynamic-on.png",
        ))
        assertEquals("https://i0.hdslb.com/bfs/garb/dynamic.png", urls[BilibiliSkinIcons.DYNAMIC])
        assertEquals("https://i0.hdslb.com/bfs/garb/dynamic-on.png", urls[BilibiliSkinIcons.DYNAMIC_SELECTED])
        assertEquals(2, urls.size)
    }

    @Test fun blankPublishValuesAreIgnoredAndBlankAssetsAreSkipped() {
        val urls = BilibiliSkinIcons.urls(keys, mapOf(
            "tail_bg" to "  ",
            BilibiliSkinIcons.DYNAMIC to " https://i0.hdslb.com/bfs/garb/dynamic.png ",
            BilibiliSkinIcons.PUBLISH to "   ",
            BilibiliSkinIcons.PUBLISH_SELECTED to "",
        ))
        assertEquals("https://i0.hdslb.com/bfs/garb/dynamic.png", urls[BilibiliSkinIcons.DYNAMIC])
        assertFalse(urls.containsKey("tail_bg"))
        assertFalse(urls.containsKey(BilibiliSkinIcons.DYNAMIC_SELECTED))
        assertEquals(1, urls.size)
    }

    @Test fun followingTabUsesChannelArtworkNotPublishArtwork() {
        assertEquals("channel", BilibiliSkinIcons.tab("动态"))
        assertEquals("channel", BilibiliSkinIcons.tab("关注"))
        assertEquals("channel", BilibiliSkinIcons.tab("分区"))
        assertEquals("channel", BilibiliSkinIcons.tab("频道"))
        assertEquals("main", BilibiliSkinIcons.tab("首页"))
        assertEquals("shop", BilibiliSkinIcons.tab("会员购"))
        assertEquals("myself", BilibiliSkinIcons.tab("我的"))
        assertNull(BilibiliSkinIcons.tab("未知"))
        assertNull(BilibiliSkinIcons.tab(null))
    }
}
