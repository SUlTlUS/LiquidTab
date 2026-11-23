package io.github.offlineglass.hook.adapters.bilibili

/** Official Garb icon names and the corresponding LiquidTab projection geometry. */
internal object BilibiliSkinIcons {
    const val PUBLISH = "tail_icon_pub_btn_bg"
    const val PUBLISH_SELECTED = "tail_icon_selected_pub_btn_bg"
    const val DYNAMIC = "tail_icon_dynamic"
    const val DYNAMIC_SELECTED = "tail_icon_selected_dynamic"
    private val tabs = listOf("main", "channel", "dynamic", "shop", "myself")
    val normalIcons = tabs.map { "tail_icon_$it" }
    val selectedIcons = tabs.map { "tail_icon_selected_$it" }

    /** The channel and dynamic tabs share one official artwork. */
    fun tab(label: String?): String? = when (label?.trim()) {
        "首页" -> "main"
        "分区", "频道", "动态", "关注" -> "channel"
        "会员购" -> "shop"
        "我的" -> "myself"
        else -> null
    }

    data class IconBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * Position an enlarged icon at its requested size without capping or
     * clipping it back down to the default slot bounds. When an enlarged icon
     * would extend past the top edge of the slot surface, shift it inward into
     * the available bar height while preserving its scaled width and height.
     */
    fun positionEnlargedBounds(
        desiredWidth: Float,
        desiredHeight: Float,
        centerX: Float,
        centerY: Float,
        targetWidth: Float,
        targetHeight: Float,
    ): IconBounds {
        val safeW = desiredWidth.coerceAtLeast(1f)
        val safeH = desiredHeight.coerceAtLeast(1f)
        val safeTargetW = targetWidth.coerceAtLeast(1f)
        val safeTargetH = targetHeight.coerceAtLeast(1f)
        val adjustedCenterX = if (safeW <= safeTargetW) {
            centerX.coerceIn(safeW / 2f, safeTargetW - safeW / 2f)
        } else {
            safeTargetW / 2f
        }
        val adjustedCenterY = if (safeH <= safeTargetH) {
            centerY.coerceIn(safeH / 2f, safeTargetH - safeH / 2f)
        } else {
            safeTargetH / 2f
        }
        val left = adjustedCenterX - safeW / 2f
        val top = adjustedCenterY - safeH / 2f
        return IconBounds(left, top, left + safeW, top + safeH)
    }

    fun urls(keys: Iterable<String>, properties: Map<String, String>): Map<String, String> {
        return keys.mapNotNull { key ->
            val address = properties[key].orEmpty().trim()
            address.takeIf(String::isNotBlank)?.let { key to address }
        }.toMap()
    }
}
