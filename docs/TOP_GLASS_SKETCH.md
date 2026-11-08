# 顶部玻璃：LiquidGlass Sketch 桥接（2.1.100 / 318）

后续更新：顶部自定义参数已移除，当前 26 / 27 整体风格与列表 Pop-up 见 [BAR_STYLE_INSET_POPUP.md](BAR_STYLE_INSET_POPUP.md)。以下保留早期桥接实现记录。

哔哩哔哩的 `BilibiliTopBarGlass` 和网易云的主页、页面操作胶囊均使用
`NativeViewportGlass`，本次统一升级该绘制层。原生控件、点击区域、输入、
页面识别、皮肤叠加及 MeloX 底栏仍由现有适配器负责。

## 来源与实现

参考项目：`C:/IDE/Android/liquidglass_sketch`，只读使用，没有修改该项目。

- `liquidglass/src/main/java/com/zeaze/tianyinwallpaper/backdrop/Shaders.kt`
  原样保留 AGSL 字符串及 Kyant 的 Apache-2.0 版权头，仅替换包名、去除 IDE
  Language 注解，保存为 `SketchGlassShaders.kt`。
  源 SHA-256：`4A181F802E3C91553A55B7616FD708EBB625D40667F220B5315477D0CB0DCF36`。
  桥接文件 SHA-256：`85334F18DA0B75BE7971D072D103E7E7D1C9FB67D53B408C08108ECF74AA1249`。
- `backdrop/effects/Lens.kt`：负向折射量、位置偏移、深度项和七段色散采样。
- `backdrop/effects/ColorFilter.kt`：1.5 倍饱和度的 vibrancy。
- `backdrop/highlight/Highlight.kt`、`HighlightStyle.kt`：0.5dp 描边、0.25dp
  模糊，支持方向、环境、纯色三种风格。默认方向 45°、falloff 1、白色 50%。
- `backdrop/shadow/Shadow.kt`：24dp 外阴影，向下偏移 4dp，浅色黑色 10%。
- `catalog/components/LiquidGlassStyles.kt`：Button 默认 12dp 折射带、24dp 折射量。
- `catalog/utils/InteractiveHighlight.kt`：8% 白色覆盖、15% 触点高光和
  dampingRatio 0.5 / stiffness 300 的弹簧曲线；原生桥接采用有限时长动画。

这些参数来自源码默认值，不宣称为 Figma 原值。顶部的默认深度项、色散、8dp
内阴影（下移 4dp）、深色阴影强度和 4dp 按压扩张为本地适配选择。
`TopGlassConfig` 保存顶部独立参数，`ViewportGlassStyle` 将其映射为材质参数。
两种设置页样式均提供折射、高光、阴影、交互四组控制与顶部参数复位。
参数经本地偏好、配置 Provider / 广播和 LSPosed 读取路径传入两个 flavor 的顶部适配。

## 绘制与交互约束

1. 维持已有独立 View / 去掉顶部的 Compose RenderNode 作为背景源。拒绝普通
   View 采样自身及祖先；录制源由现有 Compose 桥接负责排除标题。
2. 按窗口位置采样对应区域，不将整张背景缩放进胶囊。预留空间覆盖最远色散
   采样位置与模糊核之和，避免边缘采样被截断。
3. GPU 顺序：饱和度增强 → 模糊 → 深度/色散折射 → 皮肤和表面底色 → 内阴影
   和高光。外阴影先于表面裁剪绘制，并剔除轮廓内部。
4. 效果缓存包含当前浮点尺寸、圆角、密度、模糊、采样 padding 和材质风格。
   同尺寸圆角变化也会更新 shader。
5. 在已有 `Activity.dispatchTouchEvent` hook 中只读观察触摸事件，不设置结果，
   不覆盖目标控件的监听器。每个胶囊独立做圆角命中测试，处理拖动、取消和
   主指针抬起。材质和原生图标/文字使用同一缩放、拖动位移；布局和点击区域保持
   原生值。普通 View 在 onDraw / dispatchDraw 边界变换，Compose 桥接只包裹对应
   顶部区域的 drawContent，网易云各胶囊绑定各自内容，避免变换整个页头。
   动画期间按引用计数放开相关祖先的 clipChildren / clipToPadding / clipToOutline /
   clipBounds，回弹结束、取消效果、detach 或 release 时恢复。系统窗口边界不变。
6. 弱引用注册绘制器；release 取消动画并丢弃所有自有 display list。静止时
   不创建持续帧循环。关闭液态玻璃、顶部交互或开启纯色时清除按压状态。
   跟随系统动画开关；禁用系统动画时不启动顶部交互动画。
