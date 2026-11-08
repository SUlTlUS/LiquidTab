# 小黑盒 1.3.399 适配

2026-10-29：新增 `heybox` 独立变体，模块为 `io.github.liquidtab.heybox`，
版本 `2.1.111-heybox` / `329`，作用域仅 `com.max.xiaoheihe`。

## 来源与目标

- 用户提供的 APK：`D:/下载/小黑盒.apk`，包名 `com.max.xiaoheihe`，版本 `1.3.399` / `1148`。
- APK SHA-256：`c9073f57bf4315192639ffe4804d6ce18d4567515b01174da9b8b04ba4ca51a2`。
- 功能源：[Mrmiaomrzh/BetterHeybox](https://github.com/Mrmiaomrzh/BetterHeybox)，
  固定提交 `434483f136886d5720d0df03863d97749e5cf1aa`。
- 非玻璃功能源码位于 `adapters/heybox/src/main/java/com/better/heybox/`；保留原作者版权、
  GPL-3.0-or-later 及完整附加说明，见 `third_party/BetterHeybox/`。
- REA Android 后端未配置，实际静态分析使用本机 JADX 1.5.5、aapt2 37.0.0 和
  `tools/verify-heybox-apk.py` 的 DEX 声明解析。未运行宿主网络请求。

## 底栏

初始版本采用与哔哩哔哩、米游社一致的普通液态玻璃底栏；2026-10-30 已按用户要求迁移到共享 MeloX 宿主。
`HeyboxAdapter`、`HeyboxNavigationState` 接入已有 `GlassHostLayout`；
当前变体使用 MeloX 绘制，不包含 BetterHeybox 原玻璃引擎、MIUIX 引擎或 QWEA0 依赖。
底栏外观从 LiquidTab 的已有配置接口读取，旧上游的玻璃样式和引擎参数不用于新底栏。

`activity_main` 实际压缩资源为 `res/R5g.xml`。根布局是 `vg_main_root` / RelativeLayout；
原生 `rg_main` 含五个 RadioButton（`rb_1` 至 `rb_5`）。`rb_3` 在所给布局中为 GONE；
发布控件 `vg_mid_tab` 也由宿主控制可见性。
逻辑槽位保留全部五页，并将发布设为第 3 槽（从 0 计数），匹配共享渲染器的中间动作约定。
隐藏页不占视觉宽度，显示顺序、标签、图标来自原生状态；发布和页面动作分别转发原控件 `performClick()`。
选中状态取自 `RadioGroup.checkedRadioButtonId`，不预先切页，不替换宿主监听器。

普通玻璃会投射原生顶置 Drawable、标签和 `vg_tips` 角标层；原始控件保留在原层级。
原生 `rg_main` 保留为点击和状态来源；当前 MeloX 的背景内容布局处理见下文修复记录。
禁用、失焦或解绑时恢复原生控件透明度和可访问性。
全屏视频和输入法状态交由共享玻璃生命周期及适配状态共同控制。

2026-10-30 滑动性能修正：触摸屏蔽复用当前底栏绑定，不再在每个嵌套
`ViewGroup.dispatchTouchEvent` 回调中解析资源名和重新查找控件；解绑时清除绑定。
游戏库长按兜底检测移到 `Activity.dispatchTouchEvent`，每个窗口事件只处理一次，
不再通过兼容桥接包装信息流中每个 ViewGroup 的触摸分发。
底栏原生图标使用 Canvas 缩放投射，不再每帧修改并恢复 Drawable bounds，
避免触发原生 RadioButton 的重复 invalidation。实际滑动、底栏点击和游戏库长按待真机验收。

早期底栏黑底修正（已由下述 MeloX 背景修复替代）：保留原生内容区和底栏布局，仅在玻璃激活期间为 `vg_main_root`
补齐页面底色，并给玻璃场景取样提供同一不透明底色；失焦、禁用和解绑时恢复原背景。
底色依次取内容容器、原生底栏的不透明纯色背景、宿主主题和日夜兜底色，
透明或半透明色不能作为黑色页面参与深浅判断。该路径不遍历信息流、不修改布局或 padding。
新增颜色回归测试覆盖浅色页面的透明底栏、半透明输入、页面优先级和深色兜底；视觉待真机确认。

2026-10-30 MeloX 背景修复：截图反馈玻璃无明显透射且胶囊下方留有纯色区域。
源码仍将 `fl_container` 限制在 `rg_main` 上方，并额外给 `vg_main_root` 铺纯色；这使底栏区域无法采到实际页面。
现移除额外铺色，仅在父子结构及 RelativeLayout 约束匹配时，将 MATCH_PARENT 的 `fl_container` 延伸到父容器底边。
原生底栏及装饰隐藏，场景采样仍使用同一页面的底色作为透明像素兜底，不再给可见页面增加整块背景。

只为外层纵向滚动容器添加玻璃高度对应的末尾避让，关闭 clipToPadding，让列表可以经过胶囊下方且末项仍可滚出按钮覆盖区。
发现过程最多每 500ms 或切页/尺寸变化时执行，限制层级与访问数量；遇到 RecyclerView 即停止向其条目子树深入，横向和未就绪列表也不展开。
禁用、失焦和解绑时按租约恢复原生布局、列表 padding 和裁剪；原生重新设置 padding 时更新恢复基准，不累加旧避让量。
发布动作使用自己的槽位标签，避免误取相邻 RadioButton 的“游戏库”文字。几何与背景的实机效果需重新验收。

2026-10-31 再次针对无玻璃和底部纯色的截图修正：MeloX 的实时取样场景由整个 `vg_main_root`
收窄到原生页面 `fl_container`，只记录其真实页面 RenderNode，避免把根布局的原生底栏/纯色
背景混入玻璃输入。`fl_container` 只要确实被 `ABOVE rg_main` 约束，便解除该约束并扩展到
`MATCH_PARENT`，不再因原高度为 `WRAP_CONTENT` 而整条路径失效；租约保留并恢复原始高度。
该改动仅在 heybox 源码内，实际设备截图和动态模糊效果仍需验收。

## 增强功能

入口：小黑盒「我的 → 设置 → 通用设置 → BetterHeybox 设置」。
外观分类中的入口打开当前 LiquidTab 设置，其余配置保存在宿主私有的
`shared_prefs/betterheybox.xml`；无需另装原 BetterHeybox。

| 功能组 | 本次处理 | 验证边界 |
| --- | --- | --- |
| 广告、推广帖、帖子和评论过滤 | 保留规则、DexKit 定位及宿主面板 | 类和关键方法签名已检查；效果待真机 |
| 搜索、帖子详情、游戏库精简与红点处理 | 保留动态视图识别、配置及诊断 | 控件真实出现与布局变化待真机 |
| 解除复制、评论分享/截图、图片分享、视频下载、原图与缓存目录 | 保留入口及原生调用路径 | 关键分享/视频接口已检查；下载/分享待真机 |
| 单列信息流与刷新内容保留 | 解除单列入口仅向旧版本开放的问题；保留形状匹配 | 1.3.399 对应接口仍存在；服务端样式待真机 |
| 浏览器、DevTools、日志、配置备份 | 保留宿主面板及本地配置 | 文件选择、网页行为待真机 |
| 每日任务、限时任务、动态推送、AI 过滤 | 完整迁入，原主动启用开关保持关闭 | 无自动执行、发布、推送或网络验收 |

现代 libxposed API 102 的回调通过本地 `compat.LegacyModule` / `HookChain`
转接当前项目的旧版 LSPosed 入口；支持原始调用、返回值/异常、参数替换及多拦截器顺序。
不打包现代 API 类或 Xposed stub。实际框架调用兼容性仍需设备验证。
版本和日志显示改为读取当前独立包；账号工具类使用实际 `utils.x0`，
原失效的 `x0.U(String,String)` 监听改为稳定的 `AccountDetailObj.getUserid()`。
不注册上游全屏隐藏账号水印 Hook；设置面板内的可见来源提示与版权声明保留。

## 检查与复现

```powershell
python tools/verify-heybox-apk.py 'D:/下载/小黑盒.apk' --aapt2 '<SDK>/build-tools/37.0.0/aapt2.exe'
./tools/verify-adapter-workspaces.ps1
gradle :app:assembleHeyboxDebug :app:testHeyboxDebugUnitTest
python tools/verify-split-apks.py --flavor heybox --aapt2 '<SDK>/build-tools/37.0.0/aapt2.exe'
```

本机 wrapper 指向的 Gradle 9.6.1 下载超时，使用已缓存 Gradle 9.7.1、JDK 21
和 Android SDK 37 离线构建，不修改项目 wrapper。
静态检查覆盖原生布局、10 个资源 ID、25 个类和 35 个准确方法签名；
另保留广义类字面量审计，包含可选回退和字符串，不能将其命中数视为功能验收数。
Hook 桥接测试覆盖顺序、参数替换、短路、异常和原始调用；另验证槽位动作与页面身份约定。

APK 包名、独立配置 authority、作用域、普通玻璃组件、
无 MeloX/旧玻璃/现代 Hook API、无 Xposed stub 的打包检查均有独立验证脚本。
APK 内保留 BetterHeybox 来源说明及完整许可证。
20 项单元测试通过；产物为 `dist/LiquidTab-2.1.111-heybox-debug.apk`。
最终 `assembleHeyboxDebug`、`testHeyboxDebugUnitTest`、`lintHeyboxDebug` 均成功，
lint 无错误（仍有上游和共享代码警告）；APK v2 签名及独立包检查通过。
产物 SHA-256：`f40f9ecd8ef1f4de0729c91b947c56a8a0f668c05f24fbaaac3928d3a791b32d`。

下载和动态通知在宿主权限获准后才发送；广播仅在宿主进程内接收。
通知发送方法的 `NotificationPermission` lint 标注只解释宿主 UID 与模块 Manifest 的差异，
不移除或绕过宿主的 `POST_NOTIFICATIONS` 权限检查。
视频转封装会将 Extractor 标志转换为 Codec 标志，遇加密样本退出转封装并保留原文件。
共享玻璃宿主另有一处纯缩进修正，以排除 lint 的 SuspiciousIndentation 报错。

当前 `adb devices` 无设备，未安装、未验证玻璃视觉/触摸、宿主内设置面板或各增强功能的实机行为。
构建与静态检查不等于设备验收。
