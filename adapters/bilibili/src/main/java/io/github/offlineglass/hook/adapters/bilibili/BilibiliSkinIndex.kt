package io.github.offlineglass.hook.adapters.bilibili

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Metadata for skins saved on the device. Kept free of Android types so the
 * index format and archive keys can be checked in plain JVM unit tests.
 */
internal object BilibiliSkinIndex {
    const val MAX_ENTRIES = 50
    val KEY_PATTERN = Regex("[0-9a-f]{16}")

    data class Entry(
        val key: String,
        val group: String,
        val name: String,
        val cover: String,
        val saved: Long,
    )

    /** Stable FNV-1a over the theme/version pair; safe as a file name and identical across processes. */
    fun keyFor(name: String, cover: String): String {
        val source = "$name\u0000$cover".toByteArray(Charsets.UTF_8)
        var hash = 0xcbf29ce484222325UL
        for (byte in source) {
            hash = hash xor (byte.toInt() and 0xff).toULong()
            hash *= 0x100000001b3UL
        }
        return hash.toString(16).padStart(16, '0')
    }

    fun validKey(key: String) = KEY_PATTERN.matches(key)

    fun encode(entries: List<Entry>): String = buildString {
        for (entry in entries) {
            append(entry.key).append('\t')
                .append(enc(entry.group)).append('\t')
                .append(enc(entry.name)).append('\t')
                .append(enc(entry.cover)).append('\t')
                .append(entry.saved).append('\n')
        }
    }

    fun decode(text: String): List<Entry> = text.lineSequence().mapNotNull { line ->
        if (line.isEmpty()) return@mapNotNull null
        val parts = line.split('\t', limit = 5)
        if (parts.size != 5) return@mapNotNull null
        val key = parts[0]
        if (!validKey(key)) return@mapNotNull null
        val saved = parts[4].toLongOrNull() ?: return@mapNotNull null
        runCatching {
            Entry(key, dec(parts[1]), dec(parts[2]), dec(parts[3]), saved)
        }.getOrNull()
    }.distinctBy(Entry::key).sortedByDescending(Entry::saved).take(MAX_ENTRIES).toList()

    fun with(entries: List<Entry>, entry: Entry, currentKey: String? = null): List<Entry> {
        val sorted = (listOf(entry) + entries.filterNot { it.key == entry.key }).sortedByDescending(Entry::saved)
        val kept = sorted.take(MAX_ENTRIES)
        val current = sorted.drop(MAX_ENTRIES).firstOrNull { it.key == currentKey } ?: return kept
        return kept.dropLast(1) + current
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String) = URLDecoder.decode(value, "UTF-8")
}
