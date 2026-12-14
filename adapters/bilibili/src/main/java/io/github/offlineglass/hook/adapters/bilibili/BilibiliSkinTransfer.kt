package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.BitmapFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Portable, bounded single-skin bundle; never exposes the host's private file paths. */
internal object BilibiliSkinTransfer {
    private const val MANIFEST = "manifest.properties"
    private const val POSTER = "cover"
    private const val EFFECT_PREVIEW = "effect-preview"
    private const val FORMAT = "liquidtab-bilibili-skin-1"
    private const val MAX_ENTRIES = 80
    private const val MAX_TOTAL = 80 * 1024 * 1024
    private const val MAX_EXTRA = 16 * 1024 * 1024

    data class Package(
        val group: String,
        val name: String,
        val coverUrl: String,
        val cover: ByteArray?,
        val images: Map<String, ByteArray>,
        val extras: Map<String, ByteArray>,
        val mineLoop: Boolean,
        val effectPreview: ByteArray? = null,
        val colors: Map<String, String> = emptyMap(),
    )

    fun export(context: Context, key: String, output: OutputStream) {
        val entry = BilibiliSkinLibrary.entries(context).firstOrNull { it.key == key }
            ?: error("找不到要导出的皮肤")
        val stored = BilibiliSkinLibrary.load(context, key)
        val extras = BilibiliThemeExtras.ASSETS.mapNotNull { asset ->
            val uri = BilibiliSkinExtrasStore.uri(context, key, asset) ?: return@mapNotNull null
            val path = android.net.Uri.parse(uri).path ?: return@mapNotNull null
            val bytes = File(path).inputStream().use { BilibiliLocalSkin.readBounded(it, MAX_EXTRA) }
            asset to bytes
        }.toMap()
        write(output, Package(entry.group, stored.name, entry.cover, stored.cover,
            stored.images, extras, BilibiliSkinExtrasStore.loop(context, key), stored.effectPreview, stored.colors))
    }

    /** Structured writer is kept separate from Android storage for round-trip tests. */
    fun write(output: OutputStream, skin: Package) {
        ZipOutputStream(output).use { zip ->
            val metadata = Properties().apply {
                setProperty("format", FORMAT)
                setProperty("group", skin.group)
                setProperty("name", skin.name)
                setProperty("coverUrl", skin.coverUrl)
                setProperty("mineLoop", skin.mineLoop.toString())
                BilibiliGarbColors.read { skin.colors[it] }.forEach { (key, value) ->
                    setProperty("garb.$key", value)
                }
            }
            val manifest = ByteArrayOutputStream().also { metadata.store(it, "LiquidTab skin") }.toByteArray()
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry(MANIFEST, manifest)
            skin.cover?.let { entry(POSTER, it) }
            skin.effectPreview?.let { entry(EFFECT_PREVIEW, it) }
            skin.images.toSortedMap().forEach { (name, bytes) ->
                require(name in BilibiliLocalSkin.keys && bytes.size <= BilibiliLocalSkin.MAX_IMAGE_BYTES)
                entry("images/$name", bytes)
            }
            skin.extras.toSortedMap().forEach { (name, bytes) ->
                require(name in BilibiliThemeExtras.ASSETS && bytes.size <= MAX_EXTRA)
                entry("extras/$name", bytes)
            }
        }
    }

    private fun entryName(raw: String): String {
        val stem = raw.substringBeforeLast('.')
        val suffix = raw.substringAfterLast('.', "").lowercase()
        val extra = stem.removePrefix("extras/")
        return when {
            raw == MANIFEST -> raw
            stem.startsWith("extras/") && (raw == stem || suffix == "svga") &&
                "$extra.svga" in BilibiliThemeExtras.ANIMATED_TAB_ICONS -> "$stem.svga"
            stem == "extras/mine_video" && suffix == "mp4" -> stem
            suffix !in setOf("jpg", "jpeg", "png", "webp", "gif") -> raw
            stem == POSTER || stem == EFFECT_PREVIEW || stem.startsWith("images/") -> stem
            stem.startsWith("extras/") && extra != BilibiliThemeExtras.MINE_VIDEO &&
                !extra.contains('.') -> stem
            else -> raw
        }
    }

