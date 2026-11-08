package io.github.offlineglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.zeaze.tianyinwallpaper.backdrop.backdrops.layerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberLayerBackdrop
import dev.liquidglass.*
import dev.liquidglass.ios27.*
import io.github.offlineglass.config.*
import io.github.offlineglass.targets.AppCatalog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One component-library UI; the saved palette preference still supplies its accent. */
@Composable
internal fun GlassManager(settings: ManagerSettings, selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit, actions: UiActions) {
    val dark = when (settings.colorMode) {
        ColorMode.SYSTEM -> isSystemInDarkTheme()
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
    }
    val accent = if (settings.uiMode == UiMode.MIUIX) MiuixTheme.colorScheme.primary else MaterialTheme.colorScheme.primary
    GlassTheme(standard = GlassStandard.Ios27, darkTheme = dark, accentColor = accent) {
        Ios27PageTheme(darkTheme = dark) {
            val pageColors = LocalIos27PageColors.current.copy(accent = MaterialTheme.colorScheme.primary)
            CompositionLocalProvider(LocalIos27PageColors provides pageColors) {
                GlassManagerContent(settings, selectedPage, onSelectedPage, actions, dark)
            }
        }
    }
}

@Composable
private fun GlassManagerContent(settings: ManagerSettings, selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit, actions: UiActions, dark: Boolean) {
    var homeName by rememberSaveable { mutableStateOf(ManagerHomeSubpage.NONE.name) }
    val home = ManagerHomeSubpage.entries.firstOrNull { it.name == homeName } ?: ManagerHomeSubpage.NONE
    var entryKey by rememberSaveable { mutableStateOf<String?>(null) }
    val entryTarget = AppCatalog.targets.firstOrNull { it.key == entryKey }
    var menuOpen by remember { mutableStateOf(false) }
    var menuMounted by remember { mutableStateOf(false) }
    var topMenu by remember { mutableStateOf(false) }
    val bottomAnchor = rememberGlassPopupAnchor()
    val topAnchor = rememberGlassPopupAnchor()
    val bottomFocus = remember { FocusRequester() }
    val topFocus = remember { FocusRequester() }
    val menuAnchor = if (topMenu) topAnchor else bottomAnchor
    val menuFocus = if (topMenu) topFocus else bottomFocus
    var restoreMenuFocus by remember { mutableStateOf(false) }
    LaunchedEffect(menuMounted) {
        if (!menuMounted && restoreMenuFocus) {
            menuFocus.requestFocus()
            restoreMenuFocus = false
        }
    }
    val back: (() -> Unit)? = when {
        selectedPage == ManagerPage.HOME && home != ManagerHomeSubpage.NONE -> ({ homeName = ManagerHomeSubpage.NONE.name })
        selectedPage == ManagerPage.APPS && entryKey != null -> ({ entryKey = null })
        else -> null
    }
    BackHandler(enabled = back != null && !menuMounted) { back?.invoke() }
    val select: (ManagerPage) -> Unit = { page ->
        if (page != ManagerPage.HOME) homeName = ManagerHomeSubpage.NONE.name
        if (page != ManagerPage.APPS) entryKey = null
        onSelectedPage(page)
    }
    val colors = LocalIos27PageColors.current
    val backdrop = rememberLayerBackdrop { drawRect(colors.page); drawContent() }
    Box(Modifier.fillMaxSize().background(colors.page)) {
        Scaffold(
            modifier = Modifier.fillMaxSize().then(if (menuMounted) Modifier.clearAndSetSemantics { } else Modifier),
            containerColor = colors.page,
            topBar = { ManagerCompactTopBar(
                title = when {
                    selectedPage == ManagerPage.HOME && home != ManagerHomeSubpage.NONE -> home.title
                    selectedPage == ManagerPage.APPS -> entryTarget?.displayName ?: selectedPage.title
                    else -> selectedPage.title
                }, onBack = back) },
            bottomBar = {
                if (selectedPage != ManagerPage.HOME || home == ManagerHomeSubpage.NONE) ManagerGlassBottomBar(
                    selectedPage, select, MaterialTheme.colorScheme.primary, backdrop, colors.page,
                    settings.liquidGlassEnabled, settings.glass.bottomBarStyle)
            },
        ) { padding ->
            val density = LocalDensity.current
            val blur = rememberManagerGradientTopBlurEffect(true,
                with(density) { (padding.calculateTopPadding() + 12.dp).toPx() }, density.density)
            // Record only the pages. Both popup and bottom bar are siblings of this capture.
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                ManagerPagePager(selectedPage, select, Modifier.fillMaxSize().graphicsLayer { renderEffect = blur }) { page ->
                    when (page) {
                        ManagerPage.HOME -> AnimatedContent(home, modifier = Modifier.fillMaxSize(), transitionSpec = {
                            val pushing = targetState != ManagerHomeSubpage.NONE
                            (slideInHorizontally { if (pushing) it else -it } + fadeIn()) togetherWith
                                (slideOutHorizontally { if (pushing) -it else it } + fadeOut())
                        }, label = "glass-home-detail") { route ->
                            if (route == ManagerHomeSubpage.NONE) GlassHomePage(settings, padding) { homeName = it.name }
                            else GlassHomeSubpage(route, padding)
                        }
                        ManagerPage.APPS -> GlassAppsPage(settings, padding, actions, entryKey) { entryKey = it }
                        ManagerPage.SETTINGS -> GlassSettingsPage(settings, padding, actions,
                            bottomAnchor = bottomAnchor, topAnchor = topAnchor,
                            bottomFocus = bottomFocus, topFocus = topFocus,
                            bottomMenuMounted = menuMounted && !topMenu, topMenuMounted = menuMounted && topMenu,
                            openStyleMenu = { topMenu = it; menuMounted = true; menuOpen = true })
                    }
                }
            }
        }
        GlassBackdropProvider(backdrop) {
            GlassMorphMenu(expanded = menuOpen, anchor = menuAnchor.bounds, dark = dark,
                actions = barStyleMenuActions(if (topMenu) settings.glass.topGlass.style.value else settings.glass.bottomBarStyle.value) {
                    actions.setGlassConfig(if (topMenu) settings.glass.copy(topGlass = TopGlassConfig(TopBarStyle.fromValue(it)))
                        else settings.glass.copy(bottomBarStyle = BottomBarStyle.fromValue(it)))
                },
                returnIntoSource = true,
                highlightStyle = GlassMenuHighlight.Ios27,
                onDismiss = { menuOpen = false }, onReturnComplete = {
                    restoreMenuFocus = menuMounted
                    menuMounted = false
                },
                sourceContent = {
                    BarStylePopupValue(if (topMenu) settings.glass.topGlass.style.title else settings.glass.bottomBarStyle.title)
                },
                sourceSurface = {
                    BarStylePopupValue(if (topMenu) settings.glass.topGlass.style.title else settings.glass.bottomBarStyle.title)
                })
        }
    }
}

internal fun barStyleMenuActions(selected: Int, select: (Int) -> Unit) = listOf(26, 27).map { value ->
    GlassMenuAction("iOS $value", selected = selected == value, onClick = { select(value) })
}
