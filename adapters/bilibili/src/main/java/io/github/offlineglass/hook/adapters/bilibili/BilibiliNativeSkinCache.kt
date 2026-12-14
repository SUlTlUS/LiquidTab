package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Host-readable extracted Garb assets in a LiquidTab-owned cache. */
internal object BilibiliNativeSkinCache {
    private const val DIRECTORY = "liquidtab-bilibili-garb"
    private const val EXTRAS_DIRECTORY = "liquidtab-bilibili-extras"
    private const val MAX_EXTRA_BYTES = 16L * 1024 * 1024

    data class Assets(val paths: Map<String, String>, val colors: Map<String, String>)

    fun read(context: Context, key: String): Assets {
        val stored = BilibiliSkinLibrary.load(context, key)
        val animations = BilibiliThemeExtras.ANIMATED_TAB_ICONS.mapNotNull { name ->
            BilibiliSkinExtrasStore.bytes(context, key, name)
                ?.takeIf(::isSvga)
                ?.let { name to it }
        }.toMap()
        return extract(context, key, stored.images, stored.colors, animations)
    }

    fun readExtras(context: Context, key: String, parts: Set<String>): Map<String, String> =
        (BilibiliThemeExtras.ASSETS - BilibiliThemeExtras.ANIMATED_TAB_ICONS).mapNotNull { asset ->
            val part = BilibiliSkinParts.partFor(asset)
            if (part != null && part !in parts) return@mapNotNull null
            val file = BilibiliSkinExtrasStore.assetFile(context, key, asset) ?: return@mapNotNull null
            if (file.length() !in 1..MAX_EXTRA_BYTES) return@mapNotNull null
            val bytes = file.readBytes()
            if (bytes.size.toLong() !in 1..MAX_EXTRA_BYTES) return@mapNotNull null
            val revision = digestName(MessageDigest.getInstance("SHA-256").digest(bytes))
            val dir = File(context.cacheDir, "$EXTRAS_DIRECTORY/$key/$revision")
            val target = if (asset == BilibiliThemeExtras.MINE_VIDEO) BilibiliMineLoopContract.MINE_VIDEO_ASSET
                else file.name
            asset to store(dir, target, bytes)
        }.toMap()

    private fun extract(
        context: Context, key: String, images: Map<String, ByteArray>, colors: Map<String, String>,
        animations: Map<String, ByteArray>,
    ): Assets {
        require(BilibiliSkinIndex.validKey(key) && images.keys.all { it in BilibiliLocalSkin.keys })
        val canonical = images.toMutableMap()
        // Older archives used the dynamic slot to store the center publish artwork.
        if (BilibiliSkinIcons.PUBLISH !in canonical) {
            canonical[BilibiliSkinIcons.DYNAMIC]?.let { canonical[BilibiliSkinIcons.PUBLISH] = it }
            canonical["tail_icon_channel"]?.let { canonical[BilibiliSkinIcons.DYNAMIC] = it }
        }
        if (BilibiliSkinIcons.PUBLISH_SELECTED !in canonical) {
            canonical[BilibiliSkinIcons.DYNAMIC_SELECTED]?.let { canonical[BilibiliSkinIcons.PUBLISH_SELECTED] = it }
            canonical["tail_icon_selected_channel"]?.let { canonical[BilibiliSkinIcons.DYNAMIC_SELECTED] = it }
        }
        // A local five-button skin only needs the channel artwork.
        canonical["tail_icon_channel"]?.let { canonical.putIfAbsent(BilibiliSkinIcons.DYNAMIC, it) }
        canonical["tail_icon_selected_channel"]?.let { canonical.putIfAbsent(BilibiliSkinIcons.DYNAMIC_SELECTED, it) }
        val files = canonical.mapNotNull { (name, bytes) ->
            extension(name, bytes)?.let { "$name.$it" to bytes }
        }.toMap() + animations
        val digest = MessageDigest.getInstance("SHA-256")
        files.toSortedMap().forEach { (name, bytes) ->
            digest.update(name.toByteArray(Charsets.UTF_8))
            digest.update(MessageDigest.getInstance("SHA-256").digest(bytes))
        }
        val revision = digestName(digest.digest())
        val dir = File(context.cacheDir, "$DIRECTORY/$key/$revision")
        val paths = files.entries.sortedBy { it.key.endsWith(".svga") }.associate { (name, bytes) ->
            name.substringBeforeLast('.') to store(dir, name, bytes)
        }
        return Assets(paths, colors)
    }

    private fun digestName(bytes: ByteArray): String = bytes.take(12).joinToString("") { "%02x".format(it) }

    private fun store(dir: File, name: String, bytes: ByteArray): String {
        val file = File(dir, name)
        if (!file.isFile || file.length() != bytes.size.toLong()) {
            check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
            val writer = AtomicFile(file)
            val output = writer.startWrite()
            try {
                output.write(bytes)
                writer.finishWrite(output)
            } catch (failure: Throwable) {
                writer.failWrite(output)
                throw failure
            }
        }
        return Uri.fromFile(file).toString()
    }

    private fun isSvga(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) return true
        // SVGA 2.x is a zlib-compressed protobuf. The host performs the full decode.
        val cmf = bytes[0].toInt() and 0xff
        val flg = bytes[1].toInt() and 0xff
        return cmf and 0x0f == 8 && cmf ushr 4 <= 7 && (cmf * 256 + flg) % 31 == 0
    }

    private fun extension(name: String, bytes: ByteArray): String? {
        if (bytes.size !in 1..BilibiliLocalSkin.MAX_IMAGE_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxPixels = if (name.startsWith("tail_icon_")) 262_144L else 4_194_304L
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight > maxPixels) return null
        return imageExtension(bounds.outMimeType)
    }

    fun imageExtension(mime: String?): String? =
        when (mime) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> null
        }
}
