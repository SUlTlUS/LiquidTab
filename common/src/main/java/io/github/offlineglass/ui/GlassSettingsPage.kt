package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.liquidglass.*
import io.github.offlineglass.config.ManagerSettings

/** Settings use the same component-library theme and surfaces as the home and app pages. */
@Composable
internal fun GlassSettingsPage(
    settings: ManagerSettings, padding: PaddingValues, actions: UiActions,
    bottomAnchor: GlassPopupAnchor, topAnchor: GlassPopupAnchor,
    bottomFocus: FocusRequester, topFocus: FocusRequester,
    bottomMenuMounted: Boolean, topMenuMounted: Boolean,
    openStyleMenu: (Boolean) -> Unit,
) {
        ManagerGlassList(padding) {
            item("bottom-bar") {
                GlassSettingGroup("底栏") {
                    GlassSettingSwitch("液态玻璃", "关闭后使用毛玻璃底栏。", settings.liquidGlassEnabled) {
                        if (it) actions.setSolidBarEnabled(false)
                        actions.setLiquidGlassEnabled(it)
                    }
                    BarStylePopupRow("底栏风格", settings.glass.bottomBarStyle.title,
                        bottomAnchor, bottomFocus, bottomMenuMounted) { openStyleMenu(false) }
                    GlassSettingNote(if (settings.liquidGlassEnabled)
                        "默认使用 iOS 27。切换整个底栏的材质、底色、轮廓与高光；顶部玻璃保持独立。"
                        else "已保存底栏风格。当前为毛玻璃模式，开启液态玻璃后显示完整风格。")
                }
            }
            item("manager-appearance") {
                GlassSettingGroup("界面") {
                    GlassSettingSwitch("动态配色", "沿用系统壁纸的强调色。", settings.dynamicColor, actions.setDynamicColor)
                }
            }
            item("top-bar") {
                GlassSettingGroup("顶栏") {
                    BarStylePopupRow("顶栏风格", settings.glass.topGlass.style.title,
                        topAnchor, topFocus, topMenuMounted) { openStyleMenu(true) }
                    GlassSettingNote("切换顶部玻璃的整体风格，与底栏独立。保存后重新打开目标应用生效。")
                }
            }
            item("legacy-view-controls") {
                GlassSettingGroup("更多外观") {
                    GlassSettingNote("以下参数仅对支持自定义绘制的界面生效，不影响当前底栏。")
                    GlassSettingSwitch("经典导航键间距", "增大底部预留间距。", settings.glass.classicNavigation) {
                        actions.setGlassConfig(settings.glass.copy(classicNavigation = it))
                    }
                    GlassSettingSwitch("纯色表面", "使用不透明背景，并暂时关闭液态玻璃。", settings.solidBarEnabled, actions.setSolidBarEnabled)
                    GlassSettingSwitch("描边", "显示玻璃表面的边框。", settings.outlineEnabled, actions.setOutlineEnabled)
                    GlassSettingSlider("模糊半径", settings.glass.blurRadius, 0f..16f, "dp") {
                        actions.setGlassConfig(settings.glass.copy(blurRadius = it))
                    }
                    GlassSettingSlider("高度", settings.glass.barHeight, 56f..64f, "dp") {
                        actions.setGlassConfig(settings.glass.copy(barHeight = it))
                    }
                    GlassSettingSlider("深色描边强度", settings.glass.darkBarHighlightStrength * 100f, 50f..170f, "%") {
                        actions.setGlassConfig(settings.glass.copy(darkBarHighlightStrength = it / 100f))
                    }
                }
            }
        }
}

@Composable
internal fun GlassSettingGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    ManagerGlassSection(title = title, content = content)
}

@Composable
internal fun GlassSettingNote(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun GlassSettingSwitch(title: String, summary: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ManagerGlassToggle(title, checked, change = change)
    }
}

@Composable
internal fun GlassSettingSlider(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, suffix: String = "",
    change: (Float) -> Unit,
) {
    var localValue by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    val latestChange by rememberUpdatedState(change)
    LaunchedEffect(value) { if (!dragging) localValue = value.coerceIn(range) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text("%.1f%s".format(localValue, suffix), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        GlassSlider(value = localValue, onValueChange = { dragging = true; localValue = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = title },
            valueRange = range, onValueChangeFinished = {
                dragging = false
                if (localValue != value) latestChange(localValue)
            })
    }
}
