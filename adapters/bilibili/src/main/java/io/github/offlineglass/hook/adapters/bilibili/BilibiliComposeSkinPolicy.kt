package io.github.offlineglass.hook.adapters.bilibili

/** Header paths passed to the host's GarbInfo fallback for a local skin. */
internal object BilibiliComposeSkinPolicy {
    fun fallbackPaths(
        composeScope: Boolean,
        headerEnabled: Boolean,
        localGarb: Boolean,
        head: String?,
        tab: String?,
    ): Pair<String, String>? {
        if (!composeScope || !headerEnabled || !localGarb) return null
        val headPath = head?.takeIf(String::isNotEmpty)
        val tabPath = tab?.takeIf(String::isNotEmpty)
        if (headPath == null && tabPath == null) return null
        return (headPath ?: tabPath.orEmpty()) to (tabPath ?: headPath.orEmpty())
    }
}
