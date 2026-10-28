# LiquidTab 2.1.92：独立应用包

版本代码 310。哔哩哔哩与网易云音乐适配均保留，拆为可同时安装的两个 APK。

| 构建变体 | 安装 ID | 唯一目标作用域 |
| --- | --- | --- |
| bilibili | io.github.liquidtab.bilibili | tv.danmaku.bili |
| netease | io.github.liquidtab.netease | com.netease.cloudmusic |

哔哩哔哩包沿用原 ID，可覆盖同签名旧包；原有网易云设置不会自动迁移到新的网易云包。
适配源码和注册表位于各自 flavor 中，MeloX 仅由网易云构建依赖。两包配置 Provider、广播及权限使用各自 APPLICATION_ID。
2.1.91 的移除方案已撤回，不应安装该错误产物。

构建：:app:assembleBilibiliDebug :app:assembleNeteaseDebug。
发布构建：:app:assembleBilibiliRelease :app:assembleNeteaseRelease。
检查：tools/verify-adapter-workspaces.ps1；网易云测试：:app:testNeteaseDebugUnitTest。

已验证两个 Debug APK 的应用 ID、配置权限/Provider、三套作用域与适配类隔离，签名检查通过；网易云 19 项单元测试通过。两个包已在 PLQ110 安装，各自管理界面只显示对应目标应用。尚未完成目标应用玻璃效果的实机回归；网易云新模块需在 LSPosed 中启用并勾选对应作用域。
