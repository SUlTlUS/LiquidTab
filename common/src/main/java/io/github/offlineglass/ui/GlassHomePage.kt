package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.liquidglass.ios27.*
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.targets.AppCatalog
import java.text.DateFormat
import java.util.Date

@Composable
internal fun GlassHomePage(settings: ManagerSettings, padding: PaddingValues, open: (ManagerHomeSubpage) -> Unit) {
    val installed = AppCatalog.targets.filter { it.packageName in settings.installedPackages }
    val enabledCount = installed.count { settings.appEnabled[it.packageName] != false }
    val activeRecently = settings.lastActiveTime > 0L && System.currentTimeMillis() - settings.lastActiveTime in 0 until 600_000L
    ManagerGlassList(padding) {
        item("status") {
            ManagerGlassSection {
                Ios27ListRow(if (activeRecently) "模块正在工作" else "模块已就绪",
                    subtitle = if (activeRecently) "最近作用于 ${settings.lastActivePackage}" else "在 LSPosed 中启用作用域后生效",
                    leading = { ManagerHomeLeadingIcon(if (activeRecently) Icons.Default.CheckCircle else Icons.Default.OfflineBolt) })
            }
        }
        item("counts") {
            ManagerGlassSection(title = "应用概览") {
                Ios27ListRows(listOf("已安装的适配应用" to installed.size, "已启用" to enabledCount)) { (title, count) ->
                    Ios27ListRow(title, detail = count.toString())
                }
            }
        }
        if (settings.lastActiveTime > 0L) item("last-active") {
            GlassSettingNote("最近活动：${DateFormat.getDateTimeInstance().format(Date(settings.lastActiveTime))}")
        }
        item("community") {
            ManagerGlassSection {
                Ios27ListRows(listOf(ManagerHomeSubpage.DONATION, ManagerHomeSubpage.ACKNOWLEDGEMENTS)) { page ->
                    Ios27ListRow(if (page == ManagerHomeSubpage.DONATION) "请作者喝杯咖啡" else "致谢",
                        subtitle = if (page == ManagerHomeSubpage.DONATION) "如果 LiquidTab 对你有帮助，欢迎支持作者" else "查看本模块使用的开源项目与依赖",
                        leading = { ManagerHomeLeadingIcon(if (page == ManagerHomeSubpage.DONATION) Icons.Default.Coffee else Icons.Default.LocalFlorist) },
                        onClick = { open(page) })
                }
            }
        }
        item("about") {
            ManagerGlassSection(title = "关于") {
                Ios27ListRows(listOf(0, 1)) { index ->
                    if (index == 0) Ios27ListRow("LiquidTab ${BuildConfig.VERSION_NAME}",
                        subtitle = "LSPosed API 82+ · Android 15+", leading = { ManagerHomeLeadingIcon(Icons.Outlined.Info) })
                    else Ios27ListRow("离线与隐私", subtitle = "模块没有网络权限；所有设置、状态和渲染数据都留在设备本地。",
                        leading = { ManagerHomeLeadingIcon(Icons.Default.CloudOff) })
                }
            }
        }
    }
}

@Composable
internal fun GlassHomeSubpage(page: ManagerHomeSubpage, padding: PaddingValues) {
    val uriHandler = LocalUriHandler.current
    ManagerGlassList(padding) {
        when (page) {
            ManagerHomeSubpage.DONATION -> {
                item("donation") { ManagerGlassSection {
                    Column(Modifier.padding(16.dp)) { DonationQrImage(); GlassSettingNote("感谢你的支持") }
                } }
                item("author") { ManagerGlassSection {
                    Ios27ListRow("跳转作者酷安主页", subtitle = "在酷安查看作者主页与项目动态",
                        onClick = { uriHandler.openUri(AUTHOR_COOLAPK_URL) })
                } }
            }
            ManagerHomeSubpage.ACKNOWLEDGEMENTS -> {
                item("thanks") { GlassSettingNote("感谢以下开源项目为 LiquidTab 提供基础能力。") }
                item("dependencies") { ManagerGlassSection {
                    Ios27ListRows(listOf(
                        "LiquidGlass Sketch" to "组件库 2.0.0：27 风格页面、标签栏、玻璃控件与多级 Popup 菜单",
                        "AndroidX Jetpack Compose" to "Activity、Animation、Foundation、Material、UI 与 Tooling",
                        "AndroidX Navigation" to "Navigation 3 与 NavigationEvent",
                        "AndroidX Graphics Shapes" to "连续曲线与几何形状支持",
                        "Miuix KMP" to "配色主题与界面基础支持",
                        "LSPosed HiddenApiBypass" to "隐藏 API 访问兼容层",
                        "LSPosed API" to "编译期接口桩与运行时模块接口",
                    )) { (title, summary) -> Ios27ListRow(title, subtitle = summary) }
                } }
            }
            ManagerHomeSubpage.NONE -> Unit
        }
    }
}
