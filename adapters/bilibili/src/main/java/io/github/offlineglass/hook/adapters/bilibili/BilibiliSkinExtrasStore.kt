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
 * Deliberately stateless: both the current-skin pointer and every asset are
 * resolved from disk on each lookup. The theme page and the hook entry can be
 * loaded by different class loaders inside the host process, so an in-memory
 * cache here can survive a skin switch on one side and keep serving the
 * previous theme on the other side forever.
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

    private fun assetFile(context: Context, key: String, asset: String): File? {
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

    /**
     * A disabled part must look exactly like a missing asset: every downstream
     * hook uses `?: return`, so returning null restores Bilibili's own artwork
     * without touching any View or broadcast.
     */
    fun currentUri(context: Context, asset: String): String? {
        if (!BilibiliSkinPartsStore.enabledForAsset(context, asset)) return null
        return BilibiliSkinLibrary.current(context)?.let { uri(context, it, asset) }
    }

    fun currentHas(context: Context, asset: String): Boolean = currentUri(context, asset) != null

    fun currentLoop(context: Context): Boolean =
        BilibiliSkinLibrary.current(context)?.let { loop(context, it) } ?: false

    /**
     * Bilibili draws getHeadMineSquaredBgPath() first and only then falls back
     * to getHeadMineBgPath(). Keep both populated with the same artwork when a
     * theme ships just one of them, and finally reuse the stored theme header
     * so a skin with no mine artwork at all still gets a static space background.
     */
    fun mineBackground(context: Context, squared: Boolean): String? {
        if (!BilibiliSkinPartsStore.enabled(context, BilibiliSkinParts.MINE_STATIC)) return null
        val key = BilibiliSkinLibrary.current(context) ?: return null
        val primary = if (squared) BilibiliThemeExtras.MINE_SQUARED else BilibiliThemeExtras.MINE_BG
        val sibling = if (squared) BilibiliThemeExtras.MINE_BG else BilibiliThemeExtras.MINE_SQUARED
        return BilibiliMineBackground.staticPath(
            uri(context, key, primary), uri(context, key, sibling), null)
            ?: headerFallback(context, key)
    }

    /** Export the stored header bytes once so the host image loader can open them by path. */
    private fun headerFallback(context: Context, key: String): String? {
        val dir = File(context.noBackupFilesDir, MINE_FALLBACK)
        val target = File(dir, key)
        if (target.isFile && target.length() > 0L) return "file://${target.absolutePath}"
        val bytes = runCatching {
            val images = BilibiliSkinLibrary.load(context, key).images
            images["head_bg"] ?: images["head_tab_bg"]
        }.getOrNull() ?: return null
        return runCatching {
            dir.mkdirs()
            target.writeBytes(bytes)
            "file://${target.absolutePath}"
        }.getOrNull()
    }

}
