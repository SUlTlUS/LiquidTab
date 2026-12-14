# LiquidTab

## 当前底栏：LiquidGlass UI 2.0 / iOS 27

所有适配与管理页底栏使用相邻 `liquidglass_sketch` 组件库的 `GlassTabBar`，统一选择 27 风格。
使用前在该库执行 `packageLibrary`，默认从 `../liquidglass_sketch/dist/maven` 获取依赖；
异地仓库可用 `-PliquidGlassRepository=<路径>` 指定。集成范围见 [适配结构](docs/architecture/ADAPTER_ARCHITECTURE.md)。
下方版本记录中的旧底栏与依赖隔离描述属于历史状态。

新增 `all` 合并构建：`./tools/build-signed-release.ps1 -Flavor all`。
单个 APK 包含十四个应用适配入口，包名 `io.github.liquidtab.all`；保留原单应用构建项。
`generic` 仅为模板，不加入合并包作用域。合并包与独立包的设置空间互相独立。

2026-11-04 按模板接入 Bambu Handy、Epic Games、Hpoi、Steam、UU远程、X、動畫瘋和森空岛。
不同导航框架的实现及实机验收边界见 [八应用适配记录](docs/adapters/EIGHT_APPS_ADAPTATION_20261104.md)。

新增小黑盒独立变体 `heybox`（2.1.111 / 329，`io.github.liquidtab.heybox`）：
针对小黑盒 1.3.399（1148）接入与哔哩哔哩、米游社一致的普通液态玻璃底栏，
迁入 BetterHeybox 的广告过滤、页面精简、复制分享、下载、动态推送和每日任务等功能。
底栏外观在 LiquidTab 调整，增强功能在小黑盒「我的 → 设置 → 通用设置 → BetterHeybox 设置」调整。
任务、动态推送及 AI 过滤保持主动开启；这些功能通过宿主已有网络权限运行。
来源、版本证据及真机验收边界见 [小黑盒适配说明](docs/adapters/HEYBOX_ADAPTATION.md)。

LiquidTab 是适用于 LSPosed 的 Android 液态玻璃模块。自 2.1.92 起，哔哩哔哩和网易云音乐拆成两个可同时安装的独立 APK，各自包含适配实现、单应用列表、作用域与配置。哔哩哔哩包 ID 为 `io.github.liquidtab.bilibili`，可覆盖同签名旧包；网易云包 ID 为 `io.github.liquidtab.netease`，使用独立设置。网易云接入与验证范围见 [适配说明](docs/adapters/NETEASE_MELOX.md)。

2.1.93 将两套应用的顶部玻璃升级为 `liquidglass_sketch` 的原生 View 材质桥接：实时背景模糊、饱和度增强、深度折射、七段色散、方向高光、内外阴影，以及按压扩张、拖动高光和弹簧回弹。保留原生点击、输入、皮肤和背景采样边界；来源、参数与验证范围见 [顶部玻璃升级说明](docs/architecture/TOP_GLASS_SKETCH.md)。
2.1.94 在设置页加入顶部玻璃的折射、高光、阴影和交互参数，支持恢复顶部默认值；
修复拖拽时图标、文字不跟随及放大后被父容器裁切的问题。没有新增外部依赖或图片资源。

## 特别致谢：kyant0 / AndroidLiquidGlass

