# 底栏胶囊采样与高光组件库更新

日期：2026-11-07。来源聊天：[修复 27 底栏胶囊拖动采样](codex://threads/01a1af03-88d1-7963-b963-8a304caba06c)。按该聊天最后确认的状态更新。

## 同步内容

- 27 外层底栏保留 Track 高光。隐藏采样层只在已有按压／拖动进度 `p > 0.001f` 时录入同一高光，静止内层胶囊不采到它。
- 保留来源聊天撤回额外捕获高度、按压缩放修改后的几何与交互。
- 26 底栏、搜索和迷你播放器共用胶囊轮廓法线修复。MeloX 外层高光强度对齐通用配置为 `1f`。
- 26 对应高光关闭常亮底描边和固定副光，保留随倾斜变化的主光及平方响应。最后撤回的亮段范围限制与扩亮曲线不纳入。

## 接入方式

本项目继续依赖 `dev.liquidglass:liquidglass-ui:2.0.1`，本地仓库为相邻 `liquidglass_sketch/dist/maven`。重新执行组件库 `packageLibrary`，不修改库源码、基线、依赖坐标或 APK 版本。

宿主底栏由 `common/src/melox/java/io/github/offlineglass/hook/Sketch27TabBar.kt` 转接到公开 `GlassTabBar`；管理页 `ManagerGlassBottomBar.kt` 也使用该入口。实际绘制来自发布的 navigation/core AAR，不复制修复到本项目未参与当前构建的旧 `melox-tabbar/` 源码。

本次消费组件库当前完整工作区的发布产物，包含其已有修复。保留 LiquidTab 工作区既有未提交内容；仅交付 `all` 合并版。

## 来源核对

以相邻库 `docs/tabbar-highlight-restore-range-changes.json` 最终记录为准，核对全部 5 个文件的 SHA-256，其中 4 个运行源码还与重新发布的 sources JAR 逐字节比对：

- `GyroscopeHighlight.kt`
- `HighlightStyle.kt`
- `HighlightModifier.kt`
- `MeloXBackdropComponents.kt`
- 测试源码 `Ios27DockBodyTest.kt`（仅核对最终记录，未运行库测试）

历史采样修复记录为 `docs/tabbar-track-rim-capture-changes.json` 和 `docs/tabbar-track-rim-capture.md`；其中共同文件后来有高光修正，最终哈希以最后的 restore-range 记录为准。

通过 Gradle `allReleaseRuntimeClasspath` 解析并核对实际文件，三个模块均为 `2.0.1`：

| 模块 | AAR SHA-256 |
| --- | --- |
| core | `eede9348dc3e6511ee2678eca9d63dfc33ab6851c83b7c54cce0cd0c5cbb03db` |
| navigation | `ec4fb39924c401d0fd6fe7b69daeada09c35a504c4a1e54a6cd290ce27dea04d` |
| UI | `0ec1523c885a3f33b78b5bdb99ac627114ca70da6db7c4728133447947b5d1d1` |

## 验证与交付

- 组件库 `packageLibrary` 成功；未运行库测试、Lint 或设备交互。
- LiquidTab `:app:compileAllDebugKotlin :app:testAllDebugUnitTest` 成功，42 个测试套件共 153 项，失败、错误及跳过均为 0。
- 本机使用已缓存 Gradle 9.7.1 与 Android Studio JBR；未修改仓库 Wrapper。
- `tools/build-signed-release.ps1 -Flavor all -Offline`（指定本机 Gradle 路径）完成真正的 Release 重建，未使用 `-SkipBuild`。保留 R8 优化、混淆及资源裁剪。
- apksigner、历史签名证书 SHA-256 一致性、zipalign 16 KiB、适配身份／权限／作用域／隔离及字体预算检查全部通过。

未自动安装设备，真实明暗主题、静止、按压、拖动高光及背景透视仍需用户验收。

- APK：`dist/signed-release-20261107-000345-058/LiquidTab-1.0.0-all-release.apk`。
- 同目录保留 `SHA256SUMS.txt`、`all-mapping.txt`、`SUCCESS.txt`、依赖指纹、源码核对、测试汇总、构建日志及本说明副本 `RELEASE-NOTES.md`。
- 可追溯的源码与消费依赖指纹另存于 `TABBAR_HIGHLIGHT_UPDATE_20261107.json`。
