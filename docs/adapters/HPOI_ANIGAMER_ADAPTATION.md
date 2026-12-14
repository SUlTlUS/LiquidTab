# Hpoi / 動畫瘋模板适配证据（2026-11-04）

本次仅检查用户指定安装包，未安装、启动或操作设备。模板共享 Sketch 27 / MeloX 材质、生命周期和配置；新适配目录只保存导航结构、原生动作及选中态差异。版本号仅记录证据，不参与运行时启用条件。

## 输入与工具

| 输入 | 包名 / 版本 | SHA-256 |
| --- | --- | --- |
| `Hpoi.apk` | `net.hpoi` / `2.43` (`200135`) | `953b7f27b2c3033d773abb77a14df79c41b793c5284f4e15ed4cc796b427ef70` |
| `動畫瘋_1.19.7.2.apks` | `tw.com.gamer.android.animad` / `1.19.7.2` (`438`) | `6b18055d4e7d49de478cab8be4475343f33eddfaf6001830b1b4edcffe540ccd` |
| 上述 APKS 的 `base.apk` | 同上 | `983ff787db38d82b9328bf8768b38d7726290bd6c5dc0a0a997019e929928876` |

REA `inspect_android_package` 返回 `capability_unavailable`：本机没有配置 `REA_JADX_MCP_JAR`。未修改 REA 配置，改用已安装 JADX 1.5.5 和 Android SDK aapt2 37.0.0。包名与版本来自 aapt2；资源和方法来自本地 JADX。相关临时输出位于 `.tmp/media-adaptation/`。这些是静态证据，不是实机运行结果。

## Hpoi

- `resources/res/layout/activity_main.xml`：`net.hpoi.ui.common.MainActivity` 的主界面含 `BottomNavigationView`，资源 ID 为 `nav_view`，菜单为 `bottom_nav_menu`。
- 菜单依次为 `navigation_home`、`navigation_item`、`navigation_album`、`navigation_discovery`、`navigation_user`；显示标题来自原生菜单，分别为首页、资料库、相册、商城、我的。
- `MainActivity.initView()` 将 `nav_view` 绑定到 `NavigationUI.setupWithNavController`，另外注册 `OnItemSelectedListener` 和 `OnItemReselectedListener`。适配通过原生菜单项 View 的 `performClick()` 进入现有回调，保留原生路由、登录判断和重选行为。
- `text_nav_bottom.xml` 使用 `state_checked`；选中态读取原生 `MenuItem.isChecked`，不假定点击必定切页。原生图标、文字和角标进入共享绘制路径。
- 运行时要求精确类、`nav_view` ID、`getMenu()` 签名及实际菜单项 View；失败时不使用通用猜测匹配其他底部控件。

## 動畫瘋

- `resources/res/layout/activity_animad.xml`：手机主页 `AnimadActivity` 含 `com.aurelhubert.ahbottomnavigation.AHBottomNavigation`，ID 为 `bottom_navigation`，与 `bottom_bar_shadow` 同属底部 LinearLayout。
- `bottom_navigation_menu.xml` 的四项依次为首頁、所有動畫、觀看紀錄、我的動畫。TV 版另有 Compose Activity，本次不接管 TV 导航。
- `AHBottomNavigation.getItemsCount()` 返回原生条目数量，`getCurrentItem()` 返回已提交索引；`setCurrentItem(int)` 调用内部 `c/e`，这两个方法先调用 `onTabSelected`，返回允许后才提交索引。适配通过该原生入口派发动作。
- `AnimadActivity.onTabSelected(int, boolean)`：重选调用 `scrollPageToTop()`；未登录点击索引 2 或 3 时进入原生登录且返回 false。适配持续读取原生索引，不在动作派发时强制提交所点位置。
- 条目结构来自 `bottom_navigation_item.xml` / `bottom_navigation_small_item.xml`；运行时确认同一行包含与原生数量一致的条目容器。精确类、ID、方法或条目结构缺失时保留原生界面。
- 独立的 `bottom_bar_shadow` 在宿主存续期间隐藏，解绑时恢复原 alpha；导航图标、文字与角标由共享原生槽位投影保留。
- `AHBottomNavigation.a()` 的指令转写确认内部有独立背景 View 和条目 LinearLayout；选中分支会重写外层背景。截图只绘制已验证的原生条目行，避免将不透明背景绘入玻璃槽位。Hpoi 同样只捕获菜单条目行。

## 验证范围

目录/注册表/作用域检查 `python tools/verify-adapter-workspaces.py` 已通过。编译、单元测试和最终签名包核验由本次合并构建执行，不能以本报告代替构建结果。

仍需设备验收：首次进入与返回主页、四/五个原生槽位点击和重选、登录拒绝后的选中态、日夜主题、角标、隐藏部分槽位、配置关闭后的原生还原，以及播放页/二级页不出现底栏。JADX 对部分方法只给出指令转写或反编译警告；本次只依赖上述可核对的菜单、方法入口及分支，不将反编译警告当作运行故障。
