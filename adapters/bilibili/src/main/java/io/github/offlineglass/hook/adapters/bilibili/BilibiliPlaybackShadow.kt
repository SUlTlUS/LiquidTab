package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import android.view.ViewOutlineProvider
import io.github.offlineglass.config.GlassConfig

/** Native elevation projects beyond a tight control's own rectangular RenderNode. */
internal class BilibiliPlaybackShadow(private val view: View) {
    private val elevation = view.elevation
    private val outline = view.outlineProvider
    private val ambient = view.outlineAmbientShadowColor
    private val spot = view.outlineSpotShadowColor
    private var appliedElevation: Float? = null
    private var appliedColor: Int? = null

    fun update(config: GlassConfig, dark: Boolean) {
        val active = config.liquidGlassEnabled && !config.solidBarEnabled
        // Native projected shadows use elevation, not the material blur radius.
        // 24dp maps to a compact 4dp lift, retaining the user's zero/off setting.
        val lift = if (active) config.topGlass.shadowRadius / 6f * view.resources.displayMetrics.density else 0f
        val color = if (dark) 0x66000000 else 0x44000000
        if (view.outlineProvider !== ViewOutlineProvider.BACKGROUND) {
            view.outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        if (view.elevation != lift) view.elevation = lift
        if (view.outlineAmbientShadowColor != color) view.outlineAmbientShadowColor = color
        if (view.outlineSpotShadowColor != color) view.outlineSpotShadowColor = color
        appliedElevation = lift
        appliedColor = color
    }

    fun restore() {
        if (view.elevation == appliedElevation) view.elevation = elevation
        if (view.outlineProvider === ViewOutlineProvider.BACKGROUND) view.outlineProvider = outline
        if (view.outlineAmbientShadowColor == appliedColor) view.outlineAmbientShadowColor = ambient
        if (view.outlineSpotShadowColor == appliedColor) view.outlineSpotShadowColor = spot
        view.invalidateOutline()
    }
}
