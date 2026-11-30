package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Offline store of downloaded Bilibili theme skins. Each version keeps its own
 * archive, artwork and cover, so the "downloaded" page can re-apply a skin
 * without another network request. Everything lives in the host app's
 * no-backup files directory. A separate atomic pointer selects an archive.
 */
internal object BilibiliSkinLibrary {
    /** Stored covers are always thumbnails; the original poster may be several MB. */
    const val MAX_COVER_BYTES = 512 * 1024
    const val MAX_COVER_DOWNLOAD_BYTES = 6 * 1024 * 1024
    private const val DIRECTORY = "liquidtab-bilibili-skins"
    private const val CACHE_DIRECTORY = "liquidtab-bilibili-covers"
    private const val MAX_CACHED_COVERS = 200
    private const val INDEX = "index.txt"
    private const val CURRENT = "current.txt"
    private const val NAME = "name"
    private const val COVER = "cover"
    private const val EFFECT_PREVIEW = "effect-preview"
    private const val COLORS = "garb-colors"

    data class Stored(
        val name: String,
        val images: Map<String, ByteArray>,
        val cover: ByteArray?,
        val effectPreview: ByteArray? = null,
        val colors: Map<String, String> = emptyMap(),
    )

    private fun folder(context: Context) = File(context.noBackupFilesDir, DIRECTORY)

    private fun archive(context: Context, key: String): File {
        require(BilibiliSkinIndex.validKey(key)) { "无效的皮肤记录" }
        return File(folder(context), "$key.zip")
    }

