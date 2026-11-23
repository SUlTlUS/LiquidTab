package io.github.offlineglass.hook.adapters.bilibili

/**
 * Theme components beyond the bottom bar / header artwork. Their values are
 * opaque binaries (mp4, SVGA, lottie zip, png), not Bitmaps, so they are kept
 * out of [BilibiliLocalSkin.keys]. This object is free of Android types so the
 * mapping can be verified in plain JVM tests.
 */
internal object BilibiliThemeExtras {
    const val PACKAGE = "package"
    const val MINE_VIDEO = "mine_video"
    const val MINE_BG = "mine_bg"
    const val MINE_SQUARED = "mine_squared_bg"
    const val LOADING = "loading"
    const val LOADING_FRAME = "loading_frame"
    const val PLAY_LEFT = "play_left"
    const val PLAY_MIDDLE = "play_middle"
    const val PLAY_RIGHT = "play_right"
    const val PLAY_PREVIEW = "play_preview"
    const val PLAY_DRAG_ICON = "play_drag_icon"
    const val PLAY_ICON = "play_icon"
    val ANIMATED_TAB_ICONS = BilibiliSkinIcons.selectedIcons.map { "$it.svga" }.toSet()

    /** Everything except the package URL can be handed to the host as a file. */
    val ASSETS = setOf(MINE_VIDEO, MINE_BG, MINE_SQUARED, LOADING, LOADING_FRAME,
        PLAY_LEFT, PLAY_MIDDLE, PLAY_RIGHT, PLAY_PREVIEW, PLAY_DRAG_ICON, PLAY_ICON) + ANIMATED_TAB_ICONS

    private val DIRECT = mapOf(
        MINE_BG to "head_myself_bg",
        MINE_SQUARED to "head_myself_squared_bg",
        LOADING to "loading_url",
        LOADING_FRAME to "loading_frame_url",
        PLAY_LEFT to "drag_left_png",
        PLAY_MIDDLE to "middle_png",
        PLAY_RIGHT to "drag_right_png",
        PLAY_PREVIEW to "static_icon_image",
        PLAY_DRAG_ICON to "drag_icon",
        PLAY_ICON to "icon",
    )

    /** Collect the extra URLs from one benefit response's properties. */
    fun urls(properties: Map<String, String>): Map<String, String> = buildMap {
        properties["package_url"]?.trim()?.takeIf(String::isNotEmpty)?.let { put(PACKAGE, it) }
        DIRECT.forEach { (asset, field) ->
            properties[field]?.trim()?.takeIf(String::isNotEmpty)?.let { put(asset, it) }
        }
    }

    /** Merge several component responses; the first non-blank value wins. */
    fun merge(parts: Iterable<Map<String, String>>): Map<String, String> = buildMap {
        parts.forEach { part -> part.forEach { (key, value) -> putIfAbsent(key, value) } }
    }

    fun mineLoop(properties: Map<String, String>): Boolean =
        properties["head_myself_mp4_play"]?.trim()?.equals("loop", ignoreCase = true) == true

    /** Only known file names from the official package archive are extracted. */
    fun assetForZipEntry(name: String): String? {
        val base = name.substringAfterLast('/').lowercase()
        return when {
            base in ANIMATED_TAB_ICONS -> base
            base == "head_myself_mp4_bg.mp4" -> MINE_VIDEO
            base.startsWith("head_myself_bg.") -> MINE_BG
            base.startsWith("head_myself_squared_bg.") -> MINE_SQUARED
            else -> null
        }
    }
}
