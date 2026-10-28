# LiquidTab


LiquidTab 是适用于 LSPosed 的 Android 液态玻璃模块。自 2.1.92 起，哔哩哔哩和网易云音乐拆成两个可同时安装的独立 APK，各自包含适配实现、单应用列表、作用域与配置。哔哩哔哩包 ID 为 `io.github.liquidtab.bilibili`，可覆盖同签名旧包；网易云包 ID 为 `io.github.liquidtab.netease`，使用独立设置。网易云接入与验证范围见 [适配说明](docs/NETEASE_MELOX.md)。
## 特别致谢：kyant0 / AndroidLiquidGlass

特别感谢 [kyant0 的 AndroidLiquidGlass（Backdrop）](https://github.com/Kyant0/AndroidLiquidGlass)。LiquidTab 的液态玻璃折射方案参考、借鉴并改编了该项目的开源实现；这些上游贡献不应被视为 LiquidTab 独创。该项目采用 Apache License 2.0。

LiquidTab 同时使用 Miuix、AndroidX 和 Android 原生渲染能力，并包含自身的原生 View 桥接、动态高光、生命周期管理和应用适配代码。因此，这里对液态玻璃来源明确致谢，但不将整个渲染系统笼统归为单一项目。具体许可见 [NOTICE.md](NOTICE.md)。


## 运行条件

- Android 15（API 35）或更高版本
- 已安装并启用 LSPosed；将 LiquidTab 的作用域限制在需要适配的应用
- 建议每次设置应用适配后重启目标应用进程

模块离线运行，不需要账号、网络授权或在线更新。底栏设置通过本地配置接口传递给目标进程。

## 当前正式适配范围

`bilibili` 构建只适配国内版哔哩哔哩（`tv.danmaku.bili`），源码位于 `app/src/bilibili/`；`netease` 构建只适配网易云音乐（`com.netease.cloudmusic`），源码位于 `app/src/netease/`。各自的注册表、Manifest 和两套 Xposed scope 只包含对应应用；MeloX 仅由网易云包依赖。共享框架位于 `app/src/main/`。在 LSPosed 中分别启用两个模块及其对应作用域，重启目标应用。旧包中的网易云设置不会自动迁移到新的网易云包。

顶栏当前限定哔哩哔哩 9.16.1（9161100），保留原生顶栏和输入处理，使用既有折射 shader 与 GPU 模糊，增加悬浮边距、内容重叠和可滚动列表顶部留白。未知版本或 Compose 绘制契约不符时保留原顶栏。首页 AppBar 可见时，分区切换和未发现 RecyclerView 不再撤销玻璃；以独立分页容器采样背景，采样暂不可用时保持玻璃底色。既有国内版底栏保留。

2.1.9 已在 PLQ110 的 9.16.1 动态页验证顶部玻璃、全部/视频切换、滚动及当前图片皮肤图案。顶栏玻璃复用应用已加载的皮肤装饰，保留内容穿透；其他皮肤、深浅色和完整页面回归仍待验收。实现边界与验收清单见 [哔哩哔哩适配记录](docs/BILIBILI_ADAPTATION.md)。

## 主要设置与默认值

- 液态玻璃：开启；纯色底栏：关闭；底部渐变模糊：关闭
- 模糊半径：2；底栏高度：56 dp；页面间距：12 dp；单栏宽度：76 dp
- 深浅色底色透明度固定为 40%；深色高光描边强度默认 50%
- 圆角连续曲线、底色透明度使用设计默认值，不提供独立滑块

## 项目结构

- `app/src/<bilibili|netease>/java/io/github/offlineglass/hook/adapters/`：各构建专属配置、适配器、注册表与 Hook 信号。
- `app/src/main/java/io/github/offlineglass/targets/`：按稳定顺序汇总应用配置，并管理正式列表和查找。
- `app/src/main/java/io/github/offlineglass/hook/`：模块入口、适配调度、通用导航发现和共享宿主/绘制生命周期。
- `app/src/main/java/io/github/offlineglass/rendering/`：跨应用共享的液态玻璃、模糊和材质绘制实现。
- `app/src/main/java/io/github/offlineglass/config/`：模块及目标应用共用的配置协议、默认值和本地存储。
- `app/src/main/java/io/github/offlineglass/ui/`：模块主页、应用列表、设置页和说明二级页面。
- `xposed-stubs/`：仅供编译使用的 Xposed API 最小接口声明；不会打包进 APK。
- `design/`、`docs/`：设计规范和开发文档。

新增或修改应用适配时，先阅读 `docs/AI_HANDOFF.md`，再检查对应应用目录中的现有实现。适配专属逻辑优先放在对应应用目录；确需修改共享 Hook、配置或渲染核心时，必须检查哔哩哔哩顶栏和既有导航流程。设备日志和本机交接记录不纳入公开源码。

## 构建

需要 JDK 21、Android SDK Platform 37、Build Tools 37 和网络可用的 Gradle 依赖源。Windows PowerShell：

```powershell
./gradlew.bat :app:assembleBilibiliRelease :app:assembleNeteaseRelease
```

适配目录和 LSPosed 作用域一致性检查：

```powershell
pwsh -NoProfile -File tools/verify-adapter-workspaces.ps1
```

Release 构建产物位于 `app/build/outputs/apk/<bilibili|netease>/release/`。工程不携带签名密钥，也不在源码中设置个人签名信息；发布者应使用自己的密钥签名，并安全保存密钥。

## 开源与第三方材料

LiquidTab 源码按 GNU GPL v3 发布，完整文本见 `LICENSE`。直接依赖及授权说明见 `NOTICE.md`。随 APK 使用的若干应用导航图标属于第三方应用素材，详见 `THIRD_PARTY_ASSETS.md`；本项目许可证不授予这些素材的额外权利。请在公开分发前确认相关素材的授权范围。

本工程不包含第三方应用 APK、反编译输出、用户数据、签名密钥或设备调试记录。赞赏码由项目作者提供，仅用于模块说明页。
