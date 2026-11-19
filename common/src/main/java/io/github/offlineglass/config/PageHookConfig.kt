package io.github.offlineglass.config

/** Independent page effects; defaults preserve existing installations. */
data class PageHookConfig(
    val topBar: Boolean = true,
    val playback: Boolean = true,
    val search: Boolean = true,
    val favorites: Boolean = true,
) {
    fun write(boolean: (String, Boolean) -> Unit) {
        boolean(KEY_TOP_BAR, topBar)
        boolean(KEY_PLAYBACK, playback)
        boolean(KEY_SEARCH, search)
        boolean(KEY_FAVORITES, favorites)
    }

    companion object {
        const val KEY_TOP_BAR = "page_hook_top_bar"
        const val KEY_PLAYBACK = "page_hook_playback"
        const val KEY_SEARCH = "page_hook_search"
        const val KEY_FAVORITES = "page_hook_favorites"
        fun read(boolean: (String, Boolean) -> Boolean, defaults: PageHookConfig = PageHookConfig()) =
            PageHookConfig(
                topBar = boolean(KEY_TOP_BAR, defaults.topBar),
                playback = boolean(KEY_PLAYBACK, defaults.playback),
                search = boolean(KEY_SEARCH, defaults.search),
                favorites = boolean(KEY_FAVORITES, defaults.favorites),
            )
    }
}
