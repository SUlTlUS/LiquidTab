# MX 播放器适配

2026-10-30：移除主题读取和播放按钮桥接的固定宿主版本码门槛。
主题按原生单例工厂及布尔查询的方法签名检测；播放桥接按无参数 View getter
及实际窗口归属检测。版本记录仍代表离线证据范围，新增版本的设备行为需单独验收。

独立构建 `mxplayer`，模块包名 `io.github.liquidtab.mxplayer`，版本
2.1.106 / 324。三处 LSPosed 作用域仅包含 `com.mxtech.videoplayer.ad`。
可与哔哩哔哩、网易云音乐模块同时安装，配置使用各自的 applicationId。

## 输入与静态证据

用户提供 MX 播放器 3.0.12 / 2001003512；APK SHA-256：
`7093511a0fd42fe46b99f986c91df4fd6d33dfdab04a2dbcca878eebc24d4469`。
使用本机 JADX 1.5.5 与 Android aapt2 查看；REA 的 Android provider 缺少
`REA_JADX_MCP_JAR`，因此以下结论来自本机工具，没有 REA Evidence ID。
第三方 APK、反编译代码和分析缓存保留在本机 `.tmp/`，不加入公开源码。

- Manifest 的移动端入口为 `com.mxtech.videoplayer.ad.ActivityWelcomeMX`。
- 入口 `P7()` / `Q7()` 分别绑定本地、在线 delegate（`ypb` / `xbe`），
  两者都获取 `online_bottom_layout`。没有把包内 Amazon PVUI 底栏当作 MX 主页。
- 本地 delegate 有 local/download/transfer/music/me 五个原生 ViewGroup，
  会按功能条件设为 `GONE`。`o3m.c(View, boolean)` 调用 `View.setSelected`。
- 在线 delegate 的 `ei8.f()` 动态创建标签、写入 `TabType.getTabId()` 和
  `home_tab_id` tag，再加入同一个底栏。`TabType` 中 LOCAL/ONLINE/FATAFAT
  的实际 ID 是 `local` / `online` / `fatafat`；其他标签多为 `*_tab`。
- 原生普通选中色资源 `color_tab_select` 是 `#FF3C8CF0`。
- 部分大型 JADX 方法未完整还原。实现依据以上已还原的绑定、点击注册、
  选中方法与资源结构，没有依赖未还原的方法体。

## 实现范围

2.1.104 使用 MX 自己的 MeloX Compose 宿主，复用本地 `melox-tabbar` 组件与
共享配置系统。应用逻辑仅放在 `adapters/mxplayer/src/main/`，不依赖其他应用适配器。

只匹配主页的 `online_bottom_layout` 与已确认的标签 ID。仅将原生可见标签
按屏幕位置映射到玻璃索引，点击调用对应 View 的 `performClick()`；
原生选择标志决定滑块位置；MeloX 标签绘制原生图标、原生文字，使用组件的
标签布局和动画。后台检查可见标签数量并更新映射；未加入固定区域隐藏开关。
不取消应用自己设置的 `GONE`，不接管播放页控制条、TV 导航或文件操作栏。
原生行保留原有父级、测量高度和底部位置；2.1.103 取消其在纵向主页布局中的
高度占位，让页面内容延伸到玻璃后方，不再保留原生底栏的实底区域。
未增加 MX 顶栏适配。底栏尺寸、字体和标签布局沿用 MeloX，旧 View 底栏的
图标缩放/字号等专有投影参数不映射到组件。

未知版本以实际资源结构匹配；结构不符时不安装。静态匹配不代表已验证
其他版本或服务器下发的所有标签组合。

## 构建与检查

```powershell
./gradlew.bat :app:assembleMxplayerDebug :app:lintMxplayerDebug
powershell -NoProfile -File tools/verify-adapter-workspaces.ps1
python tools/verify-split-apks.py --aapt2 <aapt2.exe> --flavor mxplayer
```

Release 构建为 `:app:assembleMxplayerRelease`，发布前按项目规则签名。

本次结果：Debug 与 Release 构建、Release `lintVital`、三个 flavor 的源码
注册表/作用域检查通过。分发包使用本机 Android debug 测试证书签名，APK v3
签名与 zipalign 验证通过；包名、独立配置接口、作用域、适配器/MeloX 隔离
检查通过。分发文件为 `dist/LiquidTab-2.1.101-mxplayer-release.apk`，3,627,765 字节。

