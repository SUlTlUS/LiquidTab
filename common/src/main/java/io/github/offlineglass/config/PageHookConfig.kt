package io.github.offlineglass.config

/** Independent page effects; defaults preserve existing installations. */
data class PageHookConfig(val topBar: Boolean = true, val playback: Boolean = true) {
    fun write(boolean: (String, Boolean) -> Unit) {
        boolean(KEY_TOP_BAR, topBar)
        boolean(KEY_PLAYBACK, playback)
    }

    companion object {
        const val KEY_TOP_BAR = "page_hook_top_bar"
        const val KEY_PLAYBACK = "page_hook_playback"
        fun read(boolean: (String, Boolean) -> Boolean, defaults: PageHookConfig = PageHookConfig()) =
            PageHookConfig(boolean(KEY_TOP_BAR, defaults.topBar), boolean(KEY_PLAYBACK, defaults.playback))
    }
}
