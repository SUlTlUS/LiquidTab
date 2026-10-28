package io.github.offlineglass.hook.adapters.netease

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeteaseHomeCategoriesTest {
    @Test fun hidesImageOnlyAndNamedCampaignSlots() {
        assertEquals(listOf(true, true, true, false, false, true, true),
            NeteaseHomeCategories.visibleSlots(listOf("心动", "推荐", "音乐", null, "会员双11", "播客", "听书")))
    }

    @Test fun followsLabelsAfterNativeReordering() {
        assertEquals(listOf(false, true, true, false, true),
            NeteaseHomeCategories.visibleSlots(listOf("活动", " 听书 ", "推荐", "", "音乐")))
    }

    @Test fun waitsForNativeLabels() {
        assertNull(NeteaseHomeCategories.visibleSlots(listOf(null, "", null)))
    }
}
