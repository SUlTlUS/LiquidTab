package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliSkinIconsTest {
    private val keys = listOf(
        "tail_bg", "tail_icon_channel", BilibiliSkinIcons.DYNAMIC,
        "tail_icon_selected_channel", BilibiliSkinIcons.DYNAMIC_SELECTED,
        BilibiliSkinIcons.PUBLISH, BilibiliSkinIcons.PUBLISH_SELECTED,
    )

    @Test fun preservesSeparatePublishAndDynamicAssets() {
        val urls = BilibiliSkinIcons.urls(keys, mapOf(
            "tail_bg" to "https://i0.hdslb.com/bfs/garb/tail.png",
            "tail_icon_channel" to "https://i0.hdslb.com/bfs/garb/channel.png",
            BilibiliSkinIcons.DYNAMIC to "https://i0.hdslb.com/bfs/garb/channel.png",
            "tail_icon_selected_channel" to "https://i0.hdslb.com/bfs/garb/channel-on.png",
            BilibiliSkinIcons.DYNAMIC_SELECTED to "https://i0.hdslb.com/bfs/garb/channel-on.png",
            BilibiliSkinIcons.PUBLISH to "https://i0.hdslb.com/bfs/garb/publish.png",
            BilibiliSkinIcons.PUBLISH_SELECTED to "https://i0.hdslb.com/bfs/garb/publish-on.png",
        ))
        assertEquals("https://i0.hdslb.com/bfs/garb/channel.png", urls[BilibiliSkinIcons.DYNAMIC])
        assertEquals("https://i0.hdslb.com/bfs/garb/channel-on.png", urls[BilibiliSkinIcons.DYNAMIC_SELECTED])
        assertEquals("https://i0.hdslb.com/bfs/garb/channel.png", urls["tail_icon_channel"])
        assertEquals("https://i0.hdslb.com/bfs/garb/channel-on.png", urls["tail_icon_selected_channel"])
        assertEquals("https://i0.hdslb.com/bfs/garb/publish.png", urls[BilibiliSkinIcons.PUBLISH])
        assertEquals("https://i0.hdslb.com/bfs/garb/publish-on.png", urls[BilibiliSkinIcons.PUBLISH_SELECTED])
    }

    @Test fun missingPublishArtworkPreservesOfficialDynamicUrls() {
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

    @Test fun enlargedIconsKeepFullSizeAndShiftInwardBeforeOverflowing() {
        val shifted = BilibiliSkinIcons.positionEnlargedBounds(
            desiredWidth = 48f,
            desiredHeight = 48f,
            centerX = 40f,
            centerY = 18f,
            targetWidth = 80f,
            targetHeight = 56f,
        )
        assertEquals(48f, shifted.right - shifted.left, 0.01f)
        assertEquals(48f, shifted.bottom - shifted.top, 0.01f)
        assertEquals(0f, shifted.top, 0.01f)
        assertEquals(48f, shifted.bottom, 0.01f)

        val aboveDefault = BilibiliSkinIcons.positionEnlargedBounds(
            desiredWidth = 96f,
            desiredHeight = 72f,
            centerX = 40f,
            centerY = 18f,
            targetWidth = 80f,
            targetHeight = 56f,
        )
        assertEquals(96f, aboveDefault.right - aboveDefault.left, 0.01f)
        assertEquals(72f, aboveDefault.bottom - aboveDefault.top, 0.01f)
        assertEquals(-8f, aboveDefault.left, 0.01f)
        assertEquals(-8f, aboveDefault.top, 0.01f)

        val defaultAnchor = BilibiliSkinIcons.positionEnlargedBounds(
            desiredWidth = 28f,
            desiredHeight = 28f,
            centerX = 40f,
            centerY = 20f,
            targetWidth = 80f,
            targetHeight = 56f,
        )
        assertEquals(6f, defaultAnchor.top, 0.01f)
        assertEquals(34f, defaultAnchor.bottom, 0.01f)
    }
}
