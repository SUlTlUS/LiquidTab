package io.github.offlineglass.hook

import java.net.URI

/** Local APK resolution remains available when the host cannot query the module package. */
internal fun meloXModulePath(startupPath: String?, resourceUrls: List<String>): String? {
    startupPath?.takeIf { it.startsWith("/") && it.endsWith(".apk") }?.let { return it }
    return resourceUrls.firstNotNullOfOrNull { value ->
        runCatching {
            if (!value.startsWith("jar:")) return@runCatching null
            val separator = value.indexOf("!/")
            if (separator < 0) return@runCatching null
            val uri = URI(value.substring(4, separator))
            if (uri.scheme != "file" || !uri.authority.isNullOrEmpty()) return@runCatching null
            uri.path?.takeIf { it.startsWith("/") && it.endsWith(".apk") }
        }.getOrNull()
    }
}
