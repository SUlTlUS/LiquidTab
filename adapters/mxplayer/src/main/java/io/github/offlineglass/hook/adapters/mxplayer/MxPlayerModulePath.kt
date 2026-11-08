package io.github.offlineglass.hook.adapters.mxplayer

/** APK URL resolution is separate from Android resource construction. */
internal fun mxPlayerModulePath(startupPath: String?, resourceUrls: List<String>): String? =
    io.github.offlineglass.hook.meloXModulePath(startupPath, resourceUrls)
