package io.github.offlineglass.hook.adapters.bilibili

/** Pure JVM policy for seeking the injected mine-page clip back before EOF. */
internal object BilibiliMineLoopContract {
    const val IJK_PLAYER = "tv.danmaku.ijk.media.player.IjkMediaPlayer"
    const val EXTRAS_DIR_MARK = "/liquidtab-bilibili-extras/"
    const val MINE_VIDEO_ASSET = "mine_video"

    const val EARLY_SEEK_MS = 150L
    const val MIN_DURATION_MS = 600L
    const val POLL_MS = 50L
    const val IDLE_POLL_MS = 250L
    const val MAX_FAILURES = 200

    /** Only match clips injected by BilibiliSkinExtrasStore. */
    fun isMineVideoSource(source: String?): Boolean {
        if (source.isNullOrBlank()) return false
        val path = source.removePrefix("file://")
        return path.contains(EXTRAS_DIR_MARK) && path.endsWith("/$MINE_VIDEO_ASSET")
    }

    fun shouldEarlySeek(positionMs: Long, durationMs: Long): Boolean =
        positionMs >= 0L && durationMs > MIN_DURATION_MS &&
            positionMs >= durationMs - EARLY_SEEK_MS
}
