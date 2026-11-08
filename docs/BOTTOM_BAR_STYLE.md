# 底栏整体风格切换

后续更新：当前两项 Inset Pop-up 及顶栏整体风格见 [BAR_STYLE_INSET_POPUP.md](BAR_STYLE_INSET_POPUP.md)。以下为此前交付记录。

日期：2026-11-03。本记录取代此前底栏「仅高光」选择的行为说明。

## 行为

- 设置入口改为「底栏风格」，沿用组件库多级 Popup：默认（当前 iOS 27），或指定风格 → iOS 26 / iOS 27。
- 管理页底栏、通用宿主、MX Player 和网易云均从 `BottomBarStyle` 解析同一个 `GlassStandard`，传入库的 `GlassTheme` 与 `GlassTabBar`。
- 显式使用空 `GlassEffects()`，由所选标准统一决定材质、底色、轮廓和高光，避免继承原来的单项高光覆盖。
- 独立搜索/播放键仍走库既有入口；导航顺序、点击回调、皮肤和播放条接入保留。
- 顶部玻璃与管理页控件保持独立。毛玻璃开关保留，关闭液态玻璃时不显示完整液态光学效果。

## 配置迁移

- 新字段为 `bottom_bar_style`，稳定值为 0 / 26 / 27；0 表示默认 iOS 27。
- 新字段缺失时读取旧 `bottom_bar_highlight_style`。旧 26 / 27 选择迁移为相应完整风格，旧「跟随底栏」迁移为默认。
- 新字段优先于旧字段，包括用户显式选择的默认值 0；后续保存只写新字段。
- SharedPreferences、Bundle、XSharedPreferences 回退读取共用迁移规则；全局风格继续覆盖逐应用快照，避免旧快照屏蔽设置页选择。

## 验证与交付

- 合并版 Kotlin 编译通过；8 个构建项共 403 项 JVM 测试通过，无失败、错误或跳过。修改过的配置和宿主源码通过 UTF-8 检查。
- 8 个签名 Release 全部构建成功，保留 R8 优化、混淆、资源裁剪及原版本号；历史证书、apksigner、16 KiB 对齐、适配范围/身份隔离和字体体积检查通过。
- 测试覆盖旧值迁移、新值优先、默认回退、完整标准的材质/高光一致性，以及顶部与底栏配置隔离。
- 未安装设备，视觉与交互效果待真机验收。

## 产物

- 目录：`dist/signed-release-20261103-232422-818/`，包含合并包、六个独立适配包及 generic 模板包。
- 合并包：`LiquidTab-1.0.0-all-release.apk`。
- 保留 `SHA256SUMS.txt`、各构建项 R8 mapping、`SUCCESS.txt`、`BAR-STYLE-TESTS.json` 和本记录副本 `RELEASE-NOTES.md`。