7. 保留系统和应用明暗主题。参考项目的 Compose 控件目录、UISensor 以及
   CPU 定时亮度采样器不作为第三方原生标题栏的依赖；这是顶部材质与交互桥接，
   不包含参考示例库的业务控件和页面。

## 验证入口

```powershell
.\gradlew.bat :app:assembleBilibiliDebug :app:assembleNeteaseDebug :app:testBilibiliDebugUnitTest :app:testNeteaseDebugUnitTest
pwsh -NoProfile -File tools/verify-adapter-workspaces.ps1
```

`ViewportGlassStyleTest` 检查不同密度、模糊半径、色散开关下的最远采样光线
及完整模糊核不会超过预留范围，并检查光学关闭时仅保留模糊范围。
`TopGlassConfigTest` 覆盖旧配置默认值、全部 15 项参数往返和非有限数值保护。

Debug APK 额外包含 `io.github.offlineglass.rendering.ViewportGlassPreviewActivity`，
Release 不包含该页面。该测试宿主通过独立录制的可滚动彩色网格验证同一绘制器，
提供长胶囊、图标文字按钮、圆形按钮和输入框圆角。按钮放在尺寸紧贴的裁切容器中，
使用与模块相同的内容变换，并在启动时校验重叠裁切租约的恢复。它不需要 LSPosed。

```powershell
adb -s <serial> shell am start -n io.github.liquidtab.bilibili/io.github.offlineglass.rendering.ViewportGlassPreviewActivity
# 可选 extras：--ez dark true / --ef blur 16 / --ez liquid false / --ez solid true / --ez outline false
```

构建、测试和模拟器材质验证与真机第三方应用验收分开报告。真机还需检查两套
应用的滚动透景、皮肤、浅深色、按钮点击、输入、取消手势与回退清理。

## 2.1.100 “回顶部”图标/文字前景层级

用户反馈按钮只剩玻璃。2.1.98 将原生投影阴影施加在底图 ImageView 上后，其
elevation 高于同级的箭头和文字，玻璃会按 Z 排序覆盖前景内容。

本版让图标、文字所在的同级分支至少位于玻璃底层前方 0.1dp；仍使用原生图标、
文字及点击/状态逻辑。原生更新 translationZ 时保存其新值，退出适配时按所有权
恢复前景 Z。没有添加替代图标、图片资源或新的点击覆盖层。实机交互由用户验收。

Debug Kotlin 编译、Release 构建（含 lintVital）、签名及 16KiB zipalign 检查通过。
交付 `dist/LiquidTab-2.1.100-bilibili-release.apk`，3,807,989 字节，与 2.1.99 等大。
未安装应用、运行模拟器或执行交互/单元测试，图标显示由用户验收。

## 2.1.99 简介/评论切换后的留白保留

用户反馈切换到评论再返回简介后，切换条和弹幕输入框仍会遮住正文顶部。
2.1.96 的可见宽度阈值既用于初次启用，也用于持续保持；横向翻页中两页均不足
80% 可见宽度时，会撤销 pager 覆盖布局及所有正文留白，改变缓存页的滚动锚点。

本版将可见性检查限定于首次启用。覆盖布局启用后跨分页、短暂不可见和缓存页
detach 保留留白；切换所选分页时立即发现新正文。正文缓存使用弱键，RecyclerView
补偿器也只弱引用 View，真正丢弃的页面可回收，无需在临时 detach 时拆除补偿。

Compose 每次核对真实 Inset 状态，而非仅凭本地的已设置数值；被其他生命周期
清理后可重新接入。重新进入缓存的 Compose 正文时额外请求一次测量，避免复用
隐藏期间未补留白的旧布局。新增页面/正常测量与原生连续覆盖补偿分开计数，避免把正常
分页布局误判为不稳定而永久回退；连续取消绘制仍有上限。关闭适配、离开视频页
等原有恢复流程保留。设备/交互及重复切换验收仍由用户负责。

Debug Kotlin 编译、Release 构建（含 lintVital）、签名及 16KiB zipalign 检查通过。
交付 `dist/LiquidTab-2.1.99-bilibili-release.apk`，3,807,989 字节，与 2.1.98 等大。
未安装应用或运行设备/交互/单元测试。

## 2.1.98 视频页“回顶部”按钮

`BilibiliPlaybackBackToTop` 精确观察 9.16.1 的 `theseus_intro_scroll_button`
布局加载。原生 `DetailScrollButtonService` 的圆形底图/点击 ImageView、箭头和
文字为独立控件；仅将底图替换为玻璃背景，并以不绘制但保留原图 intrinsic/minimum
尺寸及 padding 的 Drawable 保持原有测量。图标、文字作为材质内容一起响应按压。
背景使用当前独立正文列表（或 Compose/Pager 安全回退），外阴影采用圆角原生投影。

