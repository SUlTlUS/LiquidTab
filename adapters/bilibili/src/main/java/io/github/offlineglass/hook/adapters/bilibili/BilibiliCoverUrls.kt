package io.github.offlineglass.hook.adapters.bilibili

import java.net.URL
import java.security.MessageDigest

/**
 * Mall cover addresses come in several shapes: absolute https, legacy http,
 * protocol-relative, path-only, or already decorated with an `@` resize suffix.
 * Keeping the normalisation and the CDN allowlist here lets the JVM tests cover
 * the cases that used to render as an empty thumbnail.
 */
internal object BilibiliCoverUrls {
    /** The CDN can resize on the fly; requesting a small webp avoids 1-2 MB posters. */
    // Width-only resizing: preserve the artwork's native portrait/landscape ratio.
    private const val THUMB_SUFFIX = "@360w.webp"
    private const val DEFAULT_HOST = "i0.hdslb.com"
    private val HOSTS = listOf("hdslb.com", "biliimg.com", "bilivideo.com")

    fun normalize(address: String, base: String? = null): String {
        val value = address.trim()
        require(value.isNotEmpty()) { "封面地址为空" }
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://") -> "https://${value.removePrefix("http://")}"
            value.startsWith("https://") -> value
            value.startsWith("/") -> "https://${host(base)}$value"
            base != null -> runCatching { URL(URL(base), value).toString() }
                .getOrElse { throw IllegalArgumentException("无效的封面地址") }
            else -> "https://$DEFAULT_HOST/${value.trimStart('/')}"
        }
    }

    /** Drop any existing image-processing suffix so our own resize can be appended. */
    fun plain(normalized: String): String {
        val url = URL(normalized)
        val path = url.path
        val at = path.indexOf('@')
        val clean = if (at < 0) path else path.substring(0, at)
        val authority = "${url.host}${if (url.port == -1) "" else ":${url.port}"}"
        return "${url.protocol}://$authority$clean${url.query?.let { "?$it" }.orEmpty()}"
    }

    private fun thumbnail(plainUrl: String): String {
        val url = URL(plainUrl)
        val authority = "${url.host}${if (url.port == -1) "" else ":${url.port}"}"
        return "${url.protocol}://$authority${url.path}$THUMB_SUFFIX${url.query?.let { "?$it" }.orEmpty()}"
    }

    /** Thumbnail first; some legacy CDN assets reject the resize operator. */
    fun candidates(address: String, base: String? = null): List<String> {
        val original = plain(normalize(address, base))
        return listOf(thumbnail(original), original).distinct()
    }

    fun allowed(url: URL): Boolean {
        val host = url.host.lowercase()
        return url.protocol == "https" && url.userInfo.isNullOrEmpty() &&
            url.port in listOf(-1, 443) && HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun checked(address: String, base: String? = null): URL {
        val url = URL(normalize(address, base))
        require(allowed(url)) { "素材链接不属于支持的哔哩哔哩 CDN" }
        return url
    }

    fun cacheKey(address: String): String = MessageDigest.getInstance("SHA-256")
        .digest(address.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }.take(32)

    private fun host(base: String?): String = base?.let {
        runCatching { URL(it).host }.getOrNull()?.takeIf(String::isNotEmpty)
    } ?: DEFAULT_HOST
}
