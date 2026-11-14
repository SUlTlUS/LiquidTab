package io.github.offlineglass.hook.adapters.bilibili

/**
 * Bilibili reuses the channel artwork for tail_icon_dynamic and
 * tail_icon_selected_dynamic. The center publish button is shipped separately as
 * tail_icon_pub_btn_bg, so resolve those two keys from the publish artwork while
 * keeping the exported asset names stable. The dynamic keys then belong to the
 * publish button only; regular following/dynamic tabs must use channel artwork.
 */
internal object BilibiliSkinIcons {
    const val PUBLISH = "tail_icon_pub_btn_bg"
    const val PUBLISH_SELECTED = "tail_icon_selected_pub_btn_bg"
    const val DYNAMIC = "tail_icon_dynamic"
    const val DYNAMIC_SELECTED = "tail_icon_selected_dynamic"

    /** The channel and dynamic tabs share one official artwork. */
    fun tab(label: String?): String? = when (label?.trim()) {
        "首页" -> "main"
        "分区", "频道", "动态", "关注" -> "channel"
        "会员购" -> "shop"
        "我的" -> "myself"
        else -> null
    }

    fun urls(keys: Iterable<String>, properties: Map<String, String>): Map<String, String> {
        val publish = properties[PUBLISH].orEmpty().trim()
        val publishSelected = properties[PUBLISH_SELECTED].orEmpty().trim()
        return keys.mapNotNull { key ->
            val address = when (key) {
                DYNAMIC -> publish.ifEmpty { properties[key].orEmpty() }
                DYNAMIC_SELECTED -> publishSelected.ifEmpty { properties[key].orEmpty() }
                else -> properties[key].orEmpty()
            }.trim()
            address.takeIf(String::isNotBlank)?.let { key to address }
        }.toMap()
    }
}
