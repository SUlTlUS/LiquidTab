package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.File

/**
 * Local, host-readable copies of the extra theme components. The Xposed hooks
 * hand their `file://` paths back to Bilibili's own renderers (ijkplayer for
 * the mine-page video, BiliImageLoader for the refresh animation), so we never
 * have to implement a video or animation decoder inside the module.
 *
 * Access is keyed by saved skin. Runtime renderers use the committed native
 * snapshot, which owns the paths for one applied skin revision.
 */
internal object BilibiliSkinExtrasStore {
    private const val DIRECTORY = "liquidtab-bilibili-extras"
    private const val MINE_FALLBACK = "liquidtab-bilibili-mine-static"
    private const val META = "mine_loop"
    private const val MAX_ASSET_BYTES = 16 * 1024 * 1024
    private val extensions = listOf("png", "webp", "jpg", "gif", "mp4", "zip", "bin")
    private val nativeNames = mapOf(
        BilibiliThemeExtras.MINE_BG to "head_myself_bg",
        BilibiliThemeExtras.MINE_SQUARED to "head_myself_squared_bg",
        BilibiliThemeExtras.MINE_VIDEO to "head_myself_mp4_bg",
        BilibiliThemeExtras.PLAY_LEFT to "drag_left",
        BilibiliThemeExtras.PLAY_MIDDLE to "middle",
        BilibiliThemeExtras.PLAY_RIGHT to "drag_right",
        BilibiliThemeExtras.PLAY_PREVIEW to "static_icon_image",
        BilibiliThemeExtras.PLAY_DRAG_ICON to "drag_icon",
    )

    private fun folder(context: Context, key: String): File {
        require(BilibiliSkinIndex.validKey(key)) { "无效的皮肤记录" }
        return File(context.noBackupFilesDir, "$DIRECTORY/$key")
    }

    @Synchronized
    fun put(context: Context, key: String, assets: Map<String, ByteArray>, loop: Boolean) {
        require(assets.keys.all { it in BilibiliThemeExtras.ASSETS }) { "不支持的皮肤素材" }
        // A failed re-download must not wipe the extras this skin already has.
        if (assets.isEmpty()) return
        val dir = folder(context, key).apply { mkdirs() }
        val keep = mutableSetOf(META)
        assets.forEach { (asset, bytes) ->
            if (bytes.isEmpty()) return@forEach
            val name = if (asset in BilibiliThemeExtras.ANIMATED_TAB_ICONS) asset
            else "${nativeNames[asset] ?: asset}.${extension(asset, bytes)}"
            val file = AtomicFile(File(dir, name))
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
                keep += name
            } catch (failure: Throwable) {
                file.failWrite(output)
                throw failure
            }
        }
        File(dir, META).writeText(if (loop) "loop" else "once", Charsets.UTF_8)
        dir.listFiles()?.forEach { if (it.isFile && it.name !in keep) it.delete() }
    }

    private fun extension(asset: String, bytes: ByteArray): String {
        if (asset == BilibiliThemeExtras.MINE_VIDEO) return "mp4"
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return BilibiliNativeSkinCache.imageExtension(options.outMimeType)
            ?: if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) "zip" else "bin"
    }

    fun assetFile(context: Context, key: String, asset: String): File? {
        if (asset !in BilibiliThemeExtras.ASSETS) return null
        val dir = folder(context, key)
        val stem = nativeNames[asset] ?: asset
        return extensions.asSequence().map { File(dir, "$stem.$it") }
            .plus(File(dir, asset)).firstOrNull { it.isFile && it.length() > 0L }
    }

    fun uri(context: Context, key: String, asset: String): String? {
        val file = assetFile(context, key, asset) ?: return null
        return "file://${file.absolutePath}"
    }

    fun bytes(context: Context, key: String, asset: String): ByteArray? {
        val file = assetFile(context, key, asset) ?: return null
        if (file.length() > MAX_ASSET_BYTES.toLong()) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun loop(context: Context, key: String): Boolean = runCatching {
        File(folder(context, key), META).readText(Charsets.UTF_8).trim() == "loop"
    }.getOrDefault(false)

    @Synchronized
    fun remove(context: Context, key: String) {
        runCatching {
            val dir = folder(context, key)
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
            File(context.noBackupFilesDir, "$MINE_FALLBACK/$key").delete()
        }
    }

}
