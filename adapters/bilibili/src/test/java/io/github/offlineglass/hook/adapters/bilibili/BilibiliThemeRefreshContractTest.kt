package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliThemeRefreshContractTest {
    @Test fun officialClassesAndBroadcastActionAreStable() {
        assertEquals("com.bilibili.lib.ui.garb.GarbManager", BilibiliThemeRefreshContract.GARB_MANAGER)
        assertEquals("tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout",
            BilibiliThemeRefreshContract.SWIPE_REFRESH_LAYOUT)
        assertEquals("tv.danmaku.bili.ui.garb.r", BilibiliThemeRefreshContract.GARB_BROADCAST)
        assertEquals("tv.danmaku.bili.garb.LOAD_EQUIP_CHANGE",
            BilibiliThemeRefreshContract.loadEquipAction("tv.danmaku.bili"))
    }

    @Test fun animatedWebpWinsOverTheStillFrame() {
        val animated = "file:///data/loading"
        val still = "file:///data/loading_frame"
        assertEquals(animated, BilibiliThemeRefreshContract.preferredAsset(animated, still))
        assertEquals(still, BilibiliThemeRefreshContract.preferredAsset(null, still))
        assertEquals(still, BilibiliThemeRefreshContract.preferredAsset("  ", still))
        assertNull(BilibiliThemeRefreshContract.preferredAsset("", null))
    }

    @Test fun equipStyleFallsBackWhenTheReflectedFieldIsMissing() {
        assertEquals(2, BilibiliThemeRefreshContract.equipStyle(2))
        assertEquals(1, BilibiliThemeRefreshContract.equipStyle(0))
        assertEquals(1, BilibiliThemeRefreshContract.equipStyle(null))
    }

    @Test fun clearingTheSkinRestoresTheDefaultCircle() {
        assertEquals(2, BilibiliThemeRefreshContract.styleFor(hasAsset = true, equip = 2))
        assertEquals(0, BilibiliThemeRefreshContract.styleFor(hasAsset = false, equip = 2))
        assertEquals(BilibiliThemeRefreshContract.DEFAULT_STYLE,
            BilibiliThemeRefreshContract.styleFor(false, 2))
    }

    @Test fun fileUriIsTurnedBackIntoAnAbsolutePath() {
        assertEquals("/data/user/0/tv.danmaku.bili/no_backup/loading",
            BilibiliThemeRefreshContract.localPath(
                "file:///data/user/0/tv.danmaku.bili/no_backup/loading"))
        assertEquals("/tmp/x.webp", BilibiliThemeRefreshContract.localPath("/tmp/x.webp"))
    }

    @Test fun receiverClassNameMatchesTheJavaInnerClass() {
        assertEquals("tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout\$a",
            BilibiliThemeRefreshContract.EQUIP_RECEIVER)
    }

    @Test fun onlyTheSearchPageOffsetsTheRefreshIndicator() {
        assertEquals(120f, BilibiliThemeRefreshContract.searchIndicatorOffset(120, true))
        assertEquals(0f, BilibiliThemeRefreshContract.searchIndicatorOffset(120, false))
        assertEquals(0f, BilibiliThemeRefreshContract.searchIndicatorOffset(0, true))
        assertEquals(0f, BilibiliThemeRefreshContract.searchIndicatorOffset(-10, true))
    }

    @Test fun internalSkinActionIsScopedToTheModule() {
        assertEquals("io.github.offlineglass.liquidtab.SKIN_CHANGED",
            BilibiliThemeRefreshContract.INTERNAL_SKIN_ACTION)
        assertEquals("com.example.garb.LOAD_EQUIP_CHANGE",
            BilibiliThemeRefreshContract.loadEquipAction("com.example"))
    }
}