不接管点击、显隐、边距、滚动或 Top/Down 状态；“顶部”/“刚在看”仍由原生服务
更新。离开视频页或关闭适配时恢复图像、背景和投影属性。只在版本 9161100 且布局
资源名称匹配时登记，避免通用 `button/icon/text` ID 命中其他控件。

静态依据来自现有分析缓存：`C:/tmp/liquidtab-bili-20261023/classes15.dex`
（SHA-256 `502889a85d6346395b7d76ee7250af23ba3bbd8f00823805fca85648f2e0ae07`），
`resources.txt`，以及 `C:/tmp/liquidtab-bili-20261024-reverted-after-still-not/landscape-dex15/`
下的 `DetailScrollButtonService.java` 和 `Ez0/S.java`。`j(State.Top)` 取字符串
0x7f113ad3（“顶部”），并在 ImageView 上设置原生点击监听；绑定布局为
0x7f0c1c75，三个控件 ID 为 0x7f090610 / 0x7f0914aa / 0x7f0930bd。
REA 查找旧 APK 路径 `D:/下载/哔哩哔哩.apk` 返回文件不存在，故使用缓存作历史静态
依据，没有重新取得 APK 或采集设备运行证据。

Debug Kotlin 编译、Release 构建（含 lintVital）通过。按用户要求，设备/交互测试
仍由用户完成；没有安装、启动模拟器或运行单元测试。未增加依赖或图片资源。

签名及 16KiB zipalign 检查通过。交付 `dist/LiquidTab-2.1.98-bilibili-release.apk`，
3,807,989 字节，与 2.1.97 等大。

## 2.1.97 播放页矩形阴影修正

用户截图中切换条、弹幕胶囊后方均出现矩形灰底。材质外阴影原先随背景 Drawable
录制在紧贴控件大小的矩形 View RenderNode 内，圆角外的阴影可能被宿主边界截断。

播放页基础切换条和弹幕胶囊改用系统按背景轮廓投射的阴影，关闭这两者内部的
材质外阴影；选中滑块不再重复绘制外阴影。折射、内阴影与高光保留。
默认 24dp 外阴影参数映射为 4dp 原生 elevation，0 值仍禁用；退出适配时恢复
原有 elevation、outlineProvider 和阴影颜色。Drawable 轮廓在拖拽变形后更新。
该原生投影模式只由播放页三层材质启用，其他顶部继续使用原有材质阴影。

本轮 Debug Kotlin 编译、Release 构建（含 lintVital）通过；按用户要求未安装
应用、运行模拟器或执行交互/单元测试，真实画面由用户验收。

签名及 16KiB zipalign 检查通过。交付 `dist/LiquidTab-2.1.97-bilibili-release.apk`，
3,807,989 字节，与 2.1.96 等大；未新增依赖或图片资源。

## 2.1.96 视频页首次加载遮挡修正

视频页原先先将正文 Pager 移到顶部，再等待 250ms 扫描给列表加留白。异步正文
在扫描间隔内出现、原生重新写入列表 padding 或替换 Pager 布局参数时，可能
使简介/评论切换条和弹幕框覆盖 UP 主信息。

本版等待可见、已测量且支持留白的正文后再启用覆盖布局；全局布局变化立即刷新
扫描，已有纵向列表的留白逐帧协调，排除横向分页 RecyclerView。留白覆盖切换条
与弹幕框两者的底边，更新实时 LayoutParams；自有布局改动先完成一次布局再绘制。
没有可用正文或原生连续重写留白时保留原生正文在切换条下方的布局。

本轮按用户要求由用户负责实机交互验收，没有安装应用、启动模拟器或运行交互/
单元测试。2.1.94 的测试结果不代表本轮视觉验收。

Debug Kotlin 编译、Release 构建（含 lintVital）、签名及 16KiB zipalign 检查通过。
首轮 Lint 内部 FIR 解析异常在重新构建后未复现，未跳过检查。交付
`dist/LiquidTab-2.1.96-bilibili-release.apk`，3,807,989 字节，比 2.1.95 增加
16,384 字节（16 KiB）；未新增依赖或图片资源。

## 2.1.95 哔哩哔哩分类栏拖拽修正

