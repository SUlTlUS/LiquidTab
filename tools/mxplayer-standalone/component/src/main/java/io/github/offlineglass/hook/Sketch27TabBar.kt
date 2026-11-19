package io.github.offlineglass.hook

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zeaze.tianyinwallpaper.backdrop.Backdrop
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.MeloXPanelDecoration
import com.lladlam.melox.ui.MeloXTabIcon
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import dev.liquidglass.*
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.rendering.bottomBarGlassStandard

/** Only translates host state. Geometry, optics and interaction belong to the component library. */
@Composable
internal fun Sketch27TabBar(
    selectedTab: AppTab,
    onTabSelected: (AppTab) -> Unit,
    backdrop: Backdrop,
    tabs: List<AppTab>,
    modifier: Modifier = Modifier,
    minimized: Boolean = false,
    frostedGlass: Boolean = false,
    automaticTone: Boolean = true,
    labels: Map<AppTab, String> = emptyMap(),
    icons: Map<AppTab, MeloXTabIcon> = emptyMap(),
    fontFamily: FontFamily = FontFamily.Default,
    hasMedia: Boolean = false,
    showSearch: Boolean = false,
    animateSearchVisibility: Boolean = false,
    accentColor: Color,
    barStyle: BottomBarStyle = BottomBarStyle.IOS27,
    showLabels: Boolean = true,
    tabContents: Map<AppTab, MeloXTabIcon> = emptyMap(),
    panelDecoration: MeloXPanelDecoration? = null,
    bottomMarginOverride: Dp? = null,
    actionTabs: Set<AppTab> = emptySet(),
    miniPlayer: @Composable (Float) -> Unit = {},
) {
    if (tabs.isEmpty()) return
    val items = tabs.map { tab ->
        GlassTab(labels[tab] ?: if (tab.titleRes != 0) stringResource(tab.titleRes) else tab.name,
            icons[tab] ?: defaultTabIcon(tab))
    }
    val dark = isMeloXDarkTheme()
    val standard = bottomBarGlassStandard(barStyle)
    GlassTheme(standard = standard, effects = GlassEffects(), darkTheme = dark, accentColor = accentColor) {
        GlassTabBar(
            items = items,
            selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
            onSelectedIndexChange = { index -> tabs.getOrNull(index)?.let(onTabSelected) },
            modifier = modifier, backdrop = backdrop,
            standard = standard, effects = GlassEffects(),
            layout = GlassTabBarDefaults.layout(showSearchButton = showSearch, avoidNavigationBar = true).let { layout ->
                bottomMarginOverride?.let { layout.copy(bottomMargin = it) } ?: layout
            },
            accentColor = accentColor, collapsed = minimized, frosted = frostedGlass,
            adaptToBackground = automaticTone, fontFamily = fontFamily,
            searchSelected = selectedTab == AppTab.Search,
            onSearchClick = { onTabSelected(AppTab.Search) },
            searchItem = GlassTab(labels[AppTab.Search] ?: stringResource(AppTab.Search.titleRes),
                icons[AppTab.Search] ?: defaultTabIcon(AppTab.Search)),
            showLabels = showLabels, panelDecoration = panelDecoration,
            actionIndices = tabs.indices.filter { tabs[it] in actionTabs }.toSet(),
            animateSearchVisibility = animateSearchVisibility,
            itemContent = if (tabContents.isEmpty()) null else { index, color, selected ->
                tabContents[tabs[index]]?.invoke(Modifier.fillMaxSize(), color, selected)
            },
            player = if (hasMedia) miniPlayer else null,
        )
    }
}

private fun defaultTabIcon(tab: AppTab): MeloXTabIcon = { modifier, color, selected ->
    if (tab == AppTab.Home) {
        Icon(painterResource(com.lladlam.melox.R.drawable.melox_home_tab), null, modifier, tint = color)
    } else {
        MeloXSymbolIcon(
            symbol = when (tab) {
                AppTab.Explore -> MeloXSymbol.Explore
                AppTab.Library -> MeloXSymbol.Library
                AppTab.Podcasts -> MeloXSymbol.RadioWaves
                AppTab.Downloads -> MeloXSymbol.Download
                AppTab.Cloud -> MeloXSymbol.Storage
                AppTab.Settings -> MeloXSymbol.Settings
                else -> MeloXSymbol.Search
            },
            modifier = modifier, color = color,
            variant = if (selected) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular,
        )
    }
}
