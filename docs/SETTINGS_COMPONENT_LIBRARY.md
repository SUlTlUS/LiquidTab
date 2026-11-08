# 组件库设置页与底栏独立高光

日期：2026-11-03。

后续主页、应用页统一组件库及高光多级 Popup 见 [管理页组件库记录](MANAGER_COMPONENT_LIBRARY.md)，最新界面与交付以该记录为准。

## 行为

- 设置 → 底栏 → 底栏高光提供「跟随底栏 / iOS 26 / iOS 27」，默认跟随底栏。当前底栏标准是 iOS 27，因此跟随与显式 27 外观相同。
- 只向 `GlassTabBar.effects.highlight` 传入覆盖；材质、按钮运动和顶部玻璃各自保持原配置。毛玻璃模式不显示液态高光，切回液态玻璃后使用保存的选择。
- 管理页底栏直接使用当前设置；注入宿主沿用既有配置通知/读取链路。未执行真机热更新验收。
- 使用稳定值 0、26、27 存储，不使用枚举 ordinal；旧配置缺字段和未知值均回退到跟随。
- 全局高光覆盖应用自定义配置，避免旧的逐应用快照遮蔽设置页的选择。SharedPreferences、Provider/广播 Bundle、XSharedPreferences 回退读取均已接入。

## 设置页

- Material 与 Miuix 管理壳共用 `GlassSettingsPage`，采用组件库 iOS 27 主题和 `GlassSwitch`、`GlassSlider`、`GlassButton`。
- 顶部折射、高光、阴影、交互四组原有参数继续保留，统一使用组件库控件。恢复顶部默认值不修改底栏高光。
- 选择按钮可换行；开关有 48 dp 触控高度与读屏标签；滑块沿用组件库进度语义，松手提交配置，避免拖动时连续广播。
- 控件使用与分组表面同色的独立 CanvasBackdrop，不反向采样包含自身的管理页背景录制层。
- 原 View 绘制参数保留在折叠的「更多外观」中，并标明不覆盖当前组件库底栏。
- 主页、应用适配设置和管理壳的 Material/Miuix 选择保留。

## 验证记录

- 合并版 Kotlin 编译通过。
- 新增回归覆盖旧值/未知值回退、存储值稳定性、光照与材质/运动隔离、顶部重置与底栏选择隔离。
- `:app:testAdaptersDebug`：8 个构建项共 395 项 JVM 测试通过（all 96、bilibili 34、generic 34、heybox 55、miyoushe 37、mxplayer 43、netease 55、taptap 41），全部包含新增高光回归。
- 8 个签名 Release 构建成功，保留 R8 优化、混淆、资源裁剪和原版本号；apksigner、历史证书 SHA-256、zipalign 16 KiB、适配范围/身份/权限隔离与字体体积检查全部通过。
- 未安装设备，未进行真机视觉、触控、读屏或性能验收。

## 产物

- 目录：`dist/signed-release-20261103-213829-765/`。
- 六适配合并包：`LiquidTab-1.0.0-all-release.apk`；同目录包含六个独立适配包及 generic 模板包。
- 保留 `SHA256SUMS.txt`、各构建项 R8 mapping、`SUCCESS.txt`、`SETTINGS-TESTS.json` 和本记录副本 `RELEASE-NOTES.md`。
