package io.github.offlineglass.hook.adapters.bilibili

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URL
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

/** Theme lookup follows Collection Down's mall, suit and collection component mapping. */
internal object BilibiliThemeCatalog {
    private const val MAX_PACKAGE_BYTES = 24 * 1024 * 1024
    private const val MAX_EXTRA_BYTES = 16 * 1024 * 1024

    data class Result(val id: Long, val name: String, val collection: Boolean, val lottery: Long, val cover: String)
    data class Page(val results: List<Result>, val hasMore: Boolean)
    data class Theme(
        val name: String,
        val images: Map<String, String>,
        val cover: String,
        /** Extra components shared by every skin of this theme (loading / play_icon / mine video). */
        val extras: Map<String, String> = emptyMap(),
        val mineLoop: Boolean = false,
    )

    fun search(query: String, page: Int): Page {
        val data = api("/x/garb/v2/mall/home/search", "key_word" to query, "pn" to page.toString())
        val rows = data.optJSONArray("list").objects()
        val results = rows.mapNotNull { row ->
            val properties = row.optJSONObject("properties") ?: return@mapNotNull null
            val type = properties.optString("type")
            if (type != "ip" && type != "dlc_act") return@mapNotNull null
            val collection = type == "dlc_act"
            val id = if (collection) properties.optLong("dlc_act_id").takeIf { it > 0 } ?: row.optLong("item_id")
                else row.optLong("item_id")
            val name = row.optString("name").trim()
            if (id <= 0 || name.isEmpty()) return@mapNotNull null
            Result(id, name, collection, properties.optLong("dlc_lottery_id"),
                properties.optString("image_cover").trim())
        }
        return Page(results.distinct(), rows.isNotEmpty() && data.optBoolean("has_more", true))
    }

    fun themes(result: Result): List<Theme> {
        val ids = if (result.collection) collectionParts(result) else listOf(result.id)
        // A collection's type-5 bundle contains the skin, the refresh loading,
        // the play icon and the thumb-up animation as separate benefit items.
        val details = ids.map { id ->
            runCatching {
                api("/x/garb/v2/user/suit/benefit", "item_id" to id.toString(), "part" to "emoji_package")
            }.getOrNull() ?: JSONObject()
        }
        val parts = details.flatMap { data -> componentProperties(data) }
        val extras = BilibiliThemeExtras.merge(parts.map(BilibiliThemeExtras::urls))
        val mineLoop = parts.any(BilibiliThemeExtras::mineLoop)
        return details.flatMap { data ->
            val skins = when (data.optInt("part_id")) {
                9 -> listOf(data)
                6 -> data.optJSONObject("suit_items")?.optJSONArray("skin").objects()
                else -> emptyList()
            }
            skins.mapNotNull { skin ->
                val properties = skin.optJSONObject("properties") ?: return@mapNotNull null
                val raw = (BilibiliLocalSkin.keys + BilibiliSkinIcons.PUBLISH +
                    BilibiliSkinIcons.PUBLISH_SELECTED).associateWith { properties.optString(it) }
                val urls = BilibiliSkinIcons.urls(BilibiliLocalSkin.keys, raw)
                if (urls.isEmpty()) null else Theme(skin.optString("name").ifBlank { result.name }, urls,
                    properties.optString("image_cover").ifBlank { properties.optString("image_preview") }
                        .ifBlank { result.cover }.trim())
            }
        }.map { it.copy(extras = extras, mineLoop = mineLoop) }.distinct()
    }

    /** Extra component fields live on the response itself or on suit_items children. */
    private fun componentProperties(data: JSONObject): List<Map<String, String>> {
        val result = mutableListOf<Map<String, String>>()
        data.optJSONObject("properties")?.let { result += it.strings() }
        data.optJSONObject("suit_items")?.let { suit ->
            listOf("skin", "loading", "play_icon").forEach { key ->
                suit.optJSONArray(key).objects().forEach { item ->
                    item.optJSONObject("properties")?.let { result += it.strings() }
                }
            }
        }
        return result
    }

    private fun JSONObject.strings(): Map<String, String> =
        keys().asSequence().associateWith { optString(it) }

    private fun collectionParts(result: Result): List<Long> {
        val act = "act_id" to result.id.toString()
        val lotteries = if (result.lottery > 0) listOf(result.lottery) else {
            api("/x/vas/dlc_act/asset_bag", act).optJSONArray("lottery_simple_list").objects()
                .map { it.optLong("lottery_id") }.filter { it > 0 }.distinct().take(8)
        }
        return lotteries.flatMap { lottery ->
            api("/x/vas/dlc_act/asset_bag", act, "lottery_id" to lottery.toString()).optJSONArray("collect_list").objects()
                .filter { it.optInt("redeem_item_type") == 5 }
                .flatMap { it.optString("redeem_item_id").split('&').mapNotNull(String::toLongOrNull) }
        }.filter { it > 0 }.distinct().take(20)
    }

