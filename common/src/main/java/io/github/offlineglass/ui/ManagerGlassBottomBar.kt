package io.github.offlineglass.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import com.zeaze.tianyinwallpaper.backdrop.Backdrop
import dev.liquidglass.GlassStandard
import dev.liquidglass.GlassEffects
import dev.liquidglass.GlassTab
import dev.liquidglass.GlassTabBar
import dev.liquidglass.GlassTabBarDefaults
import dev.liquidglass.GlassTheme
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.rendering.bottomBarGlassStandard

/** Manager and injected hosts share the selected complete tab-bar standard. */
@Composable
fun ManagerGlassBottomBar(
    selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit,
    selectedColor: Color,
    backdrop: Backdrop,
    containerColor: Color,
    liquidGlassEnabled: Boolean = true,
    barStyle: BottomBarStyle = BottomBarStyle.IOS27,
) {
    val pages = ManagerPage.entries
    val items = remember(pages) {
        pages.map { page ->
            GlassTab(page.title) { modifier, color, selected ->
                Icon(if (selected) page.selectedIcon else page.unselectedIcon,
                    contentDescription = null, modifier = modifier, tint = color)
            }
        }
    }
    val standard = bottomBarGlassStandard(barStyle)
    GlassTheme(standard = standard, effects = GlassEffects(),
        darkTheme = containerColor.luminance() < 0.5f, accentColor = selectedColor) {
        GlassTabBar(
            items = items,
            selectedIndex = pages.indexOf(selectedPage),
            onSelectedIndexChange = { pages.getOrNull(it)?.let(onSelectedPage) },
            modifier = Modifier.fillMaxWidth(), backdrop = backdrop,
            standard = standard, effects = GlassEffects(),
            layout = GlassTabBarDefaults.layout(compact = true, avoidNavigationBar = true),
            accentColor = selectedColor, frosted = !liquidGlassEnabled,
            fontFamily = FontFamily.Default,
        )
    }
}