    @Synchronized
    fun entries(context: Context): List<BilibiliSkinIndex.Entry> {
        val folder = folder(context)
        val index = File(folder, INDEX)
        val text = if (index.isFile) runCatching { index.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        return BilibiliSkinIndex.decode(text).filter { File(folder, "${it.key}.zip").isFile }
    }

    @Synchronized
    fun put(
        context: Context,
        group: String,
        name: String,
        cover: String,
        coverBytes: ByteArray?,
        images: Map<String, ByteArray>,
        effectPreviewBytes: ByteArray? = null,
        colors: Map<String, String> = emptyMap(),
    ): String {
        require(images.isNotEmpty() && images.keys.all { it in BilibiliLocalSkin.keys }) { "没有可用的皮肤素材" }
        val folder = folder(context).apply { mkdirs() }
        val key = BilibiliSkinIndex.keyFor(name, cover)
        val atomic = AtomicFile(File(folder, "$key.zip"))
        val output = atomic.startWrite()
        try {
            ZipOutputStream(object : FilterOutputStream(output) {
                override fun close() = flush()
            }).use { zip ->
                zip.write(NAME, name.take(200).toByteArray(Charsets.UTF_8))
                if (coverBytes != null && coverBytes.isNotEmpty()) zip.write(COVER, coverBytes)
                if (effectPreviewBytes != null && effectPreviewBytes.isNotEmpty())
                    zip.write(EFFECT_PREVIEW, effectPreviewBytes)
                if (colors.isNotEmpty()) zip.write(COLORS, BilibiliGarbColors.encode(colors))
                images.forEach { (asset, bytes) -> zip.write(asset, bytes) }
            }
            atomic.finishWrite(output)
        } catch (failure: Throwable) {
            atomic.failWrite(output)
            throw failure
        }
        val entry = BilibiliSkinIndex.Entry(key, group.take(200), name.take(200),
            cover.take(500), System.currentTimeMillis())
        val selected = current(context)
        val kept = BilibiliSkinIndex.with(entries(context), entry, selected)
        writeIndex(folder, kept)
        val live = kept.map { it.key }.toSet()
        folder.listFiles()?.forEach { file ->
            val archivedKey = file.name.removeSuffix(".zip")
            if (file.name.endsWith(".zip") && archivedKey != selected && archivedKey !in live) file.delete()
        }
        return key
    }

    @Synchronized
    fun load(context: Context, key: String): Stored = ZipInputStream(archive(context, key).inputStream()).use { zip ->
        var name = "本地皮肤"
        var cover: ByteArray? = null
        var effectPreview: ByteArray? = null
        var colors = emptyMap<String, String>()
        val images = mutableMapOf<String, ByteArray>()
        var entry = zip.nextEntry
        while (entry != null) {
            when (val asset = entry.name) {
                NAME -> name = BilibiliLocalSkin.readBounded(zip, 800).toString(Charsets.UTF_8)
                COVER -> cover = BilibiliLocalSkin.readBounded(zip, MAX_COVER_DOWNLOAD_BYTES)
                EFFECT_PREVIEW -> effectPreview = BilibiliLocalSkin.readBounded(zip, MAX_COVER_DOWNLOAD_BYTES)
                COLORS -> colors = BilibiliGarbColors.decode(BilibiliLocalSkin.readBounded(zip, 4096))
                in BilibiliLocalSkin.keys -> images[asset] =
                    BilibiliLocalSkin.readBounded(zip, BilibiliLocalSkin.MAX_IMAGE_BYTES)
                else -> error("Unexpected skin entry")
            }
            entry = zip.nextEntry
        }
        require(images.isNotEmpty()) { "皮肤素材已损坏" }
        Stored(name, images, cover, effectPreview, colors)
    }

    @Synchronized
    fun coverBytes(context: Context, key: String): ByteArray? =
        ZipInputStream(archive(context, key).inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == COVER) return@use BilibiliLocalSkin.readBounded(zip, MAX_COVER_DOWNLOAD_BYTES)
                entry = zip.nextEntry
            }
            null
        }

    /**
     * Skins downloaded before covers existed (or saved while the poster was
     * unreachable) still have their artwork. Use the header as a display-only
     * stand-in rather than migrating or rewriting the old archive.
     */
    fun artworkCover(context: Context, key: String): ByteArray? = runCatching {
        ZipInputStream(archive(context, key).inputStream()).use { zip ->
            var best: ByteArray? = null
            var priority = Int.MAX_VALUE
            var entry = zip.nextEntry
            while (entry != null) {
                val rank = when (entry.name) {
                    "head_bg" -> 0
                    "head_tab_bg" -> 1
                    "tail_bg" -> 2
                    else -> Int.MAX_VALUE
                }
                if (rank < priority) {
                    val bytes = BilibiliLocalSkin.readBounded(zip, BilibiliLocalSkin.MAX_IMAGE_BYTES)
                    if (rank < priority) {
                        best = bytes
                        priority = rank
                    }
                }
                entry = zip.nextEntry
            }
            best?.let(::thumbnail)
        }
    }.getOrNull()

    /** Small on-disk cache so reopening the theme page does not re-download every poster. */
    fun cachedCover(context: Context, address: String): ByteArray? = runCatching {
        File(context.noBackupFilesDir, "$CACHE_DIRECTORY/v2-${BilibiliCoverUrls.cacheKey(address)}")
            .takeIf(File::isFile)?.readBytes()?.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES }
    }.getOrNull()

    fun cacheCover(context: Context, address: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_COVER_BYTES) return
        runCatching {
            val folder = File(context.noBackupFilesDir, CACHE_DIRECTORY).apply { mkdirs() }
            File(folder, "v2-${BilibiliCoverUrls.cacheKey(address)}").writeBytes(bytes)
            folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_CACHED_COVERS)
                ?.forEach { it.delete() }
        }
    }

    @Synchronized
    fun remove(context: Context, key: String): Boolean {
        val selected = current(context) == key
        val archive = archive(context, key)
        if (selected) setCurrent(context, null)
        check(!archive.exists() || archive.delete()) { "无法移除皮肤" }
        val folder = folder(context)
        writeIndex(folder, entries(context).filterNot { it.key == key })
        return selected
    }

    // Read the committed file directly. AtomicFile.openRead can remove a pending .new file
    // while another class loader is writing the next selection.
    fun current(context: Context): String? = runCatching {
        File(folder(context), CURRENT).bufferedReader(Charsets.UTF_8).use {
            it.readLine()?.trim()?.takeIf(BilibiliSkinIndex::validKey)
        }
    }.getOrNull()

    @Synchronized
    fun currentName(context: Context): String? {
        val key = current(context) ?: return null
        return runCatching {
            ZipFile(archive(context, key)).use { zip ->
                zip.getEntry(NAME)?.let { entry ->
                    zip.getInputStream(entry).use { BilibiliLocalSkin.readBounded(it, 800).toString(Charsets.UTF_8) }
                }
            }
        }.getOrNull() ?: entries(context).firstOrNull { it.key == key }?.name ?: "本地皮肤"
    }

    @Synchronized
    fun setCurrent(context: Context, key: String?) {
        if (key != null) require(archive(context, key).isFile) { "无效的皮肤记录" }
        val folder = folder(context).apply { mkdirs() }
        val file = AtomicFile(File(folder, CURRENT))
        val contents = key.orEmpty().toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try {
            output.write(contents)
        } catch (failure: Throwable) {
            file.failWrite(output)
            throw failure
        }
        file.finishWrite(output)
        check(file.baseFile.readBytes().contentEquals(contents)) { "无法更新当前皮肤" }
    }

    fun hasImage(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    /** Posters are often 1125x1620; sampling keeps them decodable without a hard pixel cap. */
    fun decodeCover(bytes: ByteArray): Bitmap? = decodeSampled(bytes, maxEdge = 512)

    /** Detail screen poster preserves full resolution up to 4096px on the longer edge. */
    fun decodePoster(bytes: ByteArray): Bitmap? = decodeSampled(bytes, maxEdge = 4096)

    /** Decode applied/preview skin textures (`head_bg`, `tail_bg`, `tail_icon_*`) without downsampling. */
    fun decodeSkin(bytes: ByteArray): Bitmap? = decodeSampled(bytes, maxEdge = 4096)

    private fun decodeSampled(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight > 32_000_000L) return null
        var sample = 1
        while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
    }

    /** Shrink a downloaded cover (or a legacy header used as its stand-in) before storing it. */
    fun thumbnail(bytes: ByteArray): ByteArray? {
        val decoded = decodeCover(bytes) ?: return null
        val edge = maxOf(decoded.width, decoded.height)
        val scaled = if (edge > 256) {
            Bitmap.createScaledBitmap(decoded, maxOf(1, decoded.width * 256 / edge),
                maxOf(1, decoded.height * 256 / edge), true)
        } else decoded
        val stream = ByteArrayOutputStream()
        var ok = scaled.compress(Bitmap.CompressFormat.PNG, 100, stream)
        var output = if (ok) stream.toByteArray() else ByteArray(0)
        if (!ok || output.size > MAX_COVER_BYTES) {
            stream.reset()
            ok = scaled.compress(Bitmap.CompressFormat.JPEG, 88, stream)
            output = if (ok) stream.toByteArray() else ByteArray(0)
        }
        if (scaled !== decoded) scaled.recycle()
        return output.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES }
    }

    private fun writeIndex(folder: File, entries: List<BilibiliSkinIndex.Entry>) =
        File(folder, INDEX).writeText(BilibiliSkinIndex.encode(entries), Charsets.UTF_8)

    private fun ZipOutputStream.write(asset: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(asset))
        write(bytes)
        closeEntry()
    }
}