特别感谢 [kyant0 的 AndroidLiquidGlass（Backdrop）](https://github.com/Kyant0/AndroidLiquidGlass)。LiquidTab 的液态玻璃折射方案参考、借鉴并改编了该项目的开源实现；这些上游贡献不应被视为 LiquidTab 独创。该项目采用 Apache License 2.0。

LiquidTab 同时使用 Miuix、AndroidX 和 Android 原生渲染能力，并包含自身的原生 View 桥接、动态高光、生命周期管理和应用适配代码。因此，这里对液态玻璃来源明确致谢，但不将整个渲染系统笼统归为单一项目。具体许可见 [NOTICE.md](NOTICE.md)。


## 运行条件

- Android 15（API 35）或更高版本
- 已安装并启用 LSPosed；将 LiquidTab 的作用域限制在需要适配的应用
- 建议每次设置应用适配后重启目标应用进程

模块离线运行，不需要账号、网络授权或在线更新。底栏设置通过本地配置接口传递给目标进程。

## 当前正式适配范围

新增 `miyoushe` 独立构建（2.1.111 / 329），适配用户提供的米游社 2.117.0
（`com.mihoyo.hyperion`）主页底栏，模块包 ID 为 `io.github.liquidtab.miyoushe`。
使用项目普通液态玻璃底栏，顺序为首页、动态、发布、消息、我的，不包含 MeloX。
保留原生点击、选中状态、图标动画和角标；
内容延伸到玻璃后方，并为纵向列表末尾增加可滚动留白。作用域与配置独立。
当前为静态分析和构建验证，实机视觉与交互待验收；见 [米游社适配说明](docs/adapters/MIYOUSHE_ADAPTATION.md)。

新增 `mxplayer` 独立构建（2.1.106 / 324）：适配用户提供的 MX 播放器 3.0.12
（`com.mxtech.videoplayer.ad`）主页底栏，模块包 ID 为 `io.github.liquidtab.mxplayer`。
使用 MeloX 底栏，沿用原生标签图标、文字和点击，按可见标签动态映射；
右侧播放按钮转发 MX 原生继续播放操作，不显示迷你播放条、不收缩。作用域和配置独立。
当前已进行静态分析，设备界面及交互待验收；范围见 [MX 播放器适配说明](docs/adapters/MXPLAYER_ADAPTATION.md)。

`bilibili` 构建只适配国内版哔哩哔哩（`tv.danmaku.bili`），源码位于 `adapters/bilibili/src/main/`；`netease` 构建只适配网易云音乐（`com.netease.cloudmusic`），源码位于 `adapters/netease/src/main/`。各自的注册表、Manifest 和两套 Xposed scope 只包含对应应用；MeloX 由网易云和 MX 包分别依赖，哔哩哔哩包不包含该组件。共享框架位于 `common/src/main/`。在 LSPosed 中分别启用对应模块及其作用域，重启目标应用。旧包中的网易云设置不会自动迁移到新的网易云包。

顶栏当前限定哔哩哔哩 9.16.1（9161100），保留原生顶栏和输入处理，使用既有折射 shader 与 GPU 模糊，增加悬浮边距、内容重叠和可滚动列表顶部留白。未知版本或 Compose 绘制契约不符时保留原顶栏。首页 AppBar 可见时，分区切换和未发现 RecyclerView 不再撤销玻璃；以独立分页容器采样背景，采样暂不可用时保持玻璃底色。既有国内版底栏保留。

2.1.9 已在 PLQ110 的 9.16.1 动态页验证顶部玻璃、全部/视频切换、滚动及当前图片皮肤图案。顶栏玻璃复用应用已加载的皮肤装饰，保留内容穿透；其他皮肤、深浅色和完整页面回归仍待验收。实现边界与验收清单见 [哔哩哔哩适配记录](docs/adapters/BILIBILI_ADAPTATION.md)。

## 主要设置与默认值

- 液态玻璃：开启；纯色底栏：关闭；底部渐变模糊：关闭
- 模糊半径：2；底栏高度：56 dp；页面间距：12 dp；单栏宽度：76 dp
- 深浅色底色透明度固定为 40%；深色高光描边强度默认 50%
- 圆角连续曲线、底色透明度使用设计默认值，不提供独立滑块

## 项目结构

- `common/`：唯一的通用实现，包含渲染、Hook 生命周期、导航发现、配置、设置 UI 和通用测试。修改后，各适配重新构建即可统一使用。
- `adapters/<应用>/`：应用独立工作区，各自保存源码、资源、注册表、作用域、版本、依赖和测试。
- `adapters/generic/`：可独立构建的通用模板，新适配从这里创建，继续引用同一份 `common`。
- `app/`：统一构建入口，自动发现适配；每个 APK 只组合通用代码和一个适配。
- `xposed-stubs/`：仅供编译使用的 Xposed API 最小接口声明；不会打包进 APK。
- `design/`、`docs/`：设计规范和开发文档（`docs/architecture/` 为架构规范，`docs/adapters/` 为各应用适配文档，`docs/records/` 为历史修改与性能记录）。

新增或修改应用适配时，先阅读 `docs/AI_HANDOFF.md`，再检查对应应用目录中的现有实现。适配专属逻辑优先放在对应应用目录；确需修改共享 Hook、配置或渲染核心时，必须检查哔哩哔哩顶栏和既有导航流程。设备日志和本机交接记录不纳入公开源码。

新建适配：`python tools/new-adapter.py example --package org.example.app --name "示例应用"`，
然后运行 `./gradlew.bat :app:assembleExampleDebug`。目录规则、扩展接口与验证方式见
[适配架构说明](docs/architecture/ADAPTER_ARCHITECTURE.md)。生成模板后仍需按目标应用实际结构填写适配提示并进行设备验收。

## 构建

默认交付启用 R8、混淆和资源裁剪的**已签名 Release**；只有明确要求 Debug 时才交付 Debug。
统一入口（需先配置 JDK 21 和 Android SDK）：

```powershell
# 默认只构建 all 合并版
pwsh -NoProfile -File tools/build-signed-release.ps1
# 用户明确指定时，构建对应的独立适配包
pwsh -NoProfile -File tools/build-signed-release.ps1 -Flavor bilibili
```

脚本默认仅构建合并版，分应用独立包仅在明确指定 `-Flavor` 时构建；通用代码修改也不自动构建分应用包。
脚本读取适配元数据，沿用本机历史证书，验证签名、证书一致性、16 KiB 对齐与包隔离，
将 APK、R8 mapping 和 SHA-256 清单保存至独立的 `dist/signed-release-<时间>/`。
`-GradlePath` 可指定本机 Gradle，`-Offline` 使用离线依赖；`-Clean` 完整重建。
`-SkipBuild` 仅签署和核验现有 Release，不能代替重新构建。
私钥不随仓库提供；自定义证书通过 `-KeystorePath`、`-KeyAlias`、`-ExpectedCertificateSha256`
及环境变量 `LIQUIDTAB_STORE_PASSWORD`、`LIQUIDTAB_KEY_PASSWORD` 配置，不将口令写入文件。
这是每次构建的交付规范，没有每日定时任务。

需要 JDK 21、Android SDK Platform 37、Build Tools 37 和网络可用的 Gradle 依赖源。Windows PowerShell：

```powershell
./gradlew.bat :app:assembleBilibiliRelease :app:assembleNeteaseRelease
./gradlew.bat :app:assembleMxplayerRelease
./gradlew.bat :app:assembleMiyousheRelease
```

适配目录和 LSPosed 作用域一致性检查：

```powershell
pwsh -NoProfile -File tools/verify-adapter-workspaces.ps1
```

Release 构建产物位于 `app/build/outputs/apk/<bilibili|netease|mxplayer>/release/`。工程不携带签名密钥，也不在源码中设置个人签名信息；发布者应使用自己的密钥签名，并安全保存密钥。

## 开源与第三方材料

LiquidTab 源码按 GNU GPL v3 发布，完整文本见 `LICENSE`。直接依赖及授权说明见 `NOTICE.md`。随 APK 使用的若干应用导航图标属于第三方应用素材，详见 `THIRD_PARTY_ASSETS.md`；本项目许可证不授予这些素材的额外权利。请在公开分发前确认相关素材的授权范围。

本工程不包含第三方应用 APK、反编译输出、用户数据、签名密钥或设备调试记录。赞赏码由项目作者提供，仅用于模块说明页。
