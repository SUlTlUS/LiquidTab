package io.github.offlineglass.config

enum class BottomBarStyle(val value: Int) {
    IOS26(0),
    IOS27(1),
}

data class GlassConfig(
    val enabled: Boolean = true,
    val themeMode: Int = THEME_SYSTEM,
    val bottomBarStyle: BottomBarStyle = BottomBarStyle.IOS27,
    val liquidGlassEnabled: Boolean = true,
    val customAccentEnabled: Boolean = false,
    val customAccentColor: Int = DEFAULT_ACCENT,
) {
    companion object {
        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
        const val DEFAULT_ACCENT = 0xFF3C8CF0.toInt()
    }
}
