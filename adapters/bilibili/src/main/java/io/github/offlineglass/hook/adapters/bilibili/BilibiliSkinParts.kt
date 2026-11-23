package io.github.offlineglass.hook.adapters.bilibili

/**
 * Per-part switches for a locally applied Bilibili theme.
 *
 * Kept free of Android types so the encoding, the asset mapping and the
 * default-on upgrade path can be verified in plain JVM tests.
 */
internal object BilibiliSkinParts {
    const val HEADER = "header"
    const val NAVIGATION = "navigation"
    const val MINE_STATIC = "mine_static"
    const val MINE_VIDEO = "mine_video"
    const val REFRESH = "refresh"
    const val PLAYER = "player"

    val ORDER = listOf(HEADER, NAVIGATION, MINE_STATIC, MINE_VIDEO, REFRESH, PLAYER)

    val LABELS = mapOf(
        HEADER to "顶图 / 搜索页顶栏",
        NAVIGATION to "底栏背景与图标",
        MINE_STATIC to "空间静态背景",
        MINE_VIDEO to "空间动态背景",
        REFRESH to "下拉刷新动图",
        PLAYER to "播放器进度条图标",
    )

    private val ASSET_PARTS = mapOf(
        BilibiliThemeExtras.MINE_VIDEO to MINE_VIDEO,
        BilibiliThemeExtras.MINE_BG to MINE_STATIC,
        BilibiliThemeExtras.MINE_SQUARED to MINE_STATIC,
        BilibiliThemeExtras.LOADING to REFRESH,
        BilibiliThemeExtras.LOADING_FRAME to REFRESH,
        BilibiliThemeExtras.PLAY_LEFT to PLAYER,
        BilibiliThemeExtras.PLAY_MIDDLE to PLAYER,
        BilibiliThemeExtras.PLAY_RIGHT to PLAYER,
        BilibiliThemeExtras.PLAY_PREVIEW to PLAYER,
        BilibiliThemeExtras.PLAY_DRAG_ICON to PLAYER,
        BilibiliThemeExtras.PLAY_ICON to PLAYER,
    )

    fun partFor(asset: String): String? =
        if (asset in BilibiliThemeExtras.ANIMATED_TAB_ICONS) NAVIGATION else ASSET_PARTS[asset]

    fun all(): Set<String> = ORDER.toSet()

    /**
     * A missing / blank file means every part is on, so a fresh install and
     * skins downloaded before switches existed keep their old behaviour.
     * Unknown keys are ignored and any future part added to [ORDER] defaults on.
     */
    fun decode(text: String?): Set<String> {
        if (text.isNullOrBlank()) return all()
        val disabled = text.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { entry ->
                val pieces = entry.split('=', limit = 2)
                val key = pieces.getOrNull(0)?.trim().orEmpty()
                val value = pieces.getOrNull(1)?.trim().orEmpty()
                key.takeIf { it in ORDER && value == "0" }
            }.toSet()
        return ORDER.filterNot { it in disabled }.toSet()
    }

    fun encode(enabled: Set<String>): String =
        ORDER.joinToString(",") { "$it=${if (it in enabled) 1 else 0}" }

    /** Unknown parts are never gated, so a bad config cannot blank the whole skin. */
    fun enabled(state: Set<String>, part: String): Boolean = part !in ORDER || part in state
}