    fun download(theme: Theme): Map<String, ByteArray> = theme.images.mapValues { (_, address) ->
        get(BilibiliCoverUrls.checked(address), BilibiliLocalSkin.MAX_IMAGE_BYTES)
    }

    /** Best-effort detail previews: one broken CDN asset must not hide the others. */
    fun previewImages(theme: Theme): Map<String, ByteArray> = theme.images.mapNotNull { (asset, address) ->
        runCatching {
            get(BilibiliCoverUrls.checked(address), BilibiliLocalSkin.MAX_IMAGE_BYTES)
                .takeIf(BilibiliSkinLibrary::hasImage)
        }.getOrNull()?.let { asset to it }
    }.toMap()

    /**
     * Download the optional components. The mine-page animation is only shipped
     * inside the official package archive (its upos:// URL is not directly
     * fetchable), while the refresh/play-icon assets have plain CDN URLs. A
     * missing component is skipped instead of failing the whole skin.
     */
    fun downloadExtras(theme: Theme): Map<String, ByteArray> {
        val result = mutableMapOf<String, ByteArray>()
        theme.extras[BilibiliThemeExtras.PACKAGE]?.takeIf { it.isNotBlank() }?.let { address ->
            runCatching { extractPackage(address, result) }
        }
        BilibiliThemeExtras.ASSETS.forEach { asset ->
            val address = theme.extras[asset] ?: return@forEach
            if (result.containsKey(asset)) return@forEach
            runCatching {
                // The baselabs CDN answers 404 from some edge nodes; one retry
                // usually lands on a node that has the animation cached.
                result[asset] = getRetrying(address, MAX_EXTRA_BYTES)
            }
        }
        return result
    }

    private fun getRetrying(address: String, limit: Int): ByteArray {
        val url = BilibiliCoverUrls.checked(address)
        var failure: Exception? = null
        repeat(2) {
            runCatching { get(url, limit) }
                .onSuccess { return it }
                .onFailure { failure = it as? Exception ?: IOException(it.message) }
        }
        throw failure ?: IOException("扩展素材无法下载")
    }

    private fun extractPackage(address: String, result: MutableMap<String, ByteArray>) {
        val bytes = getRetrying(address, MAX_PACKAGE_BYTES)
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && total <= MAX_PACKAGE_BYTES) {
                val asset = BilibiliThemeExtras.assetForZipEntry(entry.name)
                if (asset != null && !result.containsKey(asset)) {
                    val data = BilibiliLocalSkin.readBounded(zip, MAX_EXTRA_BYTES)
                    total += data.size
                    if (total <= MAX_PACKAGE_BYTES) result[asset] = data
                }
                entry = zip.nextEntry
            }
        }
    }

    /**
     * Covers are the only artwork that can exceed a megabyte (1125x1620 posters
     * are common), so they get their own budget. The CDN resize operator returns
     * a ~15 KB webp for most of them; the original is tried when it is rejected.
     */
    fun cover(address: String): ByteArray {
        var failure: Exception? = null
        for (candidate in BilibiliCoverUrls.candidates(address)) {
            val bytes = try {
                get(BilibiliCoverUrls.checked(candidate), BilibiliSkinLibrary.MAX_COVER_DOWNLOAD_BYTES)
            } catch (error: Exception) {
                failure = error
                continue
            }
            if (bytes.isNotEmpty() && BilibiliSkinLibrary.hasImage(bytes)) return bytes
            failure = IOException("封面不是有效的图片")
        }
        throw failure ?: IOException("封面无法读取")
    }

    private fun api(path: String, vararg params: Pair<String, String>): JSONObject {
        val uri = Uri.parse("https://api.bilibili.com$path").buildUpon()
        params.forEach { (key, value) -> uri.appendQueryParameter(key, value) }
        val response = JSONObject(get(URL(uri.build().toString()), 2 * 1024 * 1024).toString(Charsets.UTF_8))
        val code = response.optInt("code", -1)
        if (code != 0) throw IOException("哔哩哔哩接口暂不可用（$code）")
        return response.optJSONObject("data") ?: throw IOException("哔哩哔哩未返回数据")
    }

    private fun get(url: URL, limit: Int, hops: Int = 0): ByteArray {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            // The image CDN rejects requests without a browser UA / referer on
            // part of the legacy /bfs/archive assets.
            connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            connection.setRequestProperty("Referer", "https://www.bilibili.com/")
            connection.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
            val status = connection.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                if (hops >= 3) throw IOException("封面重定向次数过多")
                val location = connection.getHeaderField("Location") ?: throw IOException("封面重定向缺少地址")
                return get(BilibiliCoverUrls.checked(location, url.toString()), limit, hops + 1)
            }
            if (status != 200) throw IOException("请求失败（HTTP $status）")
            return connection.inputStream.use { BilibiliLocalSkin.readBounded(it, limit) }
        } finally { connection.disconnect() }
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList()
        else (0 until length()).mapNotNull(::optJSONObject)
}
