# 长胶囊高光组件库更新 · 2026-11-04

后续截图反馈确认：该次更新覆盖了 Compose 按钮修复，但原生评论输入框桥接仍使用径向高光采样。后续修复见 [原生长胶囊高光修复](NATIVE_CAPSULE_HIGHLIGHT_FIX_20261104.md)，以下保留首次更新的实际验证范围。

## 更新范围

- 从相邻 `C:/IDE/Android/liquidglass_sketch` 当前工作区重新执行 `packageLibrary`，发布本地 `dist/maven`。不修改组件库源码或冻结基线。
- LiquidTab 已引用 `dev.liquidglass:liquidglass-ui:2.0.1`，本次消费同版本重新发布的产物，不修改组件库坐标或 APK 版本号，也不需要迁移接入代码。
- 发布的是组件库当前完整工作区产物，不是单独挑选高光补丁；保留其已有的 Popup 等变更。
- 只构建 `all` 合并版，保留工作区既有适配重构和其他未提交修改。

## 修复来源

上游记录：`docs/button-rim-player-tint-changes.json`。

独立 27 长按钮高光使用解析胶囊几何，避免将长胶囊路径转换为 64 个径向采样方向造成轮廓失真。`buttonLocalHighlightPill` 同时提供形变前坐标下的逆缩放，使高光与按钮材质、前景的按压和拖拽变换对应。

已核对该记录涉及的 8 个源文件哈希，全部与记录一致；发布的 UI sources JAR 中，`ButtonContour.kt`、`GlassControls.kt`、`SketchGlassBridge.kt`、`GlassEffects.kt` 也与当前修复源码完全一致。

## 实际消费的 AAR

通过 Gradle `allReleaseRuntimeClasspath` 解析并核对，三模块均为新发布仓库中的实际文件，未使用旧缓存：

| 模块（2.0.1） | SHA-256 |
| --- | --- |
| liquidglass-core | `38c462533fda2df790b199b0b2bdcd11dfdc83dcf3c407d5dfc12e325c3ec55c` |
| liquidglass-navigation | `721adf75eb67cdad02f7fdd764da6716e17ce292a29065873ccf374192dfa03e` |
| liquidglass-ui | `0ec1523c885a3f33b78b5bdb99ac627114ca70da6db7c4728133447947b5d1d1` |

## 已完成验证

- 组件库 `packageLibrary` 成功。未运行组件库测试、Lint 或设备交互。
- LiquidTab `:app:testAllDebugUnitTest` 成功：104 项测试，失败、错误和跳过均为 0。
- `tools/build-signed-release.ps1 -Flavor all -Offline` 完成重新构建，保留 R8 优化、混淆和资源裁剪。使用本机 Gradle 9.7.1；没有使用 `-SkipBuild`。
- 已签名 Release 的 apksigner、历史证书 SHA-256 一致性、zipalign 16 KiB、适配身份/作用域/隔离与字体体积检查全部通过。
- 未安装设备；长胶囊静止、按压、拖拽时的实际边缘高光仍需真机验收。

## 交付

- APK：`dist/signed-release-20261104-134249-605/LiquidTab-1.0.0-all-release.apk`。
- 同目录保存 `all-mapping.txt`、`SHA256SUMS.txt`、`SUCCESS.txt`、`LIBRARY-DEPENDENCIES.json`、`LIBRARY-SOURCE-VERIFICATION.json`、`TEST-SUMMARY.json`、测试与构建日志及本说明副本 `RELEASE-NOTES.md`。
