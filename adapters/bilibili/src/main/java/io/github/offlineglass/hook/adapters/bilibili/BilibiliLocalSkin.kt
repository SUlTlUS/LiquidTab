package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.view.View
import java.io.File
import java.io.FileNotFoundException
import java.io.FilterOutputStream
import java.io.InputStream
import java.util.WeakHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object BilibiliLocalSkin {
    const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    val keys = setOf("head_bg", "head_tab_bg", "tail_bg") +
        listOf("main", "channel", "dynamic", "shop", "myself").flatMap { listOf("tail_icon_$it", "tail_icon_selected_$it") }

    /**
     * Every artwork read goes through a per-part switch. The switch state is
     * resolved from the host's own files on each access: the theme page and the
     * hooks can be loaded by different class loaders, so a cached copy here can
     * silently keep serving a stale setting.
     */
    @Volatile private var appContext: Context? = null

    private fun context(): Context? = appContext ?: runCatching {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication").invoke(null) as? Context
    }.getOrNull()?.also { appContext = it }

    @Volatile private var lastParts: Set<String>? = null
    @Volatile var partsRevision = 0
        private set

    /**
     * Bumped whenever the on-disk switches change. The host caches a navigation
     * snapshot, so it needs an explicit invalidation even though the artwork
     * getters themselves already read the switches on every access.
     */
    internal fun partEnabled(part: String): Boolean {
        val context = context() ?: return true
        val state = BilibiliSkinPartsStore.state(context)
        if (lastParts != state) {
            lastParts = state
            partsRevision++
        }
        return BilibiliSkinParts.enabled(state, part)
    }

    data class Artwork(val name: String, private val images: Map<String, Bitmap>) {
        val header: Bitmap? get() = if (BilibiliLocalSkin.partEnabled(BilibiliSkinParts.HEADER))
            images["head_bg"] ?: images["head_tab_bg"] else null
        /** Shallow tab-strip artwork, used as the light-mode search overlay. */
        val tabHeader: Bitmap? get() = if (BilibiliLocalSkin.partEnabled(BilibiliSkinParts.HEADER))
            images["head_tab_bg"] ?: images["head_bg"] else null
        val navigation: Bitmap? get() = if (BilibiliLocalSkin.partEnabled(BilibiliSkinParts.NAVIGATION))
            images["tail_bg"] else null
        fun icon(tab: String, selected: Boolean): Bitmap? =
            if (BilibiliLocalSkin.partEnabled(BilibiliSkinParts.NAVIGATION))
                images[if (selected) "tail_icon_selected_$tab" else "tail_icon_$tab"] else null
    }

    private val views = WeakHashMap<View, Unit>()
    private var requested = false
    private var revision = 0
    @Volatile var artwork: Artwork? = null
        private set

    fun request(view: View) {
        views[view] = Unit
        if (appContext == null) appContext = view.context.applicationContext ?: view.context
        if (requested) return
        requested = true
        val current = revision
        val context = view.context.applicationContext ?: view.context
        Thread({
            val result = read(context)
            Handler(Looper.getMainLooper()).post { if (revision == current && result != null) publish(result) }
        }, "LiquidTab-BilibiliArtwork").start()
    }

    fun publish(value: Artwork?) {
        revision++
        requested = true
        artwork = value
        views.keys.forEach { it.postInvalidateOnAnimation() }
    }

    private fun archive(context: Context) = AtomicFile(File(context.noBackupFilesDir, "liquidtab-bilibili-skin.zip"))

    @Synchronized
    fun clear(context: Context) {
        val archive = archive(context)
        archive.delete()
        check(!archive.baseFile.exists()) { "无法移除皮肤" }
    }

    @Synchronized
    fun save(context: Context, name: String, resources: Map<String, ByteArray>): Artwork {
        require(resources.isNotEmpty() && resources.keys.all { it in keys }) { "没有可用的皮肤素材" }
        val images = resources.mapValues { (key, bytes) -> decode(key, bytes) }
        val file = archive(context)
        val output = file.startWrite()
        try {
            ZipOutputStream(object : FilterOutputStream(output) {
                override fun close() = flush()
            }).use { zip ->
                fun write(key: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(key))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                write("name", name.take(200).toByteArray(Charsets.UTF_8))
                resources.forEach { (key, bytes) -> write(key, bytes) }
            }
            file.finishWrite(output)
        } catch (failure: Throwable) {
            file.failWrite(output)
            throw failure
        }
        return Artwork(name, images)
    }

    @Synchronized
    private fun read(context: Context): Artwork? = try {
        ZipInputStream(archive(context).openRead()).use { zip ->
            var name = "本地皮肤"
            val images = mutableMapOf<String, Bitmap>()
            var entry = zip.nextEntry
            while (entry != null) {
                when (val key = entry.name) {
                    "name" -> name = readBounded(zip, 800).toString(Charsets.UTF_8)
                    in keys -> images[key] = decode(key, readBounded(zip, MAX_IMAGE_BYTES))
                    else -> error("Unexpected skin entry")
                }
                entry = zip.nextEntry
            }
            Artwork(name, images)
        }
    } catch (_: FileNotFoundException) {
        null
    } catch (failure: Exception) {
        android.util.Log.w("LiquidTabArtwork", "Cannot load local artwork", failure)
        null
    }

    private fun decode(key: String, bytes: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxPixels = if (key.startsWith("tail_icon_")) 262_144 else 4_194_304
        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= maxPixels &&
            bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp", "image/gif")) { "图片格式或尺寸不受支持（$key）" }
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "图片无法读取（$key）" }
    }

    fun readBounded(input: InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            require(count <= limit - output.size()) { "下载内容超出大小限制" }
            output.write(buffer, 0, count)
        }
    }
}
