package io.github.offlineglass.hook.adapters.bilibili

/**
 * Rules matching Bilibili's own HomeUserCenterFragment:
 *
 *  - eg(Garb) returns without starting ijkplayer when
 *    getHeadMineBgAnimatorPath() is null or empty.
 *  - the static header prefers getHeadMineSquaredBgPath() and falls back to
 *    getHeadMineBgPath(); the background View is hidden only when all three
 *    paths are non-null empty strings.
 *
 * Pure JVM so the "no clip -> static background" fallback can be unit tested.
 */
internal object BilibiliMineBackground {
    const val EMPTY_ANIMATOR = ""

    /** First usable static artwork: the matching mine image, its sibling, then the theme header. */
    fun staticPath(primary: String?, sibling: String?, header: String?): String? =
        listOf(primary, sibling, header).firstOrNull { !it.isNullOrBlank() }

    /**
     * `null` means do not touch the host value at all (no local skin applied,
     * so an official dynamic theme must keep working).
     * An empty string forces the host onto its static-background branch.
     */
    fun animatorPath(video: String?, hasLocalSkin: Boolean): String? =
        if (!hasLocalSkin) null else video?.takeIf(String::isNotBlank) ?: EMPTY_ANIMATOR
}
