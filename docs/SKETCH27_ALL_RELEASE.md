# Sketch 27 标签栏与 all 合并构建

日期：2026-11-03。

后续设置页重构与底栏独立 26/27 高光配置见 [组件库设置页](SETTINGS_COMPONENT_LIBRARY.md)，最新交付以该记录为准。

## 实现

- 所有注入宿主通过 `common/.../Sketch27TabBar.kt` 使用 `dev.liquidglass.GlassTabBar`，固定 `GlassStandard.Ios27`。管理页 Material/Miuix 两种外观使用同一组件及独立背景采样层。
- 依赖相邻 `liquidglass_sketch/dist/maven` 的 `dev.liquidglass:liquidglass-ui:2.0.0`，由 Maven 元数据引入唯一的 navigation/core 实现。旧 `melox-tabbar` 和 `sketch-interaction` 本地源码保留，但退出 Gradle 构建，避免重复类。
- 原生标签顺序、点击、选中态、图标、哔哩哔哩皮肤内容、网易云播放条及 MX 播放动作继续由宿主桥接。旧几何/高光参数不覆盖新的 27 标准。
- MX 复用库原有 `showSearchButton` / `onSearchClick` / `searchEnabled`。本轮库扩展只补充独立键图标/名称、显隐动画、主栏动作槽位、文字开关与皮肤绘制透传；没有另建独立键渲染实现。
- 组件库改动记录位于相邻项目 `docs/liquidtab-integration-changes.json`；未改冻结基线及光学核心源码。上游库已重新执行 `packageLibrary`，测试源码增加宿主索引覆盖；按该库现行说明未执行其单测或真机交互。

## all 构建项

- 包名 `io.github.liquidtab.all`，新构建项版本 `1.0.0` / code `1`。
- 包含 bilibili、heybox、miyoushe、mxplayer、netease、taptap 六个实际适配；generic 是模板，不加入实际作用域。
- `bundles/all/build.properties` 管理身份；`generateCombinedSources` 从独立适配生成源码/资源并集和唯一注册表，输出位于 `app/build/generated/all/main`。
- 一个 `HookEntry` 根据实际宿主包选择适配；三处作用域均包含六个目标包。合并包有独立配置 authority，不自动迁移独立包设置。
- 依赖和 R8 规则取成员并集。各单应用构建与版本号保留，签名脚本不传 `-Flavor` 时同时覆盖独立包、generic 和 all。
- 使用合并包时，同一宿主只启用合并包或相应独立包之一，以免重复 Hook。

常规构建：`./tools/build-signed-release.ps1 -Flavor all`。
本机此次使用已安装的 Gradle 9.7.1（`-GradlePath`），并设置 `ANDROID_HOME` 为本机 Android SDK；项目 Wrapper 的 9.6.1 下载超时，未修改 Wrapper 版本。

## 验证

- 7 个独立变体：271 项现有 JVM 测试通过。
- all：92 项 JVM 测试通过，包含独立变体的全部 91 项不同测试及新增宿主注册表测试。已对照 XML 测试清单，缺失数为零。
- 适配结构回归：6 项通过；合并生成器：6 项通过，覆盖模板排除、三处作用域、唯一入口、资源冲突、Manifest 去重、独立 Intent Filter、移除成员后的清理和输出边界。
- 8 个 APK 均为 R8 优化、混淆和资源裁剪后的已签名 Release；apksigner、历史证书 SHA-256、zipalign 16 KiB、权限/身份/作用域/成员隔离、字体体积检查均通过。
- 对照每包 mapping 与 DEX 类定义，确认实际包含新 `GlassTabBar`、27 `ControlHighlightRenderer` 和宿主接入层；未发现重复类。
- 未安装设备，未执行真机视觉、拖拽、切页和性能验收。

## 产物

- 合并包：`dist/signed-release-20261103-211003-851/LiquidTab-1.0.0-all-release.apk`
- 原独立包：`dist/signed-release-20261103-210927-482/`
- 两个目录均保留 `SHA256SUMS.txt`、R8 mapping、`SUCCESS.txt` 与 `SKETCH27-VERIFICATION.json`。
