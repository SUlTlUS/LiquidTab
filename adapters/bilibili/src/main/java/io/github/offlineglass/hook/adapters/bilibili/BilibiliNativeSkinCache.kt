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

    data class Assets(val paths: Map<String, String>, val colors: Map<String, String>)

    fun readCurrent(context: Context): Assets? {
        val key = BilibiliSkinLibrary.current(context) ?: return null
        val stored = BilibiliSkinLibrary.load(context, key)
        val assets = extract(context, key, stored.images, stored.colors)
        val animations = BilibiliThemeExtras.ANIMATED_TAB_ICONS.mapNotNull { name ->
            BilibiliSkinExtrasStore.uri(context, key, name)?.let { name.removeSuffix(".svga") to it }
        }.toMap()
        return assets.copy(paths = assets.paths + animations)
    }

    private fun extract(context: Context, key: String, images: Map<String, ByteArray>, colors: Map<String, String>): Assets {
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
        val digest = MessageDigest.getInstance("SHA-256")
        canonical.toSortedMap().forEach { (name, bytes) ->
            digest.update(name.toByteArray(Charsets.UTF_8))
            digest.update(MessageDigest.getInstance("SHA-256").digest(bytes))
        }
        val revision = digest.digest().take(12).joinToString("") { "%02x".format(it) }
        val dir = File(context.cacheDir, "$DIRECTORY/$key/$revision")
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        val paths = canonical.mapNotNull { (name, bytes) ->
            val extension = extension(name, bytes) ?: return@mapNotNull null
            val file = File(dir, "$name.$extension")
            if (!file.isFile || file.length() != bytes.size.toLong()) {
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
            name to Uri.fromFile(file).toString()
        }.toMap()
        return Assets(paths, colors)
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
