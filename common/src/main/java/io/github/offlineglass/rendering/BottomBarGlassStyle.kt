package io.github.offlineglass.rendering

import dev.liquidglass.GlassStandard
import io.github.offlineglass.config.BottomBarStyle

/** Material, shape, tint and highlight all resolve from this one standard. */
internal fun bottomBarGlassStandard(style: BottomBarStyle): GlassStandard = when (style) {
        BottomBarStyle.IOS26 -> GlassStandard.Ios26
        BottomBarStyle.IOS27 -> GlassStandard.Ios27
}
