package io.github.offlineglass.config

/** Independent page effects; defaults preserve existing installations. */
data class PageHookConfig(
    val topBar: Boolean = true,
    val playback: Boolean = true,
    val search: Boolean = true,
    val favorites: Boolean = true,
    val homeTopBar: Boolean = true,
    val followingTopBar: Boolean = true,
    val listenPlayer: Boolean = true,
    val bottomBar: Boolean = true,
) {
    val homeTopBarEnabled: Boolean get() = topBar && homeTopBar
    val followingTopBarEnabled: Boolean get() = topBar && followingTopBar

    fun write(boolean: (String, Boolean) -> Unit) {
        boolean(KEY_TOP_BAR, topBar)
        boolean(KEY_PLAYBACK, playback)
        boolean(KEY_SEARCH, search)
        boolean(KEY_FAVORITES, favorites)
        boolean(KEY_HOME_TOP_BAR, homeTopBar)
        boolean(KEY_FOLLOWING_TOP_BAR, followingTopBar)
        boolean(KEY_LISTEN_PLAYER, listenPlayer)
        boolean(KEY_BOTTOM_BAR, bottomBar)
    }

    companion object {
        const val KEY_TOP_BAR = "page_hook_top_bar"
        const val KEY_PLAYBACK = "page_hook_playback"
        const val KEY_SEARCH = "page_hook_search"
        const val KEY_FAVORITES = "page_hook_favorites"
        const val KEY_HOME_TOP_BAR = "page_hook_home_top_bar"
        const val KEY_FOLLOWING_TOP_BAR = "page_hook_following_top_bar"
        const val KEY_LISTEN_PLAYER = "page_hook_listen_player"
        const val KEY_BOTTOM_BAR = "page_hook_bottom_bar"
        fun read(boolean: (String, Boolean) -> Boolean, defaults: PageHookConfig = PageHookConfig()) =
            PageHookConfig(
                topBar = boolean(KEY_TOP_BAR, defaults.topBar),
                playback = boolean(KEY_PLAYBACK, defaults.playback),
                search = boolean(KEY_SEARCH, defaults.search),
                favorites = boolean(KEY_FAVORITES, defaults.favorites),
                homeTopBar = boolean(KEY_HOME_TOP_BAR, defaults.homeTopBar),
                followingTopBar = boolean(KEY_FOLLOWING_TOP_BAR, defaults.followingTopBar),
                listenPlayer = boolean(KEY_LISTEN_PLAYER, defaults.listenPlayer),
                bottomBar = boolean(KEY_BOTTOM_BAR, defaults.bottomBar),
            )
    }
}
