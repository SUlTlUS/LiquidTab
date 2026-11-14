package io.github.offlineglass.hook.adapters.bilibili

/**
 * Pure-JVM contract for Bilibili's own "load equip" refresh channel (9.17).
 *
 * `SwipeRefreshLayout.i()` reads `GarbManager.getLoadEquipFile()`, converts the
 * returned file with `Uri.fromFile()` and hands it to
 * `swiperefresh/b.setCustomImageStyle()`, which loads it through BiliImageLoader
 * with `enableAutoPlayAnimation(true)`. Supplying our local file at that single
 * getter is therefore enough for the host to decode, play and stop the themed
 * animation itself -- no View tree scanning and no decoder in this module.
 */
internal object BilibiliThemeRefreshContract {
    const val GARB_MANAGER = "com.bilibili.lib.ui.garb.GarbManager"
    const val SWIPE_REFRESH_LAYOUT = "tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout"
    const val EQUIP_RECEIVER = "tv.danmaku.bili.widget.swiperefresh.SwipeRefreshLayout\$a"
    const val GARB_BROADCAST = "tv.danmaku.bili.ui.garb.r"
    const val LOAD_EQUIP_ACTION_SUFFIX = ".garb.LOAD_EQUIP_CHANGE"

    /** Module-internal signal: the theme page and the hooks may live in different class loaders. */
    const val INTERNAL_SKIN_ACTION = "io.github.offlineglass.liquidtab.SKIN_CHANGED"
    const val DEFAULT_STYLE = 0
    const val FALLBACK_EQUIP_STYLE = 1

    /** Explicit broadcast registered by SwipeRefreshLayout in onAttachedToWindow. */
    fun loadEquipAction(packageName: String): String = packageName + LOAD_EQUIP_ACTION_SUFFIX

    /** Animated webp is preferred; the still frame keeps old themes visible. */
    fun preferredAsset(animated: String?, still: String?): String? =
        animated?.takeIf(String::isNotBlank) ?: still?.takeIf(String::isNotBlank)

    /** The host's EQUIP constant is nonzero; a missing field still maps to 1. */
    fun equipStyle(reflected: Int?): Int =
        reflected?.takeIf { it != DEFAULT_STYLE } ?: FALLBACK_EQUIP_STYLE

    /**
     * Style written into the layout before its i() runs. Restoring the default
     * theme must put it back to DEFAULT so i() rebuilds the stock circle.
     */
    fun styleFor(hasAsset: Boolean, equip: Int): Int = if (hasAsset) equip else DEFAULT_STYLE

    fun localPath(uri: String): String = uri.removePrefix("file://")

    /** Only the search page pushes the indicator below its glass header band. */
    fun searchIndicatorOffset(insetPx: Int, isSearchPage: Boolean): Float =
        if (isSearchPage && insetPx > 0) insetPx.toFloat() else 0f
}
