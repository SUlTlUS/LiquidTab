package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** Cross-classloader setting for the live Bilibili bottom navigation glyph scale. */
internal object BilibiliNavigationIconScaleStore {
    const val DEFAULT = 1.16f
    const val MIN = 0.80f
    const val MAX = 1.50f
    private const val FILE = "liquidtab-bilibili-navigation-icon-scale.txt"

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    fun get(context: Context): Float = runCatching {
        file(context).takeIf(File::isFile)?.readText(Charsets.UTF_8)?.toFloat()
            ?.takeIf { it.isFinite() && it in MIN..MAX }
    }.getOrNull() ?: DEFAULT

    @Synchronized
    fun set(context: Context, scale: Float) {
        require(scale.isFinite() && scale in MIN..MAX) { "底栏图标大小超出范围" }
        val atomic = AtomicFile(file(context))
        val output = atomic.startWrite()
        try {
            output.write(String.format(java.util.Locale.ROOT, "%.3f", scale).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (failure: Throwable) {
            atomic.failWrite(output)
            throw failure
        }
    }
}
