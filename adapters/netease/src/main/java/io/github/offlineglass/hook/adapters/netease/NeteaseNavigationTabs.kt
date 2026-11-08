package io.github.offlineglass.hook.adapters.netease

import com.lladlam.melox.ui.AppTab

internal data class NeteaseNativeTab(val index: Int, val code: String, val title: String)
internal data class NeteaseMappedTab(val native: NeteaseNativeTab, val slot: AppTab)

/** Native tab identity survives optional entries and user ordering changes. */
internal fun mapNeteaseTabs(native: List<NeteaseNativeTab>, separateSearch: Boolean = false): List<NeteaseMappedTab> {
    fun preferred(item: NeteaseNativeTab) = semanticSlot(item)?.takeUnless { it == AppTab.Search && !separateSearch }
    val reserved = native.mapNotNull(::preferred).toSet()
    val used = HashSet<AppTab>()
    return native.map { item ->
        val preferred = preferred(item)
        val slot = preferred?.takeIf { it !in used } ?: AppTab.entries.first {
            it != AppTab.Search && it !in used && it !in reserved
        }
        used += slot
        NeteaseMappedTab(item, slot)
    }
}

private fun semanticSlot(tab: NeteaseNativeTab): AppTab? = when {
    tab.code == "search" -> AppTab.Search
    tab.code == "mine" || tab.title == "我的" -> AppTab.Library
    tab.code == "follow" || tab.title == "关注" -> AppTab.Explore
    tab.code in setOf("note", "social") || tab.title in setOf("笔记", "云村") -> AppTab.Podcasts
    tab.code in setOf("home", "discovery", "discover") || tab.title in setOf("首页", "推荐", "发现") -> AppTab.Home
    else -> null
}
