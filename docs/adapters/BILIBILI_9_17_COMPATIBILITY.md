# 哔哩哔哩 9.17.0 升级适配

2026-10-30：上述版本为验证样本，不再作为运行时启用白名单。
页面能力由实际类、方法签名与视图结构决定；离线 APK 校验也按 DEX 签名选择契约，
不因宿主版本号不同而提前拒绝。未知结构仍需补充兼容实现，不能据此声称所有版本已验证。

目标为用户提供的 `tv.danmaku.bili` 9.17.0 / versionCode 9170300。
APK SHA-256：`98e7c94552300f0aff5ed7b3455ab165950ee6b89c16227410792e6c123b5616`。
模块版本按项目要求保持 2.1.100 / 318。

## 全部玻璃效果失效的入口问题

`HookEntry.installEnabledHooks → TargetHooks.install → BilibiliAdapter.installHooks → BilibiliTopBarHooks.install`
原来直接获取 `PinnedBottomScrollingBehavior.c`。新版 DEX 只有实例字段 `a: ArrayList` 和 `b: int`，
因此旧代码会抛出 `NoSuchFieldException`，中断后续导航信号和 Activity 扫描钩子的注册。
新版 `onMeasureChild` 的反汇编确认 `b` 仍由 `getStatusBarHeight` 初始化并参与底部留白计算。

现在按唯一非静态 int 字段解析该缓存；页面钩子安装异常在 B 站适配器内部记录，
独立页面能力分别安装，避免页面兼容错误阻断通用导航。未改动 `common/`。

## 新旧 DEX 契约

| 功能 | 9.16.1 | 9.17.0 |
| --- | --- | --- |
| Compose 背景绘制 | `foundation.p.e(V0.P)` | `foundation.o.j(V0.T)` |
| Lazy 列表测量 | `foundation.lazy.C` | `foundation.lazy.z` |
| Lazy 网格测量 | `foundation.lazy.grid.F` | `foundation.lazy.grid.G` |
| CMP 动态页根 Column | `followinglist.ui.x.invoke` | `followinglist.ui.D.invoke` |
| CMP 评论输入宿主 | `comment.page.ui.R0.a` | `comment.page.ui.S0.a` |
| 评论模型 PageStore 字段 | `j` | `i`，按字段类型解析 |
| 传统评论输入宿主 | `dl.c` | `hl.c` |
| 主评论／回复输入 getter | `q` / `p` | `r` / `q`，按返回类型解析 |

类名均为原始 DEX 名称，包名前缀见适配源码。候选类必须满足方法或字段签名，不能仅凭同名命中。
9.17.0 的 `foundation.o.j` 仍绘制矩形／形状背景并调用 `drawContent`；
动态 `ui.D.invoke` 仍创建根 Column 并调用 `FollowingListPageKt.e`。
评论页 restartable lambda key 保持 `1523574891`。

播放页装饰、传统评论布局、返回顶部按钮等改用目标应用资源名称查找，避免布局插入后数字 ID 漂移。
例如 `cmt3_input_fake_bar` 由 `0x7f0c10c9` 变为 `0x7f0c10cb`，
`theseus_intro_scroll_button` 由 `0x7f0c1c75` 变为 `0x7f0c1c7b`。

## 验证范围

`tools/verify-bilibili-apk.py` 同时支持两个版本的类、方法签名、字段和布局检查，
包含背景绘制、首页、动态页、播放页、评论区及原生返回顶部控件。
本次对用户提供的 9.17.0 APK 检查通过；9.16.1 路径保留，本次没有重新取得完整旧 APK 验收。
分析来自本机原始 DEX 解析、Android SDK dexdump 和 aapt2；REA 的 JADX provider 未配置，未将普通工具输出标记为 REA 证据。

本次未连接 ADB 设备，也未自动安装。静态契约、单元测试和构建不能代替 LSPosed 注入及实际玻璃显示验收。
本地已通过 57 类 APK 契约检查、9 项 JVM 单元测试、Release lint、R8 优化与资源裁剪构建，
并由 `tools/build-signed-release.ps1 -Flavor bilibili` 完成历史证书一致性、签名、16 KiB 对齐和包隔离检查。
签名产物及 mapping、SHA-256 清单位于 `dist/signed-release-20261030-115644-904/`。
安装交付的签名 Release 后，确认 LSPosed 中模块启用且作用域勾选哔哩哔哩，再结束哔哩哔哩进程并重新打开。
优先验收：首页／动态底部导航与顶栏、播放详情标签及弹幕输入、评论／回复输入、返回顶部、关闭模块后的原生恢复。
