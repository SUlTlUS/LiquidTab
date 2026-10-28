package io.github.offlineglass.hook.adapters.netease

import com.lladlam.melox.ui.AppTab
import org.junit.Assert.*
import org.junit.Test

class NeteaseNavigationTabsTest {
    @Test fun allOptionalVisibilityCombinationsPreserveNativeTargets() {
        for (search in listOf(false, true)) for (notes in listOf(false, true)) {
            val codes = buildList {
                add("home" to "首页")
                add("follow" to "关注")
                if (notes) add("social" to "笔记")
                add("mine" to "我的")
                if (search) add("search" to "搜索")
            }
            val mapped = mapNeteaseTabs(codes.mapIndexed { index, (code, title) -> NeteaseNativeTab(index, code, title) })
            assertEquals(search, mapped.any { it.slot == AppTab.Search })
            assertEquals(notes, mapped.any { it.slot == AppTab.Podcasts })
            assertEquals(codes.indexOfFirst { it.first == "mine" }, mapped.first { it.slot == AppTab.Library }.native.index)
            assertEquals(codes.map { it.first }, mapped.map { it.native.code })
            assertEquals(mapped.size, mapped.map { it.slot }.distinct().size)
        }
    }

    @Test fun reorderedSearchUsesNativeIndexInsteadOfPrimaryPosition() {
        val tabs = mapNeteaseTabs(listOf(
            NeteaseNativeTab(0, "search", "搜索"),
            NeteaseNativeTab(1, "mine", "我的"),
            NeteaseNativeTab(3, "home", "首页"),
        ))
        assertEquals(0, tabs.first { it.slot == AppTab.Search }.native.index)
        assertEquals(listOf(AppTab.Library, AppTab.Home), tabs.filter { it.slot != AppTab.Search }.map { it.slot })
        assertEquals(3, tabs.first { it.slot == AppTab.Home }.native.index)
    }

    @Test fun unknownCodesDoNotTakeSlotsReservedByKnownTabs() {
        val mapped = mapNeteaseTabs(listOf(NeteaseNativeTab(0, "experiment", "新栏目"), NeteaseNativeTab(1, "mine", "我的")))
        assertNotEquals(AppTab.Library, mapped[0].slot)
        assertEquals(AppTab.Library, mapped[1].slot)
    }
}
