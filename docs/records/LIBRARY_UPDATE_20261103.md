# 组件库更新 · 2026-11-03

## 来源与范围

- 从相邻 `C:/IDE/Android/liquidglass_sketch` 当前工作区执行 `packageLibrary`，重新发布到 `dist/maven`。
- 上游版本号仍为 `2.0.0`。本次使用该版本的新产物，不虚增库版本或各 APK 版本。
- 三个模块仍为单向依赖的 UI / navigation / core，不引入第二份运行核心，不覆盖上游源码或冻结基线。
- 沿用管理页、应用页、设置页、底栏独立高光及多级 Popup 的现有接入，无需代码迁移。

## 新产物包含的底栏调整

- 27 底栏轨道、捕获层和独立按钮使用普通 27 按钮的同款底色，保留自动明暗、光学参数和高光。
- 27 底栏亮边仅在深色模式缩细 30%，浅色宽度和原有暗边实现保留。
- 26 选中胶囊的高光跟随按压进度，静止时透明；外框高光和 27 高光保持独立。
- 以上对应上游 `dock-button-color-changes.json`、`dark-mode-dock-highlight-changes.json`、`pressed-indicator-highlight-changes.json`，已确认当前源文件哈希与这些记录一致。

## 消费依赖指纹

已从 Gradle 实际解析的全部 8 个 ReleaseRuntimeClasspath 核对 AAR，三模块均与本次发布一致：

| 模块（2.0.0） | SHA-256 |
| --- | --- |
| liquidglass-core | `38c462533fda2df790b199b0b2bdcd11dfdc83dcf3c407d5dfc12e325c3ec55c` |
| liquidglass-navigation | `e2c4b08b85333aaebbd5e05a201b3cc340ccda31a1d2b5957756836605465a5e` |
| liquidglass-ui | `79f24377b568a8ad7dbc58d8db3c7b9eaa52b44d20dd819837701cb0a1e1bb00` |

## 验证与交付

- 组件库 `packageLibrary` 成功；未额外执行库项目测试、Lint 或真机交互。
- LiquidTab `:app:testAdaptersDebug` 成功：8 个构建项共 395 项测试，无失败、错误或跳过。
- 全部 8 个签名 Release 构建成功，保留 R8 优化、混淆和资源裁剪；apksigner、历史证书 SHA-256、zipalign 16 KiB、适配隔离与字体体积检查均通过。构建结束后再次确认三模块文件哈希未变。
- 未安装设备，更新后的实际显示、动画和触控效果仍由真机验收。

## 产物

- 目录：`dist/signed-release-20261103-225813-648/`。
- 合并包：`LiquidTab-1.0.0-all-release.apk`；同目录含六个独立适配包和 generic 模板包。
- 目录内保留 `SHA256SUMS.txt`、各项 R8 mapping、`SUCCESS.txt`、`LIBRARY-DEPENDENCIES.json`、`LIBRARY-UPDATE-TESTS.json` 和本说明副本 `RELEASE-NOTES.md`。