用户截图显示分类栏拖拽时出现矩形蓝色区域，左侧栏目越出胶囊。上一版动画期间
一并关闭了整行自身的子项裁切，且内容变换未处理原生绘制 Canvas 的 scrollX/Y。
本版 RowState 保留原生子项滚动窗口，仅释放外部祖先的约束；内容按当前变形后的
玻璃轮廓裁切，并计入滚动偏移后再计算缩放中心。该行为只由哔哩哔哩原生行启用。
皮肤叠层改用原始胶囊的采样映射，并同步玻璃的缩放、位移，避免放大胶囊后原尺寸
皮肤图层在内部留下直角矩形边缘。

本轮按用户要求只编译和打包，由用户负责设备及交互测试；没有运行模拟器、安装
应用或执行交互/单元测试。2.1.94 的测试结果不作为本版视觉验收依据。
Debug Kotlin 编译、Release 构建及签名/16KiB zipalign 检查通过。交付
`dist/LiquidTab-2.1.95-bilibili-release.apk`，3,791,605 字节，与 2.1.94 完全等大。

## 2.1.94 验证结果

- 两个 flavor 的 Debug / Release、Release lintVital 和作用域隔离检查通过。
  本轮单元测试共 29 项通过（bilibili 5；netease 24）。
- API 36.1 / host GPU 独立宿主：图标与文字随玻璃缩放、拖动，完整轮廓越过
  原 164×48dp 紧贴容器边界，未出现右侧或底部直线截断；释放后按钮 ROI
  （540×200px）与按压前像素完全一致。
- 宿主启动的重叠裁切租约恢复检查通过；拖拽期间逐级祖先裁切关闭检查通过，
  释放后的原始裁切恢复检查通过。系统 animator_duration_scale=0 时无交互动画。
  测试中发现并修复了按压首帧也是 0、误触发提前恢复裁切的问题。
- MIUIX 设置页四组参数显示正常，拖动高光宽度后偏好值与 Provider Bundle 均为
  0.98261994，点击恢复后均回到 0.5；其余 14 项默认值保持一致。Material 设置
  使用同一配置和分组实现，本轮完成编译，未做单独画面验收。
- Release 签名与 2.1.93 一致，签名和 16KiB zipalign 校验通过；Release DEX
  不含测试宿主。没有新增依赖、图片或参考项目组件库。

| Release APK | 2.1.93 字节 | 2.1.94 字节 | 增量 |
| --- | ---: | ---: | ---: |
| bilibili | 3,709,685 | 3,791,605 | 81,920（80 KiB） |
| netease | 18,546,646 | 18,644,950 | 98,304（96 KiB） |

交付：`dist/LiquidTab-2.1.94-<flavor>-release.apk`。本轮未在真机安装、重启
或操作两款目标应用；Xposed 内容绘制 Hook、Compose 作用域和网易云控件组合的
真实页面效果仍需目标应用验收。独立宿主只验证同一绘制器、内容变换和裁切恢复。

## 2.1.93 验证记录

- 两个 flavor 的 Debug / Release 构建及 Release lintVital 通过。
- 当前两套 Debug 单元测试共 23 项通过（bilibili 2；netease 21），作用域隔离
  脚本通过。旧的 `testDebugUnitTest` 报告不计入本轮结果。
- API 36.1 / host GPU 模拟器的独立测试页已检查浅深色、玻璃内对应背景随滚动
  改变、长胶囊/圆形/输入框圆角、按压高光与释放恢复、纯色和仅模糊降级。
  操作期间 `LiquidTabTopBar` / `AndroidRuntime` 无错误日志。
- 按压前后按钮区域 RGB 平均差约 21，释放后同一区域像素恢复一致；这仅证明
  测试页的材质反馈，不代表两款目标应用业务点击或输入已验收。
- 项目 wrapper 的 Gradle 9.6.1 下载超时，本轮使用本机缓存的 Gradle 9.7.1
  离线构建；未改 wrapper 配置。
- Release 使用与现有 2.1.92 包相同的本机签名，签名验证及 16KiB zipalign
  检查通过。Release DEX 不包含测试 Activity。

| Release APK | 2.1.92 字节 | 2.1.93 字节 | 增量 |
| --- | ---: | ---: | ---: |
| bilibili | 3,693,301 | 3,709,685 | 16,384（16 KiB） |
| netease | 18,530,262 | 18,546,646 | 16,384（16 KiB） |

只分发 `dist/LiquidTab-2.1.93-<flavor>-release.apk`；没有引入参考项目的示例
资源、图片或整个 Compose 组件库。测试源码便于需要时重新构建。临时截图和
重复构建 APK 的清理被执行环境的自动审批策略拦截（仅返回 blocked by policy），
仍留在本地；未删除。未在真机安装或重启目标应用。
