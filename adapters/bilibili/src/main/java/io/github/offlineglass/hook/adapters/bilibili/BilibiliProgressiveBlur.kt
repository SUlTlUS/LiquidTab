package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Color
import android.graphics.RenderNode
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.SearchBlurConfig
import io.github.offlineglass.config.SearchBlurMode

/** Existing Bilibili callers keep the same API; the renderer is shared. */
internal typealias BilibiliProgressiveBlur = io.github.offlineglass.rendering.ProgressiveBackdropBlur

internal fun BilibiliProgressiveBlur.sampleForGlass(
    config: GlassConfig, refresh: Boolean = false, minimumHeight: Int = 0,
): RenderNode? = if (isShown && config.backdropCapture && !config.solidBarEnabled)
    sampleBackdrop(refresh, minimumHeight) else null

internal fun BilibiliProgressiveBlur.applyTopBlurConfig(config: SearchBlurConfig, dark: Boolean) {
    contentRevision = BilibiliNativeSkinHooks.generation()
    val sketch = config.mode == SearchBlurMode.SKETCH
    setStrength(config.strength)
    allowNative = !sketch
    val radius = if (sketch) 4f else 16f
    if (fallbackBlurDp != radius) fallbackBlurDp = radius
    flatFadeStart = if (sketch) .5f else 0f
    smoothFallbackFade = sketch || sampleVisibleContentOnly
    fallbackBackdropColor = if (sketch) {
        if (dark) 0xff17181a.toInt() else Color.WHITE
    } else null
}
