# 原生 View 高光修复 · 2026-11-04

## 问题与原因

用户截图中的哔哩哔哩评论输入长胶囊，边缘仍存在扁平、断续的高光。此前的组件库更新包含 Compose 独立按钮的解析胶囊修复，但原生 View 的接入路径不同：

`BilibiliCommentInputHooks / BilibiliCommentCompose → BilibiliTopBarGlass → NativeViewportGlass → NativeTopBar27 → NativeGlassControlSurface`。

旧桥接接口将已知的规则轮廓作为任意 `nativePath` 传给 `ControlHighlightRenderer`，仍启用 64 射线径向采样。因此仅重新发布原有组件库无法覆盖这个遗漏。

## 修复

- 组件库 `NativeGlassControlSurface` 增加浮点宽高的解析高光接口，直接描述规则轮廓，复用既有 Flutter 连续圆角曲线和高光 shader，不再启用径向轮廓采样。
- 轮廓保留真实浮点尺寸；只有 RenderNode 存储尺寸向上取整，避免尺寸取整后高光与裁切边缘偏移。
- `common/.../NativeTopBar27.kt` 统一改用该接口。原生前景、点击、输入与背景采样仍由既有宿主流程负责。
- 任意自定义 Path 的公开接口继续保留其轮廓语义。本项目已无调用它的原生 27 控件。
- 上游仅修改桥接文件、对应测试及变更记录；未修改光学核心、shader 或冻结基线。详情在相邻项目 `docs/native-control-highlight-changes.json`。

## 其他 View 的覆盖范围

此次修改位于共享渲染层，以下使用 `NativeViewportGlass` 的控件在 27 样式下统一使用解析高光：

- 哔哩哔哩：顶部控件、播放页头部按钮、播放标签及选中层、关注页选中层、动态页原生绘制按钮、评论输入框与表情键、返回顶部按钮。
- 网易云：主页面顶部的菜单、中央长条和右侧控件，以及页面顶部动作按钮和合并按钮组。
- Debug 原生 View 预览和动作演示也复用同一实现。

应用底栏与管理页底栏通过 `GlassTabBar` 使用组件库自己的高光路径，不经过上述原生 Path 桥接；保留的 26 View 高光采用另一套圆角矩形描边，也不使用该 64 射线分支。

## 验证范围

- 组件库 `packageLibrary` 成功，公开新接口已经发布到本地 Maven；版本保持 `2.0.1`。
- 已添加长条、圆形、圆角矩形、竖向控件的明暗主题解析路由、浮点边界及圆角钳制回归用例；`compileDebugUnitTestKotlin` 成功。按库项目现行指示，未执行库单元测试、Lint、验证脚本或设备交互。
- LiquidTab `:app:testAllDebugUnitTest` 成功：104 项，失败、错误和跳过均为 0。
- `allReleaseRuntimeClasspath` 的 UI、navigation、core 三模块指纹与重新发布的 AAR 一致；UI sources JAR 中桥接源码也与此次修复一致。
- `tools/build-signed-release.ps1 -Flavor all -Offline` 重新构建签名 Release 成功，保留 R8 优化、混淆和资源裁剪；apksigner、历史证书一致性、zipalign 16 KiB、适配身份/作用域/隔离和字体体积检查全部通过。
- 产物 R8 mapping 确认共享绘制路径调用新的 `lightingEffect(float,float,float,float,boolean)`；与上一包比较，`classes.dex` 已改变。
- 实际评论框、其他原生 View 的明暗主题、静止、按压和拖拽高光仍需真机验收；未自动安装。

## 交付

- `dist/signed-release-20261104-143531-039/LiquidTab-1.0.0-all-release.apk`，版本保持 `1.0.0-all`。
- 同目录保留 SHA-256 清单、R8 mapping、依赖指纹、修复源码核对、测试汇总、构建日志与本说明副本。
