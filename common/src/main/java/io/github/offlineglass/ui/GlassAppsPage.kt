package io.github.offlineglass.ui

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import dev.liquidglass.ios27.*
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.targets.TargetSpec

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
        if (target.supportsPageHookSwitches) item("page-hooks") { ManagerGlassSection(title = "页面 Hook",
            footer = if (target.supportsPlaybackHookSwitch) "关闭后恢复对应页面的原生样式；不影响底栏和视频下方广告隐藏。"
                else "关闭后恢复原生顶栏及顶部内容布局；底栏保持独立。") {
            Ios27ListRow("顶栏 Hook", subtitle = if (target.supportsPlaybackHookSwitch) "首页、分区和动态页的顶栏效果"
                else "首页及已适配页面的顶栏玻璃和顶部渐变模糊",
                trailing = { ManagerGlassToggle("顶栏 Hook", config.pageHooks.topBar) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(topBar = value)))
                } })
            if (target.supportsPlaybackHookSwitch) Ios27ListRow("播放页 Hook", subtitle = "播放页标签、弹幕输入、评论输入及返回顶部效果",
                trailing = { ManagerGlassToggle("播放页 Hook", config.pageHooks.playback) { value ->
                    actions.setAppConfig(target.packageName, config.copy(pageHooks = config.pageHooks.copy(playback = value)))
                } })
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
