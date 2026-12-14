package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.InputStream
import java.util.concurrent.Executors

internal object BilibiliLocalSkin {
    const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    val keys = setOf("head_bg", "head_tab_bg", "tail_bg", BilibiliSkinIcons.PUBLISH, BilibiliSkinIcons.PUBLISH_SELECTED) +
        BilibiliSkinIcons.normalIcons + BilibiliSkinIcons.selectedIcons

    /**
     * Settings are cached for rendering and refreshed from the host's files on a
     * worker thread. This keeps the theme UI and hook class loaders in sync
     * without performing file I/O from navigation draw/layout callbacks.
     */
    @Volatile private var cachedParts: Set<String> = BilibiliSkinParts.all()
    @Volatile private var cachedIconScale = BilibiliSkinPartsStore.DEFAULT_ICON_SCALE
    @Volatile private var lastSettingsRefreshAt = 0L
    @Volatile private var settingsGeneration = 0L
    @Volatile var partsRevision = 0
        private set
    private val settingsExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidTab-BilibiliSettings").apply { isDaemon = true }
    }

    /** Hot rendering paths read memory only; persisted settings are polled off the UI thread. */
    fun iconScale(): Float = cachedIconScale

    @Synchronized
    fun updateSettings(enabled: Set<String>, iconScale: Float) {
        if (iconScale !in BilibiliSkinPartsStore.MIN_ICON_SCALE..BilibiliSkinPartsStore.MAX_ICON_SCALE) return
        settingsGeneration++
        if (cachedParts != enabled) {
            cachedParts = enabled
            partsRevision++
        }
        cachedIconScale = iconScale
    }

    fun refreshSettingsAsync(context: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSettingsRefreshAt < 750L) return
        val generation: Long
        synchronized(this) {
            if (now - lastSettingsRefreshAt < 750L) return
            lastSettingsRefreshAt = now
            generation = settingsGeneration
        }
        val app = context.applicationContext ?: context
        settingsExecutor.execute {
            val enabled = BilibiliSkinPartsStore.state(app)
            val iconScale = BilibiliSkinPartsStore.iconScale(app)
            synchronized(this) {
                if (generation == settingsGeneration) {
                    if (cachedParts != enabled) {
                        cachedParts = enabled
                        partsRevision++
                    }
                    cachedIconScale = iconScale
                }
            }
        }
    }

    fun validateImages(images: Map<String, ByteArray>) {
        require(images.isNotEmpty() && images.keys.all { it in keys }) { "没有可用的皮肤素材" }
        images.forEach { (key, bytes) -> validateImage(key, bytes) }
    }

    private fun validateImage(key: String, bytes: ByteArray) {
        require(bytes.size in 1..MAX_IMAGE_BYTES) { "图片大小不受支持（$key）" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxPixels = if (key.startsWith("tail_icon_")) 262_144 else 4_194_304
        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= maxPixels &&
            bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp", "image/gif")) { "图片格式或尺寸不受支持（$key）" }
        requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "图片无法读取（$key）" }.recycle()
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
