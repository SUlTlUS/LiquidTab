package io.github.offlineglass.config

/** A complete tab-bar standard, independent of manager controls and top glass. */
enum class BottomBarStyle(val value: Int, val title: String) {
    IOS26(26, "iOS 26"),
    IOS27(27, "iOS 27");

    companion object {
        fun fromValue(value: Int): BottomBarStyle = entries.firstOrNull { it.value == value }
            ?: IOS27

        /** New values win; an existing highlight choice becomes the matching complete style. */
        fun read(default: BottomBarStyle = IOS27, readInt: (String, Int) -> Int): BottomBarStyle = fromValue(
            readInt(ConfigContract.KEY_BOTTOM_BAR_STYLE,
                readInt(ConfigContract.KEY_LEGACY_BOTTOM_BAR_HIGHLIGHT_STYLE, default.value)),
        )
    }
}