完整 Debug Lint 没有完成：两次线程采样均停留在
`BidirectionalTextDetector → KotlinUFile.getAllCommentsInFile → PsiWalkingState`，
已停止该次检查，不能记为 Lint 通过。Wrapper 的 Gradle 9.6.1 下载超时，
实际构建使用本机缓存的 Gradle 9.7.1、JDK 21 与 Android SDK 37，没有修改 Wrapper。

## 设备验收

### 2.1.106：播放按钮显隐动画

用户反馈播放按钮出现时没有动画。上版直接切换 showSearch 的 if 分支，
组件会瞬间增删右侧按钮并切换导航宽度。

MeloX 新增可选 `animateSearchVisibility`，默认 false；MX 显式开启。
播放操作出现/消失使用 260ms 缓动，同步淡入淡出、缩放、6dp 位移及旁边
导航的宽度。第一次就可见时也从零进度进入；退出时保留节点直到结束，
隐藏后不再响应点击或无障碍操作。动画中再次切换可见性从当前值继续。
网易云仍使用默认路径；播放条和收缩依然关闭。

组件两份文件属于已有本地修改，原始 baseline hash 保留，新 merged hash
和修改原因记入 docs/melox-import.json。动画观感由用户实机测试。
Debug/Release、Release lintVital、网易云调用端 Kotlin 编译、11 项组件测试、
来源 hash、作用域/字节码隔离、无网络权限、APK v3 签名及 zipalign 检查通过。
产物 `dist/LiquidTab-2.1.106-mxplayer-release.apk`，本次未操作或安装到设备。

### 2.1.105：宿主挂载恢复路径与诊断

用户明确反馈 2.1.104 恢复成了 MX 原生底栏，玻璃和播放按钮均未出现。
本次未读取设备运行日志，不能把某个异常认定为已证实根因。

上版构造宿主必须成功调用目标进程的 createPackageContext 才能获取模块
资源，未提供包不可见时的独立加载路径。现在 MX 独立入口记录 LSPosed 的
startup modulePath，资源加载依次支持包 Context、启动 APK 路径、模块
ClassLoader 的本地 APK 资源 URL；直接 APK 加载使用独立 AssetManager，
不替换或修改 MX 的 Resources。路径解析拒绝网络 URL 和非 APK 来源。

挂载不再要求内容根的父级立即就是 FrameLayout；允许中间包装容器。
原生控件要等 MeloX 完成非零尺寸布局后才隐藏。部分初始化失败会撤销
已添加的视图/监听和协程；重复失败退避，避免密集重试。

LSPosed 日志前缀 `[LiquidTab][MXMeloX]` 包括等待原因、resources ready、
host attached、composition ready，以及失败的完整堆栈，可区分发现、资源、
构造和布局阶段。保留播放操作、无播放条、不收缩与原生底栏占位清理。
设备是否恢复仍由用户确认；需要时使用这些日志定位实际触发点。
2.1.105 的 Debug/Release、Release lintVital、10 项应用单元测试（含 5 项
模块路径用例）、独立入口、Xposed 编译桩未打包、作用域/字节码隔离、
无网络权限、APK v3 签名与 zipalign 检查通过；组件来源 hash 校验通过。
产物 `dist/LiquidTab-2.1.105-mxplayer-release.apk`，18,169,691 字节。
本次没有安装、重启或操作用户设备，运行恢复尚未验证。

### 2.1.104：MeloX 底栏与播放操作

用户要求将蓝色播放按钮放到底栏，并关闭播放条和收缩。
`MxPlayerMeloXHost` 将内容原生根与 Compose 玻璃作为兄弟节点，不包裹或
搬移原有页面。`MxPlayerAdapter` 自己管理宿主，阻止旧共享 View 玻璃重复安装。
配置关闭、来源更换、Activity 销毁或宿主脱离时，恢复原生透明度、点击属性、
无障碍状态与底栏 margin，释放 Recomposer、LifecycleOwner 与 RenderNode。