    /** Reject unknown paths, duplicates and decompression bombs before writing anything. */
    fun read(input: InputStream): Package {
        var props: Properties? = null
        var cover: ByteArray? = null
        var effectPreview: ByteArray? = null
        val images = mutableMapOf<String, ByteArray>()
        val extras = mutableMapOf<String, ByteArray>()
        val visited = mutableSetOf<String>()
        var prefix: String? = null
        var total = 0L
        ZipInputStream(input).use { zip ->
            var item = zip.nextEntry
            while (item != null) {
                val raw = item.name
                val root = prefix ?: run {
                    val first = raw.substringBefore('/')
                    check(first.isNotBlank() && first != "." && first != ".." &&
                        '\\' !in first && ':' !in first) { "皮肤包目录无效" }
                    if ('/' in raw && first != "images" && first != "extras") "$first/" else ""
                }.also { prefix = it }
                require(raw.startsWith(root)) { "请将所有皮肤文件放在同一目录中" }
                val name = entryName(raw.removePrefix(root))
                require(visited.add(name) && visited.size <= MAX_ENTRIES) {
                    "皮肤包内含重复或无效文件"
                }
                if (item.isDirectory) {
                    require(name.isEmpty() || name == "images/" || name == "extras/") { "皮肤包包含不支持的目录" }
                    require(zip.read() == -1) { "皮肤包目录包含无效数据" }
                    zip.closeEntry()
                    item = zip.nextEntry
                    continue
                }
                val limit = when {
                    name == MANIFEST -> 16 * 1024
                    name == POSTER || name == EFFECT_PREVIEW -> BilibiliSkinLibrary.MAX_COVER_DOWNLOAD_BYTES
                    name.startsWith("images/") && name.removePrefix("images/") in BilibiliLocalSkin.keys ->
                        BilibiliLocalSkin.MAX_IMAGE_BYTES
                    name.startsWith("extras/") && name.removePrefix("extras/") in BilibiliThemeExtras.ASSETS ->
                        MAX_EXTRA
                    else -> error("皮肤包包含不支持的文件")
                }
                val bytes = BilibiliLocalSkin.readBounded(zip, limit)
                total += bytes.size
                require(total <= MAX_TOTAL) { "皮肤包体积超过限制" }
                when {
                    name == MANIFEST -> props = Properties().also { it.load(ByteArrayInputStream(bytes).reader(Charsets.UTF_8)) }
                    name == POSTER -> cover = bytes
                    name == EFFECT_PREVIEW -> effectPreview = bytes
                    name.startsWith("images/") -> images[name.removePrefix("images/")] = bytes
                    else -> extras[name.removePrefix("extras/")] = bytes
                }
                zip.closeEntry()
                item = zip.nextEntry
            }
        }
        val meta = requireNotNull(props) { "皮肤包缺少清单" }
        require(meta.getProperty("format") == FORMAT) { "皮肤包版本不受支持" }
        fun required(name: String, maximum: Int): String {
            val value = meta.getProperty(name)?.trim().orEmpty()
            require(value.isNotEmpty() && value.length <= maximum && value.none { it.isISOControl() }) {
                "皮肤包清单无效"
            }
            return value
        }
        val name = required("name", 200)
        val group = required("group", 200)
        val url = meta.getProperty("coverUrl").orEmpty().trim()
        require(url.length <= 500 && (url.isEmpty() || runCatching { BilibiliCoverUrls.checked(url) }.isSuccess)) {
            "封面地址不受支持"
        }
        require(images.isNotEmpty()) { "皮肤包没有可用素材" }
        return Package(group, name, url, cover, images, extras,
            meta.getProperty("mineLoop") == "true", effectPreview,
            BilibiliGarbColors.read { meta.getProperty("garb.$it") })
    }

    /** Complete validation happens before the local library or current-skin pointer changes. */
    fun importSkin(context: Context, input: InputStream): BilibiliSkinIndex.Entry {
        val skin = read(input)
        for ((key, bytes) in skin.images) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val pixels = if (key.startsWith("tail_icon_")) 262_144L else 4_194_304L
            require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
                bounds.outWidth.toLong() * bounds.outHeight <= pixels &&
                bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp", "image/gif")) {
                "皮肤素材不受支持（$key）"
            }
            val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) {
                "皮肤图片已损坏（$key）"
            }
            image.recycle()
        }
        skin.cover?.let {
            require(BilibiliSkinLibrary.hasImage(it)) { "封面图片已损坏" }
        }
        skin.effectPreview?.let {
            require(BilibiliSkinLibrary.hasImage(it)) { "主题效果预览图片已损坏" }
        }
        // Never overwrite an installed skin with the same name and poster.
        val existing = BilibiliSkinLibrary.entries(context).map { it.key }.toSet()
        var name = skin.name
        var suffix = 1
        while (BilibiliSkinIndex.keyFor(name, skin.coverUrl) in existing) {
            name = "${skin.name.take(180)} (导入${suffix++})"
        }
        val key = BilibiliSkinLibrary.put(context, skin.group, name, skin.coverUrl,
            skin.cover?.let { BilibiliSkinLibrary.thumbnail(it) }, skin.images,
            skin.effectPreview?.let { BilibiliSkinLibrary.thumbnail(it) }, skin.colors)
        if (skin.extras.isNotEmpty()) BilibiliSkinExtrasStore.put(context, key, skin.extras, skin.mineLoop)
        return BilibiliSkinLibrary.entries(context).first { it.key == key }
    }
}
