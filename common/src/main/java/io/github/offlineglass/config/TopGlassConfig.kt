package io.github.offlineglass.config

/** Top-bar selection; obsolete custom optical values are deliberately no longer read. */
data class TopGlassConfig(val style: TopBarStyle = TopBarStyle.IOS26) {
    val blurRadius: Float get() = 2f
    val interactive: Boolean get() = true
    val shadowRadius: Float get() = if (style == TopBarStyle.IOS26) 24f else 0f
    fun normalized() = this
    fun write(int: (String, Int) -> Unit) = int(KEY_STYLE, style.value)
    companion object {
        const val KEY_STYLE = "top_bar_style"
        fun read(int: (String, Int) -> Int) = TopGlassConfig(TopBarStyle.fromValue(int(KEY_STYLE, 26)))
    }
}

enum class TopBarStyle(val value: Int, val title: String) {
    IOS26(26, "iOS 26"), IOS27(27, "iOS 27");
    companion object {
        fun fromValue(value: Int) = entries.firstOrNull { it.value == value } ?: IOS26
    }
}
