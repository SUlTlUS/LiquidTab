package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.util.AtomicFile
import java.io.File

/**
 * Host-readable per-part switches, deliberately stateless. The theme page and
 * the Xposed hooks can be loaded by different class loaders inside the host
 * process, so an in-memory copy would keep serving a stale switch state (the
 * same failure the extras store used to have). The file is tiny and is read
 * on demand instead of cached.
 */
internal object BilibiliSkinPartsStore {
    private const val FILE = "liquidtab-bilibili-parts.txt"
    private const val ICON_SCALE_FILE = "liquidtab-bilibili-icon-scale.txt"
    const val DEFAULT_ICON_SCALE = 1.16f
    const val MIN_ICON_SCALE = 0.80f
    const val MAX_ICON_SCALE = 1.60f

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)
    private fun iconScaleFile(context: Context) = File(context.noBackupFilesDir, ICON_SCALE_FILE)

    fun iconScale(context: Context): Float = runCatching {
        iconScaleFile(context).takeIf(File::isFile)?.readText(Charsets.UTF_8)?.toFloat()
            ?.takeIf { it in MIN_ICON_SCALE..MAX_ICON_SCALE }
    }.getOrNull() ?: DEFAULT_ICON_SCALE

    @Synchronized
    fun setIconScale(context: Context, value: Float) {
        require(value in MIN_ICON_SCALE..MAX_ICON_SCALE) { "底栏图标大小超出范围" }
        val atomic = AtomicFile(iconScaleFile(context))
        val output = atomic.startWrite()
        try {
            output.write(value.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (failure: Throwable) {
            atomic.failWrite(output)
            throw failure
        }
    }

    fun state(context: Context): Set<String> = BilibiliSkinParts.decode(
        runCatching { file(context).takeIf(File::isFile)?.readText(Charsets.UTF_8) }.getOrNull())

    fun enabled(context: Context, part: String): Boolean =
        BilibiliSkinParts.enabled(state(context), part)

    fun enabledForAsset(context: Context, asset: String): Boolean {
        val part = BilibiliSkinParts.partFor(asset) ?: return true
        return enabled(context, part)
    }

    @Synchronized
    fun setAll(context: Context, enabled: Set<String>) {
        val atomic = AtomicFile(file(context))
        val output = atomic.startWrite()
        try {
            output.write(BilibiliSkinParts.encode(enabled).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (failure: Throwable) {
            atomic.failWrite(output)
            throw failure
        }
    }

    @Synchronized
    fun set(context: Context, part: String, value: Boolean) {
        require(part in BilibiliSkinParts.ORDER) { "未知的皮肤部位" }
        val next = state(context).toMutableSet()
        if (value) next.add(part) else next.remove(part)
        setAll(context, next)
    }
}