MeloX 已有的独立圆形操作槽显示蓝色 PlayArrow，语义标签为「播放」。它的
内部槽位键 AppTab.Search 仅用于操作，不会被写入已选中标签，也不打开搜索。
只有当前 MX 原生播放控件可用时显示该操作；隐藏原悬浮按钮的像素和触摸，
点击仍调用该 View.performClick()。静态依据：ActivityMediaList 的 `e7()` 返回
当前 MediaListFragment.V，原 onClick 检查该 View 后调用 MediaListFragment.fb()。
没有自行推断媒体 URI、启动解码器或发送通用媒体按键。

组件调用固定 `hasMedia=false`、`minimized=false`，不接迷你播放条、不注册
播放状态观察器或滚动收缩监听；组件源码与来源 hash 不变。原生底栏占位清理
继续使用 2.1.103 的处理。设备界面与点击、播放、主题和生命周期验收均由用户进行。
MX flavor 的 Manifest 排除 OkHttp 依赖合并的 INTERNET 权限；本接入仅画
MX 已加载的本地图标，不加载远程封面。Debug/Release、Release lintVital、
11 项 MeloX 单元测试、源码来源 hash、作用域/字节码隔离、无网络权限、
APK v3 签名与 zipalign 检查通过。产物为
`dist/LiquidTab-2.1.104-mxplayer-release.apk`（18,153,307 字节），未安装或实机操作。

### 2.1.103：去掉底部原生占位

用户反馈底部纯色遮罩仍在。2.1.102 仅改变背景采样，原生
`toolbar_activity_layout` 的纵向 LinearLayout 仍为 `online_bottom_layout`
预留完整高度，内容因此在玻璃后方提前结束。

`MxPlayerBottomContent` 仅对已确认的纵向主页布局抵消原生行的高度占位：
使用负 topMargin，让上方权重内容获得这段高度，同时保持原生行的实际高度
和底部坐标不变，保留图标捕获与原生控制器语义。原生 bottomTabDivider 存在
时隐藏其像素；不重设页面背景，不搬移/重建原生标签，不改共享玻璃材质。
模块关闭、原生行隐藏、来源更换和宿主释放时恢复拥有的 margin 与 divider alpha。
本次不操作设备，去掉实底区域后的界面和交互仍由用户测试。

### 2.1.102：按用户截图修正主题与对比度

2.1.101 的用户截图证明四标签底栏已显示；浅色页面下底栏偏灰、未选中图标
文字对比度低，栏内有横线。连接设备的只读 View 层级确认原生四个可见标签
与玻璃宿主已绑定，原生行 alpha=0；不据此声称点击或拖动已通过。

该 APK 的 `color_tab_normal` 是 `#FFE7E7E7`，原共享检测按浅色标签推断
深色页面，不能用于这个布局。2.1.102 的自动主题优先读取此版本
`yri.b().j()`（SkinManager 的实际深浅色判断），不可用时回退到应用
Configuration；用户手动选择深浅色仍由共享配置处理。

本地 NavigationTextView 标签对应的未选中单色图标和文字，在捕获期间
使用与玻璃深浅色匹配的颜色，随后恢复原色。在线多色/远程素材不改色。
背景采样限定到可见内容页，以页面底色补齐底部留白，排除原生底栏所在根树。
这项调整用于处理横线污染；横线的实际来源及修正版效果仍待用户截图验收。

用户明确表示自行测试；后续仅编译和交付覆盖包，不操作设备界面、安装或
重启目标应用。完整 Debug Lint 的扫描卡住问题沿用上文记录，不计为通过。
2.1.102 的 Debug/Release 构建、Release lintVital、作用域/适配器隔离、APK v3
签名及 zipalign 检查通过；产物为 `dist/LiquidTab-2.1.102-mxplayer-release.apk`。

初版构建时未连接 ADB 设备；以下完整交互与视觉验收仍由用户进行：

- LSPosed 启用 MX 模块，作用域勾选 MX 播放器并重启其进程。
- 冷启动、退出播放器返回、切换主题、重建主页后底栏出现且不重复。
- 当前可见的每个标签及快速点击、按压、拖动释放，均切换到正确页面。
- 本地模式关闭音乐/互传时，槽位数正确，隐藏标签不会被复活。
- 原生隐藏底栏的页面、播放页、横屏、键盘和弹窗没有额外悬浮栏。
- 深浅色、模糊与内容采样、标签文字和角标清晰度。
- 关闭模块主开关并重启 MX 后恢复原生行为。
