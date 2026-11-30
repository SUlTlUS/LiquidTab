package io.github.offlineglass.ui

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import dev.liquidglass.GlassGlyphIcon
import dev.liquidglass.GlassGlyphs
import dev.liquidglass.ios27.*
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.config.SearchBlurMode
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.targets.TargetSpec
import kotlin.math.roundToInt

@Composable
internal fun GlassAppsPage(settings: ManagerSettings, padding: PaddingValues, actions: UiActions,
    entryTargetKey: String?, open: (String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val targets = remember(query, settings.appEnabled, settings.installedPackages) {
        AppCatalog.targets.filter { it.packageName in settings.installedPackages &&
            (query.isBlank() || it.displayName.contains(query, true) || it.packageName.contains(query, true))
        }.sortedBy { settings.appEnabled[it.packageName] == false }
    }
    AnimatedContent(entryTargetKey, modifier = Modifier.fillMaxSize(), transitionSpec = {
        val pushing = targetState != null
        (slideInHorizontally { if (pushing) it else -it } + fadeIn()) togetherWith
            (slideOutHorizontally { if (pushing) -it else it } + fadeOut())
    }, label = "glass-app-detail") { targetKey ->
        val target = AppCatalog.targets.firstOrNull { it.key == targetKey }
        if (target != null) GlassAppDetail(target, settings, padding, actions)
        else ManagerGlassList(padding, listState) {
            item("search") { ManagerGlassSection {
                Ios27TextFieldRow("搜索应用或包名", query, { query = it })
            } }
            if (targets.isEmpty()) item("empty") { ManagerGlassSection {
                Ios27ListRow(if (query.isBlank()) "未发现已安装的适配应用" else "没有匹配的应用",
                    subtitle = if (query.isBlank()) "安装此构建项支持的应用后，会在这里显示。" else "试试应用名称或包名。")
            } }
            items(targets, key = { it.packageName }) { app ->
                ManagerGlassSection {
                    Ios27ListRow(app.displayName, subtitle = app.packageName,
                        leading = { AppIcon(app.packageName, app.displayName) },
                        trailing = { ManagerGlassToggle("启用 ${app.displayName}", settings.appEnabled[app.packageName] != false) {
                            actions.setAppEnabled(app.packageName, it)
                        } }, onClick = { focus.clearFocus(); open(app.key) })
                }
            }
        }
    }
}

@Composable
private fun GlassAppDetail(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val labels = entryLabels(target.key, settings)
    val visibleCount = labels.indices.count { config.hiddenMask and (1 shl it) == 0 }
    ManagerGlassList(padding) {
        if (target.supportsPageHookSwitches) item("page-hooks") { ManagerGlassSection(title = "页面适配",
            footer = if (target.supportsPlaybackHookSwitch) "关闭后恢复对应页面的原生样式；不影响底栏导航和视频下方广告隐藏。"
                else "关闭后恢复原生顶栏及顶部内容布局；底栏保持独立。") {
            Ios27ListRow("顶栏", subtitle = if (target.supportsHomeFollowingHookSwitches) "首页和关注页的顶栏效果总开关"
                else if (target.supportsPlaybackHookSwitch) "首页、分区和动态页的顶栏效果"
                else "首页及已适配页面的顶栏玻璃和顶部渐变模糊",
                trailing = { ManagerGlassToggle("顶栏", config.pageHooks.topBar) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(topBar = value)))
                } })
            if (target.key == "bilibili") {
                Ios27ListRow("玻璃底栏", subtitle = "关闭后使用哔哩哔哩原生底栏，可继续换肤。重启哔哩哔哩后生效。",
                    trailing = { ManagerGlassToggle("玻璃底栏", config.pageHooks.bottomBar) { value ->
                        actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(bottomBar = value)))
                    } })
            }
            if (target.supportsHomeFollowingHookSwitches) {
                Ios27ListRow("首页", subtitle = "首页推荐、分区等页面的顶栏玻璃和渐进模糊",
                    trailing = { ManagerGlassToggle("首页", config.pageHooks.homeTopBar, config.pageHooks.topBar) { value ->
                        actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(homeTopBar = value)))
                    } })
                Ios27ListRow("关注页", subtitle = "关注页顶栏玻璃和渐进模糊",
                    trailing = { ManagerGlassToggle("关注页", config.pageHooks.followingTopBar, config.pageHooks.topBar) { value ->
                        actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(followingTopBar = value)))
                    } })
            }
            if (target.supportsPlaybackHookSwitch) Ios27ListRow("播放页", subtitle = "播放页标签、弹幕输入、评论输入及返回顶部效果",
                trailing = { ManagerGlassToggle("播放页", config.pageHooks.playback) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(playback = value)))
                } })
            if (target.supportsListenPlayerHookSwitch) Ios27ListRow("播放器", subtitle = "将「听视频」接入底栏，关闭后恢复原生浮窗",
                trailing = { ManagerGlassToggle("播放器", config.pageHooks.listenPlayer) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(listenPlayer = value)))
                } })
            if (target.supportsSearchHookSwitch) Ios27ListRow("搜索页", subtitle = "搜索页顶栏胶囊、分类筛选及渐进模糊效果",
                trailing = { ManagerGlassToggle("搜索页", config.pageHooks.search) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(search = value)))
                } })
            if (target.supportsFavoritesHookSwitch) Ios27ListRow("收藏夹页", subtitle = "收藏夹页双行胶囊顶栏、渐进模糊及列表延伸效果",
                trailing = { ManagerGlassToggle("收藏夹页", config.pageHooks.favorites) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(favorites = value)))
                } })
        } }
        if (target.key == "bilibili") item("search-blur") { ManagerGlassSection(
            title = "顶栏渐进模糊",
            footer = "适用于首页、关注页、搜索页和收藏夹页。ColorOS 模糊不可用时，自动回退到软件模糊。",
        ) {
            val blur = config.searchBlur
            for (mode in SearchBlurMode.entries) {
                val label = when (mode) {
                    SearchBlurMode.COLOR_OS -> "ColorOS"
                    SearchBlurMode.SKETCH -> "软件模糊"
                }
                Ios27ListRow(label, disclosure = false,
                    modifier = Modifier.semantics { selected = blur.mode == mode },
                    trailing = {
                        if (blur.mode == mode) {
                            GlassGlyphIcon(GlassGlyphs.check, LocalIos27PageColors.current.accent, Modifier.size(20.dp))
                        } else Spacer(Modifier.size(20.dp))
                    },
                    onClick = {
                        if (blur.mode != mode) actions.setAppConfig(target.packageName,
                            config.copy(searchBlur = blur.copy(mode = mode)))
                    })
            }
            GlassSettingSlider("模糊强度", blur.strengthPercent.toFloat(), 0f..100f, "%") { value ->
                actions.setAppConfig(target.packageName,
                    config.copy(searchBlur = blur.copy(strengthPercent = value.roundToInt())))
            }
        } }
        item("entries") { ManagerGlassSection(title = "底栏入口",
            footer = "至少保留一个入口。关闭后移除对应图标、文字和触控入口；重新打开应用后生效。") {
            if (labels.isEmpty()) Ios27ListRow("暂无可配置入口", subtitle = "打开目标应用后可读取其导航信息。")
            else Ios27ListRows(labels.indices.toList()) { index ->
                val checked = config.hiddenMask and (1 shl index) == 0
                val canChange = !checked || visibleCount > 1
                Ios27ListRow(labels[index],
                    subtitle = if (!canChange) "最后一个入口，保持显示" else if (checked) "显示图标、文字和触控入口" else "入口已关闭",
                    trailing = { ManagerGlassToggle(labels[index], checked, canChange) { value ->
                        val mask = if (value) config.hiddenMask and (1 shl index).inv() else config.hiddenMask or (1 shl index)
                        actions.setAppConfig(target.packageName, config.copy(hiddenMask = mask))
                    } })
            }
        } }
    }
}
