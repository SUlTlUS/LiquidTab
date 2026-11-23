package io.github.offlineglass.hook.adapters.bilibili

/** Pure JVM policy for configuring steady native looping on the injected mine-page clip. */
internal object BilibiliMineLoopContract {
    const val IJK_PLAYER = "tv.danmaku.ijk.media.player.IjkMediaPlayer"
    const val EXTRAS_DIR_MARK = "/liquidtab-bilibili-extras/"
    const val MINE_VIDEO_ASSET = "mine_video"
    const val PREVIEW_TAG_OPTION = "liquidtab-preview"
    const val OPT_CATEGORY_PLAYER = 4

    val STEADY_PLAYER_OPTIONS: Map<String, Long> = mapOf(
        "packet-buffering" to 0L,
        "framedrop" to 0L,
        "sync-av-start" to 0L,
    )

    /** Only match clips injected by BilibiliSkinExtrasStore. */
    fun isMineVideoSource(source: String?): Boolean {
        if (source.isNullOrBlank()) return false
        val path = source.removePrefix("file://")
        return path.contains(EXTRAS_DIR_MARK) && path.endsWith("/$MINE_VIDEO_ASSET")
    }

    fun isStaleMineSource(activeSource: String?, currentUri: String?): Boolean {
        if (!isMineVideoSource(activeSource)) return false
        if (currentUri.isNullOrBlank()) return true
        return activeSource!!.removePrefix("file://") != currentUri.removePrefix("file://")
    }

    fun overridePlayerOption(category: Int, name: String?, forceLoop: Boolean): Long? {
        if (category != OPT_CATEGORY_PLAYER || name == null) return null
        if (name == "loop") return if (forceLoop) 0L else null
        return STEADY_PLAYER_OPTIONS[name]
    }
}
