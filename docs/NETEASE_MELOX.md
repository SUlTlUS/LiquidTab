# 网易云音乐 MeloX TabBar

## 2026-10-30 高光恢复导入默认样式

MeloX 恢复最初导入时的 `Highlight.Default`：描边 0.5dp、模糊 0.25dp、
白色 alpha 0.5、Plus 混合、falloff 1，明暗及按压强度沿用原始公式。
保留共用姿态采样与启动过渡，仅将传感器方向映射到默认高光的 angle；
直立或平放时采用 90° 上下方向作为初始位置。Sketch 外阴影及此前的构建瘦身继续生效。

## 2026-10-30 与普通底栏共用陀螺仪高光

网易云与 MX 的 MeloX 宿主通过 `common/src/melox/java` 接入普通底栏的
`BloomTiltTracker`、双光源 shader 与 `bloomLightDirection`，不另开传感器监听。
外框（含搜索/播放胶囊与迷你播放器）采用 -45° 光源偏转，选中水珠采用 +90°；
保持 MeloX 原有的按压、静息亮度与玻璃几何。毛玻璃分支也绘制该高光。
横竖屏按显示旋转换算；设备接近平放或没有传感器时保留默认方向。
姿态变化只失效高光绘制，宿主不可见、生命周期暂停或 composition 销毁时注销采样客户。

已通过网易云/MX Debug Kotlin 编译、4 项光源方向回归与 11 项 MeloX 单元测试。
未安装或操作设备；倾斜跟随、明暗观感及后台恢复仍需实机验收。

2026-10-25，按用户要求加入现有模块，不创建独立应用。

目标包为网易云音乐 com.netease.cloudmusic。用户提供的9.6.13（9006013）及9.6.15（9006015）已离线核对接口与资源；2.1.84起按运行时能力检测启用，不再限制固定版本号。混淆方法只采用已知签名或唯一结构匹配；无法确认时保留原生导航/播放条。未来界面或接口重大变化仍可能需要更新模块。

## 来源

`melox-tabbar/` 从本机 `C:/IDE/Android/liquidglass_sketch/melox-tabbar` 复制源码、资源、许可证与构建配置。来源为 lladlam/MeloX-Android commit `723aa764462386440b76aed5df362dadf63a096f`；该独立库的原有提取适配说明在来源项目的 `docs/melox-tabbar.md`。组件使用 GPL-3.0，玻璃 helper 保留 Apache-2.0 归属。字体与品牌资源沿用来源库的权利边界说明，不将其改标为本项目原创资源。

使用公开 `MeloXTabBar` 和 `MeloXIOSMiniPlayer` 接口，保留面板、水珠拖动、弹簧、搜索胶囊、迷你播放器和明暗采样。传入系统字体与从原生视图取得的标签文字。库代码不针对网易云改写。

2.1.43 的范围按用户截图澄清：底栏上方的迷你播放条。保留网易云原生全屏播放页；不接入 MeloXPlayerScaffold 的独立全屏目的页。

## 桥接

- `adapters/netease/NeteaseAdapter.kt`：只匹配网易云 MainActivity 和 NavigationTabLayout；绕开 Bilibili 的 GlassHostLayout。注册表、三处 scope、模块应用清单同时加入网易云。
- `NeteaseMeloXHost.kt`：原生内容与 ComposeView 是兄弟节点；仅录制原生内容的 RenderNode，Backdrop 按窗口坐标读取，避免录制包含玻璃本身的父层。没有把截图缩放到胶囊尺寸。
- `getTabCount/getSelectedTabPosition` 是 APK 中确认的原生方法。每个标签仍调用原生子视图 performClick，保留拦截、重复点击与 ViewPager2 回调；选中项从原生回读。
- 搜索打开 APK manifest 中声明的 `com.netease.cloudmusic.music.biz.search.activity.SearchActivity`，不虚构搜索页面。
- `NeteaseMeloXPlayback.kt` 在后台读取 9.6.13 的 MainProcessPlayService 原生当前歌曲、实际队列、封面、歌手和播放状态；MeloX 的播放/前后切歌回调调用原生 togglePauseMusic/playNextMusic/playPreMusic。只把实际邻接歌曲传给迷你条的横滑预览；切歌和边界行为最终由网易云决定。500ms 轮询仅在宿主前台运行，不创建音频引擎。
- 用同一个 compactProgress 驱动原版迷你播放器封面、控件和布局，与底栏的滚动收缩保持同步。MeloX 的四条音频指示条使用真实播放/暂停状态，未接入音频频谱分析，不能称为真实节拍数据。
- 原生播放条保留实例和程序点击，MeloX 有真实歌曲且原生播放条所在页面可见时隐藏其视觉及触摸入口；读取失败时保留原生播放条。MeloX 标题/封面点击调用原生 miniPlayBarReallyRoot 的 performClick，继续进入网易云播放页。
- 仅在实际分页容器通过 RelativeLayout.ABOVE 依赖底栏时，让分页内容延伸到玻璃背后。
- 2.1.44 从 MainActivity 实际继承/重写的 dispatchTouchEvent 观察用户拖动，替代先前仅挂接 RecyclerView.dispatchOnScrolled 的路径；具体内部回调没有覆盖用户反馈的收缩行为，尚无运行日志确认其未触发的底层原因。只在 DOWN 时沿命中视图查找可纵向滚动内容，排除底栏/播放条和横向手势；上滑收缩、下滑展开，方向阈值沿用 MeloX 的 18px，触摸 slop 避免点击抖动。点击标签展开，两套控件仍共享 compactProgress。观察钩子不消费或改写原生触摸事件。
- 新增 NeteaseScrollGesture 的 5 项 JVM 回归测试，覆盖触摸 slop 前距离、反向展开、横向轴锁定、取消/重启和点击抖动。日志增加 user scroll observer 及 minimized 状态变化，后续可定位入口或命中目标未触发的问题。
- 生命周期停止时暂停采样，销毁时清理 composition、监听、display list 并恢复视图状态。
- 接通网易云的独立总开关、主题选项和液态/毛玻璃开关。通用 View 渲染器的尺寸、图标、隐藏标签等调节项尚未映射到 MeloX，不能声称全部设置生效。

## 验证

静态分析和设备初查确认 APK/安装版均为 9.6.13，设备截图的底栏为“首页、关注、我的”，上方有原生播放条。标签数量按运行时数据生成，不固定为五个。搜索目标已由 manifest 核实。

已通过 Debug/Release 构建、MeloX 原有 9 项单元测试、50 个导入源码/资源/许可文件的 SHA-256 一致性检查，以及两应用的注册表/三处作用域检查。`tools/verify-netease-apk.py` 对真实 APK 校验了 6 个类、22 个反射方法签名、版本和搜索 Activity。目标 APK SHA-256：`e436cae2aedd78586caa14a271caa6ca236555d4e8c41e7d8a79740a537fadba`。

系统 Gradle wrapper 要求 9.6.1，但本地未缓存且下载超时；本次使用本机已安装的 Gradle 9.7.1 和 JDK 21 离线构建，没有修改 wrapper。

当前输出 `dist/LiquidTab-2.1.90-MeloX.apk`，versionCode 308。使用与设备现有模块相同的 Android Debug 证书签名；证书 SHA-256 为 `c18894c788ecf87e43e37ad72b5d63786862661e85ac9ec4362a6635b2b5c8e9`。这是本地测试安装包；此前各版安装包仍保留作为回退版本。

2.1.42 初次构建时设备通道反复 offline；后续已恢复，设备包信息和截图确认 2.1.42 的 MeloX 标签栏正在网易云中运行。2.1.43 构建、签名及 6 类/22 个原生反射签名验证通过。用户要求停止通过远程 ADB 传 APK、由用户自行测试；已停止本次 adb install 客户端。2.1.43 的迷你播放器视觉、播放暂停、切歌、滚动收缩和原生播放页往返尚待用户实机验收。

2.1.43 安装包 SHA-256：`109a6b9bbb903cc003069ff814aa32c28a4340fc109b11ff43a4bf5d79abbd72`。

2.1.44：5 项新增手势测试、Debug/Release Kotlin 编译、Release 打包、签名、版本、作用域及 50 个导入文件一致性检查通过。未操作设备，收缩触发仍待用户实机验证。安装包 SHA-256：`d87a71e980d90a72a76392dd8aef9ea4ef535089f0f8673dae2ad3478d4bfe1f`。

本地运行证据与原模块 APK 备份放在 `C:/tmp/liquidtab-netease/`，不纳入仓库。

## 2.1.45 热修复类加载器修正

用户确认 2.1.44 仍不收缩。设备包信息确认 versionCode 262，LSPosed 日志有 user scroll observer 注册，但没有 minimized 变化。对运行中 PID 18343 临时读取宿主状态：hosts=1、disposed=false、minimized=false、overlayRect=(0,2338)-(1272,2800)；对 x=636、y=700/1200/1800/2200 调用原命中方法均能返回 MixContainerRecyclerView。未修改手势阈值，也未改写应用数据。

同进程存在两份 MainActivity Class：安装包 PathClassLoader 的 hashCode 为 157702133，实际 Activity Class 的 hashCode 为 216182609，后者来自 `tinker/patch-3be8cda0/dex/tinker_classN.apk` 的 DelegateLastClassLoader。先前在 Application.attach 时通过 lpparam.classLoader 查找并挂接的是原始类；实际页面运行热修复类。由真实实例解析触摸入口是此次修复的核心，继续调整列表命中或阈值不能解决这份类不一致。

NeteaseAdapter 现在在 beforeNavigationScan(Activity) 内解析 activity.javaClass 的真实 dispatchTouchEvent，并按实际 Class 去重；不在 attach 阶段提前加载 MainActivity。NeteaseMeloXPlayback 改为接收 activity.javaClass.classLoader，避免 Context.classLoader 仍指向原始包加载器时读取错误服务类。新增 live scroll/live media 的 Class ID 和 loader 类型日志。

新增包通过 Debug/Release Kotlin 编译、Release 打包、5 项手势测试、签名和版本检查。临时把输入转到热修复类的实时验证探针连接超时，没有取得修复后收缩成功的设备证据；不把根因确认当作新包已实机通过。按用户要求不通过远程 ADB 传 APK，新包交由用户安装验收。

2.1.45 安装包 SHA-256：`2432dc1f775035722d3666782bad04e55a9457ae9765001959d7fb354ced9459`。

## 2.1.46 底部纯色与内容截断

用户在 2.1.45 提供的截图确认已进入收缩形态，但底部是纯色，上方卡片/图片被水平截断。对运行中 PID 1815 读取实际布局：窗口与 top_header 高 2800px，top_header.paddingBottom=189px，mainActivityViewPager 使用 TopHeaderLayout.LayoutParams，实际高 2611px；原有针对 RelativeLayout.ABOVE 的处理不能消除这份 padding。供参考的 TopHeaderLayout.onMeasure 也明确把 getPaddingBottom() 加入子视图的测量扣除值。

运行时 minPlayerBar 与 minPlayerBarContainer 的 background/foreground 均为 null，minPlayerBar.alpha=0；独立 navigationBarBackground/navCenterBackground/navigationBarBackgroundPadLand 和分隔线当时均为 GONE。不能仅凭截图把浅色圆角片段认定为仍在绘制的原生播放条，更不能通过删除页面卡片背景掩盖截断。

新增 NeteaseBottomChrome 只管理识别过的底部装饰层与 top_header 的底部留位。适配启用时清零该底部 padding，等待原生重新测量后再录制背景，保留页面真实卡片和图片。独立导航背景/分隔线隐藏，播放条父容器表面仅在 MeloX 接管媒体时清理；禁用或销毁恢复保存的表面及 padding。未改 MeloX 材质、胶囊几何、收缩阈值或播放器控制。

本次仅进行了运行时读取，没有在设备上改写 padding，也未传输 APK。新包视觉效果由用户安装后验证。

2.1.46 已通过 Debug/Release Kotlin 编译、Release 打包、签名/版本检查、作用域和 50 个导入文件的一致性检查。安装包 SHA-256：`7440a3be2bbc43f3882c6219550a7effea88dfaebb3220a78302e3e83d178694`。

## 2.1.47 常驻白色圆角占位层

用户确认 2.1.46 仍有白色圆角块，且它一直浮在底部、不随内容滚动。读取新进程 PID 22048 的真实布局，确认 top_header 和 mainActivityViewPager 均已为 2800px，2.1.46 的留位修复已生效。将宿主的原生 RenderNode 通过 HardwareRenderer.createHardwareBitmap 离屏导出，与真实屏幕对照，白色圆角块也存在于不含 MeloX 的原生图像中。此过程没有隐藏屏幕上的控件或改写页面数据。

最终命中结果：`com.netease.cloudmusic.discovery.view.module.infinity.view.HomePageInfinityPlaceholderView` 位于 DiscoverSpinnerSwipeLayout 下，是实际推荐列表容器的兄弟层。它的子 View 的背景是 GradientDrawable；全局位置 (56,2674)，尺寸 (1160,1808)，在窗口内只露出顶部一部分，正是固定白色圆角块。真实推荐内容位于另一个 sibling 的 recommend_mix_container_root/mixContainerRecyclerView 下。先前把该白块归为“导入歌单内容卡片”的判断不准确，现由这份运行时归属更正。

新增 NeteaseInfinityPlaceholder：只匹配这一精确类名，并从同一个父容器查找真实 mixContainerRecyclerView。仅当该列表可见、尺寸有效且 adapter.getItemCount()>0 时把占位层 alpha 置零并排除其触摸/无障碍入口；不改 visibility、尺寸或原生绑定逻辑。列表无数据、适配停用、视图替换或销毁时恢复原状态。真实列表、卡片图片、标题与 MeloX 绘制不做改动。新包仍由用户自行安装验证，未通过远程 ADB 传 APK。

对照证据保留在 `C:/tmp/liquidtab-netease/white-rect-lit.png`、`native-without-melox.png` 与相关只读探针源码中，不纳入仓库。

2.1.47 已通过 Debug/Release Kotlin 编译、Release 打包、签名/版本、作用域与 50 个导入文件一致性检查。安装包 SHA-256：`e8dec88e25db4d236443d453a4f7300481217665995256c7e08fbf77e90074f1`。新包占位层隐藏效果尚待用户实机确认。

## 2.1.48 透明文字的背景合成

用户明确异常为“文字几乎没被模糊”，图片处理正常。检查之前从真实原生 RenderNode 导出的 native-without-melox.png：PNG 为 RGBA，(0,0)、(0,1800)、(0,2600)、(0,2700) 均为 (0,0,0,0)。页面内容源没有包含原生祖先窗口/主题背景；图像自身通常不透明，而文字以透明字形覆盖，因此模糊后的字形仍与下方未处理的原字混合。

新增 NeteaseBackdropScene，在记录原生内容之前先绘制不透明主题 colorBackground，再按从根到内容的顺序绘制真实祖先 background Drawable，保持窗口坐标对齐及原生渐变/图片背景。仅调用 Drawable.draw，不录制祖先 child tree，避免把 MeloX 本身录入采样源；临时 Drawable bounds 在绘制后恢复。然后记录原生文字与图片，仍由未改动的 MeloX 库执行原版振色、2dp 模糊和折射。没有对图片增加额外模糊或使用偏移截图冒充采样。

本次没有通过远程 ADB 传 APK，新版文字模糊和主题背景一致性由用户本地安装验证。

2.1.48 已通过 Debug/Release Kotlin 编译、Release 打包、签名/版本、作用域与 50 个导入文件一致性检查。安装包 SHA-256：`052b560152b4f7cd228fab87322d05563a2c4803ffca2924e8b45181bfbd1ce2`。包名保持 `io.github.liquidtab.bilibili`，versionCode 266；实机视觉效果尚未验收。

## 2.1.49 原生标签点击入口

用户报告底部三个标签均无法点击。此前 select 仅对 navigation.getChildAt(index) 执行 performClick，该 View 来自标签模型 g0.h()，实际为 navigationSingleTabContainer 的外层 View。反编译用户提供的 9.6.13 APK 确认：真正的点击回调位于 g0.b.c(tabCode)，调用 g0.l(TAB_CLICK)，再进入 NavigationTabLayout.t(tab, action)，由该入口执行拦截器、重复选择和选中通知，已绑定的原生 ViewPager2 监听器负责切页。

适配改为 NavigationTabLayout.k(index) 获取真实标签模型，使用该导航实例的实际 ClassLoader 取得 TAB_CLICK 枚举，再调用模型 l(action)。选中状态仍读取原生结果，保留原生拦截行为。新增对应反射签名的 APK 校验。未修改 MeloX 库的触摸或材质代码，未通过远程 ADB 传 APK；实际切页待用户安装确认。

2.1.49 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、50 个导入文件一致性及网易云 APK 的 7 类/25 个反射签名检查。安装包 SHA-256：`427ff30f1a1d09edc6aade223cd9e6e5ff1e55506356d9fdb05d51f9ec72e6ba`。版本码 267，实机点击效果待验收。

## 2.1.50 音乐波纹采样

此前宿主对 MeloXIOSMiniPlayer 传入的 audioSample 固定为 Idle.copy(isPlaying)，能显示动态条但数值不变，因此音乐波纹没有实际接入。现在改为 media::audioSample，保持原库 50ms 更新与原版四条波纹绘制代码不变。

从用户提供的 APK 确认 MainProcessPlayService.getAudioSessionId() 会通过实际播放服务/跨进程代理取得当前会话。随媒体状态读取该 ID，仅对大于零的会话建立 Visualizer，取 512 点 unsigned PCM 波形和 signed complex FFT。用 RMS 攻击/释放包络、瞬态和低频幅值驱动 energy/beat/downbeat；这里的 downbeat 是供原版动态条消费的低频强度，不声称已实现节拍/强拍识别。新增纯算法测试验证 unsigned 静音、强弱变化及衰减、复数低频与 DC/Nyquist 排除。

暂停、切歌/会话变化、迷你播放器隐藏、页面 onStop 和销毁均释放 Visualizer。不会附加 session 0 的设备混音，也不录麦克风、不修改目标应用权限。Android 的 Visualizer 受 RECORD_AUDIO 等系统条件限制，采样失败或音频会话不可用时保留原 MeloXAudioReactiveRuntime 的播放进度回退公式，并保持 hasAnalysis=false；只在确实取得音频数据时为 true。回退与首次采样连接写入 LiquidTab/MeloX 日志，失败重试间隔 10 秒。参考 [Android Visualizer 文档](https://developer.android.com/reference/android/media/audiofx/Visualizer)。

本次未通过远程 ADB 传 APK，真实设备的采样是否允许、音乐强弱跟随及暂停恢复效果待用户本地安装确认。

2.1.50 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、50 个导入文件一致性及网易云 APK 的 7 类/26 个反射签名检查。3 项音频包络和 5 项手势单元测试通过。安装包 SHA-256：`cd08e11847540381ca52f2865b93758dfd15e4c8b11e79bd3796fb3c50a05a5b`，versionCode 268。实机采样和波纹效果待验收。

## 2.1.51 自定义导航栏与搜索目标

用户截图显示网易云允许单独开关“底部导航栏显示搜索/笔记”，并指出此前额外搜索按钮打开的是另一页。旧实现只按 getTabCount 截取固定 AppTab 列表，搜索始终绘制，并直接打开 SearchActivity，未遵循原生导航定制。

现在每次同步从 NavigationTabLayout.k(index) 读取真实 g0 模型，调用实际 DEX 中的 j()（JADX 语义名 getTabCode）获取 tabCode，h() 获取真实标签 View，并按 View.visibility 筛选。保留原生顺序和 index，映射稳定的语义槽位，笔记插入或移除不会改变“我的”等身份。search 单独进入 MeloX 右侧胶囊，只有原生列表含可见 search 时绘制；点击仍通过该模型 l(TAB_CLICK) 进入原生搜索标签页，完全移除独立 SearchActivity 跳转。笔记使用 MeloX 自带 Book 图标。

MeloXTabBar/Scaffold 与内部 Chrome 新增默认 true 的 showSearch 参数，仅控制搜索绘制和宽度预算；隐藏时释放展开导航宽度及收缩播放器右侧占位。保留原材质、弹簧、默认搜索布局及其他渲染源码。两处库扩展的原始 baseline SHA-256 与 merged SHA-256 分别记录在 docs/melox-import.json 的 localChanges，原 50 文件 baseline 不覆盖；校验工具验证 48 文件原样和 2 个有记录的扩展。

新增映射测试覆盖搜索/笔记四种开关组合、原生重排/非连续索引及未知标签不占用已知身份。实际原生签名校验覆盖 7 类/28 方法。用户仍自行安装验收，未通过远程 ADB 传 APK。

2.1.51 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、48 个导入文件原样及 2 个有记录扩展的哈希、APK 的 7 类/28 个反射签名检查。3 项导航映射、3 项音频包络、5 项手势和 9 项 MeloX 单元测试通过。安装包 SHA-256：`d7602e5e903f23adfcf1c76b00665b4eb4e0e40fd48f207949d7e99406b17158`，versionCode 269。原生设置切换后的真实显隐与搜索页面跳转仍待用户实机验收。

## 2.1.52 歌手名下沿裁切

用户截图显示日文歌手名下沿有轻微裁切。检查 MeloXIOSMiniPlayer：字号已按 dp 转换，不随 fontScale 放大，但歌手 Text 仍被 Modifier.height(15.dp) 固定约束，fallback 日文/CJK 字体的下降部可能超出该行盒；已有的播放器内容区留白修正未解除这个文本自身的限制。

将主条目和横滑相邻条目的歌手行改为 heightIn(min=17.dp)，允许 Text 按实际字体度量测量，artistLineHeight 同步 17dp。字号、48dp 外壳和其他控件保持原值；新增的 2dp 行高使用此前内容区的余量。修改记录加入 melox-import.json，保留原 baseline SHA-256，当前校验为 47 个原样导入文件及 3 个有记录扩展。未通过远程 ADB 传 APK，截图中相同歌手名及不同字体的实机效果待用户验收。

2.1.52 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域及导入文件哈希检查。安装包 SHA-256：`953e5677dd194719f94a0f406a73193fdf2bc35dbbc09953ae9c9f25bfc58ce4`，versionCode 270。尚未实机确认文字显示。

## 2.1.53 日文标题导致整组下移

用户进一步澄清：异常由日文歌名触发，整组文字向下偏移后歌手才被裁切；之前只归因于歌手行自身高度的判断不完整。静态检查确认两行 Text 在同一个受限 Column 内按各自测量高度堆叠，标题 fallback 字体增加的 ascent/descent 或段落留白可改变标题占用及歌手位置。Compose 的固定 lineHeight 也可能在首尾添加空间保护较高字体，不能仅凭指定 15dp lineHeight 假设实测恒为 15dp。参考 [LineHeightStyle.Mode 文档](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/style/LineHeightStyle.Mode)。

新增 MiniPlayerTextRows：两个 Text 各自在不受垂直剩余空间挤压的约束下测量，分别读取 FirstBaseline。用内容区中心确定独立的标题/歌手基线（相隔 16dp），通过各自实际 baseline 修正放置位置。标题测量变高不会再推移歌手；内容区展开/收缩时两条基线一起随中心移动。保留字号、字体、原版壳体和触摸区域；当前条目及相邻条目共用该布局。新增基线回归覆盖标题度量变化及展开/收缩中心移动。尚未进行实机字体视觉验收，未通过远程 ADB 传 APK。

2.1.53 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域及导入文件哈希检查；MeloX 的 9 项既有测试和 2 项基线回归通过。安装包 SHA-256：`9aa302d0a78b0bca62fe241c2480eb8613f5cf24a28cc86df91256943763640c`，versionCode 271。尚未实机确认日文标题的视觉效果。

## 2.1.54 共享容器打开原生播放页（已在 2.1.57 撤销）

用户要求点击播放条后形状扩展到播放页，使用共享元素。MeloX 的 sharedBounds/SharedTransitionScope 只连接同一 Compose 树，现有打开动作通过原生 miniPlayBarReallyRoot.performClick() 进入独立的 PlayerActivity，不能直接套用同树的原版共享宿主而保留原生页面。

宿主将实际 MeloXIOSMiniPlayer 放入 AndroidView 承载的 ComposeView，继承父 CompositionContext、生命周期及 SavedState，因此原有主题、背景采样、音频、紧凑进度和交互保留。该实际 View 作为源共享元素，不创建静态截图或替代播放页。

新增 NeteasePlayerTransition：在 Instrumentation.callActivityOnCreate 前为首页/本次目标播放页开启 FEATURE_ACTIVITY_TRANSITIONS；在明确的迷你条点击之后，仅拦截同一源 Activity 在 2 秒内发往精确 PlayerActivity 的启动。合并原始 options 与 makeSceneTransitionAnimation 结果，标记该 Intent。目标 onCreate 完成后给原生 android.R.id.content 绑定同名共享元素，以 ChangeBounds 和自定义圆角 Transition 同步执行 480ms 变换。只有标记的播放页将 finish 导向 finishAfterTransition；重入有防护，失败保留原始关闭。其他原生页面及其他入口不加该标记。不同设备转场缩放、返回和原生手势衔接仍须实机验证。

静态核对用户 APK 的 PlayerActivity 有真实 onCreate(Bundle)/finish() 方法，后者调用 super.finish() 后继续自身清理；底层关闭桥不跳过这些外层清理。JADX 对该大类报告 2 项反编译错误，核对仅引用可读的创建/关闭方法，不将未恢复代码当作证据。APK 反射契约扩展为 8 类/30 方法。

参考 [Android 跨 Activity 共享元素 API](https://developer.android.com/reference/android/app/ActivityOptions)：两端窗口必须支持 Activity transitions。当前只接容器形状，尚未单独匹配原生封面、歌名等子元素。未通过远程 ADB 传 APK，原生播放页真实过渡效果待用户安装验收。

2.1.54 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、导入文件哈希和 APK 的 8 类/30 个签名检查。安装包 SHA-256：`c7a978f0fa11e664983cce2b770409f01b8d148eca8cdf90ff9ceef675a4136e`，versionCode 272。尚未验证实机转场，也未宣称原生播放页已接受共享元素映射或动画视觉验收通过；可用 PlayerTransition 日志区分启动和目标绑定是否命中。

## 2.1.57 撤销共享过渡

用户明确要求撤销刚刚的修改。删除 NeteasePlayerTransition，移除其 hook 注册、共享源 View 字段、AndroidView/嵌套 ComposeView 及启动前 arm/cancel，恢复 2.1.53 的直接 MeloXIOSMiniPlayer 绘制和原生 miniPlayBarReallyRoot.performClick() 打开方式。APK 契约检查恢复 7 类/28 方法。此前底栏定制、音频采样、日文标题/歌手独立基线布局保留；工作区后来加入的 2.1.55/56 哔哩哔哩修正也保留，不执行整仓库回退。版本递增至 2.1.57/275 以便覆盖安装，不通过远程 ADB 传包。

2.1.57 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、导入文件哈希及 7 类/28 方法 APK 契约检查。源码搜索确认无 NeteasePlayerTransition、sharedMiniView 或新增嵌套 AndroidView 残留。安装包 SHA-256：`6b410f193b99fb89ebf348b4a13591b419e783bae96bf113e01e8d54c2ec0c0c`。需安装并强行停止/重开网易云，旧进程中的 hook 才会随进程退出卸载；未进行设备安装或运行时验收。

## 2.1.58—2.1.61 顶部渐进模糊与液态玻璃

用户提供新 ADB `192.168.1.148:36029`，随后明确回复“现在可以传”，允许通过 ADB 传输安装包进行实机测试，取代此前不通过远程 ADB 传包的限制。设备为 ColorOS V17.0.0，system_material_blur_enable=1。运行时只读探针确认原生 title_layout 位于 (0,141)—(1272,323)，tabLayoutBgView 高 305px；推荐列表所在页的外层 FrameLayout.paddingTop=305，RecyclerView 自身原 top padding=0。

新增 NeteaseTopBar，保留原生菜单、分类与搜索控件。把页面外层固定顶部留位移入纵向 RecyclerView 的 content padding，关闭 clipToPadding，使内容可滚到顶栏与状态栏后。2.1.58 实测发现 padding 迁移后首屏位置上移，2.1.59 增加布局前后首个子项窗口位置比较，通过 scrollBy 差量保留可见内容锚点。2.1.59 首屏截图中卡片重新位于顶栏下方；其安装包 SHA-256 为 `7e6c49951043a2736198ca484b1f6779fa049fe97513ce9e122a6e106efcb195`。

原 BilibiliProgressiveBlur 的实现移入 rendering/ProgressiveBackdropBlur，原适配文件保留类型别名，公开调用接口及 ColorOS 门控/参数保持一致。网易云在原生标题下方插入不可触摸的兄弟模糊层，覆盖状态栏、标题及向下 24dp 的过渡。日志已命中 `scene=netease-home backend=coloros17-system radius=30->0 speed=3`，滚动截图确认内容进入顶栏后逐渐模糊。非 ColorOS/系统不允许模糊时保留现有 GPU 模糊与透明度渐变回退；该回退不是系统连续半径渐进效果。

用户进一步圈定顶部导航要求液态玻璃。2.1.60 将原 BilibiliTopBarGlass 提取为 rendering/NativeViewportGlass，旧适配保持类型别名；网易云将其作为 title_layout 的背景，水平内缩 10dp、垂直内缩 3dp、圆角最多 26dp，使用已有 RuntimeShader 折射、配置的 2dp 模糊和高光描边。玻璃只采样列表分支的 RenderNode，不读取包含自身的祖先；先补上实际祖先 ColorDrawable 底色，避免透明文本漏出清晰原字。停用或解绑时恢复原背景、留位、clipToPadding 及装饰 alpha。

2.1.60 已安装到设备，首屏和滚动截图确认顶部胶囊可见，菜单点击可打开原生抽屉。点击“音乐”能切页，但该页采用另一条列表分支，旧版只识别 mixContainerRecyclerView，导致材质撤下。2.1.61 改为在 arkViewPager 下查找当前可见的大面积纵向 RecyclerView，排除 ViewPager2 的水平 RecyclerView 和卡片轮播，并缓存被管理的留位祖先，避免其 padding 清零后被误判为新的父层。

实测证据保留在 `C:/tmp/liquidtab-netease/top-258-scroll.png`、`top-259.png`、`top-259-menu.png`、`top-260.png`、`top-260-scroll.png`、`top-260-menu.png` 和 `top-260-category.png`，不纳入仓库。当前测试是设备的深色/红色皮肤，尚未覆盖其他 ROM、浅色主题及所有分类的数据形态；未恢复已撤销的播放页共享过渡。

## 2.1.62 左右独立玻璃圆钮

用户要求“左右两个分开”。新增 NeteaseTopGlass，将单个通栏背景拆成左菜单、中央分类、右搜索三块独立 NativeViewportGlass，各自采样、折射与描边。左右圆钮直径最多 44dp，跟随实际原生按钮中心定位；中间胶囊使用两圆钮之间的空间，左右留出 4dp 间隔。三块只作为 title_layout 的绘制背景，不挪动、替换或拦截原生按钮和分类控件。

2.1.62 已通过 Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域及导入哈希检查，并安装到用户授权的 ADB 设备，包信息确认 versionCode=280、versionName=2.1.62-bilibili。`top-262.png` 确认推荐页为三个分离的玻璃表面；点击原生“音乐”分类后 `top-262-music.png` 确认分类切换成功且玻璃仍在，并可看到列表内容穿到顶部后方。当前进程启动日志检查未发现 FATAL EXCEPTION 或 LiquidTabTopBar 采样失败。已点击返回推荐页。安装包 SHA-256：`e8cb3b6c104cbc54b3ec913ac6093c66d77dc08da569d6153fe853ae0aba6714`。新截图均位于 `C:/tmp/liquidtab-netease/`。仅此设备/当前皮肤实测，未宣称所有分类、主题和 ROM 均已验收。

## 2.1.63/64 菜单居中和分类留白

用户截图指出菜单图标不居中、中间不够紧凑，首尾“心动/听书”缺少内边距。运行时读取确认菜单为 CENTER_INSIDE 的矢量图，图片框 84×84，矢量 bounds 98×98；分类 viewport 原宽 942px，内层五项各约 168px，原生还保留额外间距。新增 NeteaseTopControls 可逆地管理图标、分类 viewport 和原生 TabView 的布局。

图标按 drawable 实际 alpha 着色边界中心经 ImageMatrix 映射后对齐。菜单以整个容器中心为目标，兼顾 99+ 消息角标增加容器宽度；搜索以自身图片框中心对齐。只在 drawable 或相关几何变化时重新计算，不逐帧重绘 CPU 位图。中间背景及分类控件高改为 40dp，viewport 向内收，两端各加 12dp padding，分类文字字号保留。停用时恢复原生 params、padding、minimumWidth、translation 和布局状态。

2.1.63 首轮实测仍出现“听书”截断。反编译 MusicTabLayout 确认其 scrollable 模式在 onMeasure/updateTabViews 中重新写回最小宽度和间距，单改 LayoutParams 不够。2.1.64 通过原生 setter 关闭新/笔记间距模式，设置 tabMinWidth=0、MODE_FIXED=1、GRAVITY_FILL=0；保存真实原生字段，恢复时回写并调用原有 applyModeAndGravity。补充原生 MusicTabLayout 的 7 个公开签名，APK 契约检查扩展到 8 类/35 方法并通过。两个只读 Frida 后续探针发生 attach timeout，因此布局模式的依据改用用户提供 APK 的静态反编译与新包截图验证，没有将超时当作运行时成功。

2.1.64/65 实测发现把 padding 放在滚动 viewport 或内部 strip，仍会被原生自定义测量抵消部分有效宽度；2.1.66 截图中“听书”已完整，但两端留白仍不对称。2.1.67 将实际 viewport 左右边界各放在玻璃边缘内 12dp，viewport/strip 自身不再额外加横向 padding，让原生 fixed/fill 直接按真正可用宽度分配五项。菜单图标改为按父菜单容器中心对齐，消息角标改变容器尺寸后也重新计算。

## 2.1.66/67 分类切换闪动

用户补充“切换标签之后这个页面都会闪一下”。旧 NeteaseTopBar 把标题、列表和父容器视作同一个生命周期：每次不同列表出现或切页中间无可见列表时都会 restore，撤掉玻璃、恢复原生 tab mode 和外层 padding，然后重建。这会产生额外布局和采样源切换。

2.1.66 将顶栏生命周期与列表拆开：标题 View 不变时保留 controls/glass/blur，分别记录每条已访问列表的留白状态，缓存页切换不再恢复外层 padding。采样改为 arkViewPager（标题与模糊层的内容兄弟分支），随原生水平切页动画连续变化，不含玻璃自身。临时未找到可见纵向列表时仍保留顶栏；只在实际标题视图销毁/替换或禁用时统一恢复。脱离窗口的列表清理缓存，仍保留首个子项锚点补偿。

已录制 `C:/tmp/liquidtab-netease/top-266-switch.mp4` 并导出 4fps 对照图 `top-266-switch-contact.png`。首次进入未加载的音乐页仍出现原生加载/占位过程；随后推荐↔音乐的多次缓存页切换没有再次出现该整页空白阶段。该录屏是 2.1.66，2.1.67 只继续收紧中央 viewport 的几何留白。运行时探针还出现 SELinux policy ENOMEM/attach timeout，未更改 SELinux 模式或尝试绕过该失败。

2.1.67 实机 `top-267.png` 已显示完整“听书”和对称端点，但实际留白仍小于预期。2.1.68 在原生 strip 实测文字区域上增加自适应等比 fit：由左右玻璃圆钮实际中心算出中间胶囊，再扣除每侧 12dp，用所有标签 TextView 的真实布局边界计算统一缩放；文字和原生指示器一起变换、统一居中，保留 View 层级、原生选择回调及 Android 触摸逆矩阵。仅必要时缩小，不拉伸字形、不放大字号；停用恢复原有 scale/translation。此处理避免继续依赖该自定义控件不完全遵循的标准 padding 测量。

2.1.68 最终包已通过 Debug Kotlin 编译、Release 构建、APK 签名/版本检查、导入哈希、作用域与 8 类/35 方法契约检查。已安装，设备包信息确认 versionCode=286、versionName=2.1.68-bilibili。`C:/tmp/liquidtab-netease/top-268.png` 显示菜单居中、中央五项标签完整且首尾有留白；`top-268-switch.mp4` 为最终包 9 秒录屏，`top-268-switch-contact.png` 为 4fps 对照图，推荐/音乐四次缓存页切换未观察到整页空白阶段。这不排除短于采样间隔的异常，也不代表首次原生数据加载已消除。APK SHA-256：`48675b76c115632212282bd8ec46a1202462ca9c76e222253a793af9b4926293`。其余分类、浅色主题及其他 ROM 未实机回归。

## 2.1.69 顶部跟随应用配色

按用户要求，NeteaseTopBar.update 不再接收宿主底栏的 dark 参数。顶部仅检查 tl_custom_theme 内可见标签的原生文字配色，以最亮标签的 luminance 判断材质明暗，兼顾原生选中态和自定义皮肤；不采集菜单消息角标。标签尚未显示时读取 ResourceRouter.getInstance 的 isNightTheme/isBlackTheme，失败时使用浅色默认值，不回退到系统 uiMode。玻璃和渐进模糊在同一次 refresh 中更新，原生主题切换后可立即刷新，无需重建标题；底栏设置保持原有逻辑。

已有 MainActivity 反编译源码使用同名主题接口，DEX 契约检查新增 ResourceRouter 三个签名后通过（9 类/38 方法）。本次 REA 查询因未配置 REA_JADX_MCP_JAR 返回 capability_unavailable，未调整工具配置，也未把该调用当作成功证据；签名依据为本地 APK 的 DEX 检查及已有源码。应用与系统主题不同步组合仍需独立实机验收。

2.1.69 Debug/Release Kotlin 编译、Release 构建、签名/版本、导入哈希及作用域检查通过。已安装到 192.168.1.148:36029，设备确认 versionCode=287、versionName=2.1.69-bilibili，重启网易云后 `C:/tmp/liquidtab-netease/top-269.png` 确认当前红色皮肤的顶部仍正常显示。没有更改设备系统主题或网易云主题设置，尚未验证全部明暗组合。APK SHA-256：`1acb45b36e9fb1799fcd7c913392f285359c7f2185f231846a4aa95d2a4b1fe1`。

## 2.1.70 侧栏覆盖底栏

用户截图显示抽屉打开时 MeloX 底栏仍压在侧栏上。旧宿主包裹 android.R.id.content 的全部子树，再在最外层添加 ComposeView，导致原生抽屉和遮罩都在它下方。目标 APK 的 `res/layout/bzt.xml` 经 aapt 解码确认 HackyDrawerLayout 有两个直接分支：主内容 FrameLayout 与带 START gravity 的 ScrimInsetsFrameLayout 侧栏。

NeteaseAdapter 改为沿原生 navigation 的祖先查找父类名为 HackyDrawerLayout 的主内容 FrameLayout，仅把这一分支传入 MeloX 宿主。采样 native 和 ComposeView 仍是兄弟节点，抽屉面板及遮罩都在它们外层，由原生 DrawerLayout 负责绘制顺序、滑出动画和输入拦截。没有把玻璃放回采样树，也没有通过打开抽屉时隐藏底栏模拟覆盖；释放宿主仍只恢复自己包裹的内容。未识别到该结构时不安装宿主，避免重新回退到错误的全窗口覆盖层级。

2.1.70 编译和签名检查通过后安装，但实机启动崩溃，不能作为可用版本。11:08:15 的 crash buffer（PID 23523）报告 IllegalStateException: ViewTreeLifecycleOwner not found from FrameLayout，R8 mapping 将 gk0/t/cm2 对应到模块 Compose 的 InlineClassHelperKt、AbstractComposeView 和 WindowRecomposer_androidKt。移到抽屉内部后，默认窗口重组器查找落在应用窗口根节点，找不到模块 AndroidX 生命周期 owner。

2.1.71 为 ComposeView 显式提供由 AndroidUiDispatcher.Main 驱动的独立 Recomposer 和协程作用域，继续保留原有 CompositionOwner 与 SavedStateRegistryOwner；dispose 同时取消重组器和作用域。不改应用窗口根节点的 tags，也不覆盖原生应用的 LifecycleOwner。

2.1.71 Debug/Release Kotlin 编译、Release 构建及签名通过；已安装，设备包信息 versionCode=289、versionName=2.1.71-bilibili。冷启动 am start -W 返回 Status ok / COLD，进程 PID 7099 持续存活，该 PID 的 crash buffer 为空。`C:/tmp/liquidtab-netease/home-271.png` 确认底栏与播放条已显示；`drawer-271c.png` 确认侧栏覆盖左侧底栏及播放条，右侧搜索受原生遮罩变暗。验证期间用户同时切换其他应用，关闭侧栏后的截图没有留在网易云，因此不将该截图计为关闭状态验收；未继续操作其他应用。安装包 SHA-256：`21c42d37f14e9a0eb9c6d93b90763a7222bea719c67bb26a649cbf29ebfb3de2`。2.1.70 保留为故障证据，不推荐安装。

## 2.1.72 播放条横滑停顿

源码发现旧实现逐个拖动事件 launch 协程调用 Animatable.snapTo，释放后又等待整个弹簧动画结束才发送原生切歌命令；状态仅在 100ms 回读一次或 500ms 常规轮询更新。原先 holdIncoming 还在屏宽 82% 处提前将预览行置零，产生位置跳变。这些是源码确认的额外调度、串行等待和不连续位移，未取得实机帧时间数据，不将其描述为唯一性能瓶颈。

拖动改用同步 mutableFloatState 位移，只有开始/释放/取消时启动动画协程。释放时快照当前及相邻歌曲，立即发送一次原生切歌命令，与弹簧收尾并行；收尾期间保持旧歌曲和预览内容，新的原生状态不会中途重置位移。动画结束后才将滑入行固定在原位并等待原生确认。保留 1.5 秒超时回退；等待期间不重复提交横滑命令。原生状态在命令后 40/120/240/400ms 短时回读，保持已有单任务合并门控。直接沿用原生 playNextMusic/playPreMusic 与循环/电台规则，未增加乐观播放状态或改队列顺序。

Debug/Release Kotlin 编译、Release 构建、签名/版本、作用域、47 个未改导入文件及 3 个有记录扩展的哈希、9 类/38 方法 APK 契约检查通过。MeloX 11 项既有单元测试通过（5 导航、4 播放状态、2 文本基线），这些测试不覆盖设备手势帧率。库原始 baselineSha256 保留，仅更新此次本地改动的 mergedSha256 和说明。APK SHA-256：`54bddcd4ba31a41810d49e23934bef9f0c3430463c382b47affaad9f74a6b11b`，versionCode=290。ADB 192.168.1.148:36029 连接超时，未安装，也未实机验证横滑流畅度。

## 2.1.74 播客/听书顶部纯色层

用户报告播客及听书页渐进模糊下方仍有纯色遮罩。静态 APK 布局检查发现 tabLayoutBgView（0x7f09492a）并非唯一视图：`a_4.xml` 的首页框架和 `dje.xml` 的内容布局各有该 ID，其他页面布局也复用此 ID。旧代码通过 Activity.findViewById 只获取全页第一个，并且仅在 title 绑定时记录一次，不能处理缓存分类页延迟加载的同名背景。这为残留层提供了明确的遗漏路径，但尚未在设备上确认全部残留层身份。

NeteaseTopBar 现在遍历标题所在首页框架，按每个实际 View 分别记录原 alpha，抑制所有同名 tabLayoutBgView；160ms 布局扫描纳入新增的分类页，快速 refresh 也重置已管理背景被原生回调重新写入的 alpha。脱离窗口或停用时恢复原 alpha。仅按已确认的资源 ID 处理，不隐藏整个页面、标签、图片或根背景，也不修改共享渐进模糊 renderer。

保留当前工作区 2.1.73 的哔哩哔哩回复页回退改动，本次使用 2.1.74/versionCode 292，避免覆盖另一条任务的修复。ADB 127.0.0.1:15555 在初始读取截图时掉到 offline，未取得修改前的实时截图。

2.1.74 Debug/Release Kotlin 编译、Release 构建、签名/版本、导入哈希、作用域及 APK 契约检查通过。APK SHA-256：`8eb467ea2adc3cb006100f6d98fbeadd59c02403c2b7b877dfb8d792a46781e9`。构建后 ADB 短暂在线，尝试 adb install -r 过程中返回 abb_exec closed/device offline，未确认安装成功；播客/听书遮罩修复尚未实机验收。

## 2.1.75 原生折叠遮罩绘制

用户反馈 2.1.74 无变化，不能将同名背景 View 的遗漏视为已经证实的根因。当前 ADB 仍 offline，已请求恢复现场。继续阅读已有 APK 反编译 `TopHeaderLayout.java`，其 dispatchDraw（457–474 行）先 super.dispatchDraw，再在 mCurrentOffset != 0 且 mMaskColor != 0 时 drawRect(mMaskRect,mMaskPaint)，并绘制 MaskOverLayer；setMaskColor（858–864 行）同步更新 mMaskColor、Paint 与 alpha。因此这条纯色绘制路径独立于 View.background 和 tabLayoutBgView 的 alpha，前一修复不会触及它。

在标题所属首页框架内记录每个 TopHeaderLayout 的原生 mMaskColor 与公开 setMaskColor；启用顶部适配时用 setMaskColor(0) 跳过其额外遮罩段，保留子内容绘制和布局/滚动行为。原生回调重新写入非零颜色时记录最新值并再抑制，停用或脱离窗口时恢复；日志输出 suppressed drawn header mask color/id，可在恢复 ADB 后确认实际命中。未使用全局 dispatchDraw hook，也未清理列表或全屏播放器的任意纯色背景。本轮仅静态确认该绘制路径存在，尚未确认用户残留色块就是此路径。

2.1.75 Debug/Release Kotlin 编译、Release 构建、签名/版本、导入哈希、作用域及扩展后的 10 类/39 方法 APK 契约检查通过。APK SHA-256：`aa889d0af8c86f59cafa9a80a9483df9f3690bb99ca65c650e3f7e55d102aed6`，versionCode=293。ADB 持续 offline，未安装，未取得新增日志或实机验收，不宣称本次已消除用户报告的残留层。

## 2.1.76 React Native 正文留白

用户再次反馈无效，并提供 192.168.1.148:33139。设备确认安装的是 2.1.75/code293；用户停在播客页后，截图 `C:/tmp/liquidtab-netease/mask-ready.png` 和只读 Frida 层级探针（进程 9766）确认：tabLayoutBgView alpha 已为 0；arkViewPager 为全屏 1272×2800；实际正文使用 rn_root_view/VerticalFrameLayout，paddingTop=305，rn_content、RNHostGestureRootView、ReactSwipeRefreshLayout、ReactScrollView 都从窗口 y=305 开始，视口高 2495；ReactScrollView 子内容实际已滚到窗口 y=31，但被 y=305 的滚动视口裁切。于是顶部模糊只读到空白底色，清理背景 View 或 TopHeaderLayout 绘制遮罩均不会让正文进入该区域。

2.1.76 将 findVerticalFeed 扩展到 Android ScrollView（包含 ReactScrollView）及 NestedScrollView，排除水平 ViewPager 和 ReactHorizontalScrollView。复用原有外层留白转滚动 padding 和 clipToPadding=false；对 Yoga 负责布局的 ReactScrollView 内容保存原 top/translationY，以内容坐标补足转入的顶部留白，避免单设 Android padding 不移动 RN 子内容。保留滚动子项锚点和缓存页留白，禁用时恢复原状态。移除 2.1.75 的 TopHeaderLayout mMaskColor/setMaskColor 干预及相应 APK 签名要求，契约回到 9 类/38 方法。

两次只读探针取得上述实际层级；随后临时 padding 验证探针未返回输出，未将其当作修改已生效证据。Frida 注入器报告 SELinux policy ENOMEM，但未修改 SELinux 设置；各探针通过 Ctrl+C 退出，最终包验证通过重新启动应用清理注入状态。

最终 2.1.76 Debug/Release Kotlin 编译、Release 构建、签名、导入哈希、作用域及 9 类/38 方法 APK 契约检查通过，已安装到 192.168.1.148:33139，设备确认 code294/name2.1.76-bilibili。冷启动 Status ok，PID 26961 crash buffer 为空。`C:/tmp/liquidtab-netease/podcast-276.png` 显示播客页分类按钮及文字滚到导航/状态栏后方，被连续模糊；`book-276.png` 显示听书排行的封面与文字同样进入顶部模糊区域。对比 `mask-ready.png` 中原先 y=305 起才绘制正文，固定纯色区已不再遮挡滚动正文。当前蓝紫色自定义皮肤的两页已实机验证，其他 ROM/主题及 RN 页面全部交互未穷尽回归。APK SHA-256：`3ecb0afcba734c980a31deafbcf94b243697ff9de7b3e3e8d4ab924d6315e186`。

## 2.1.110 按用户要求直接限制拖拽范围

用户新截图显示 2.1.109 的覆盖层仍有图案截断、发布图案放大移出的异常，随后要求
直接限制拖拽范围。本轮删除图标覆盖层，恢复原生 View 动画与原生图标绘制路径。

关注页每轴最大位移限制为 4dp，并在每次按下时根据图标实际透明边距、原控件窗口
及至页头的祖先可用区域进一步收紧。测量失败、原生裁剪窗口不一致或无余量时
对应方向保持原位，不猜测更大范围。只在按下时做一次软件透明度测量，测量位图
立即回收，不参与显示。玻璃和原控件使用同一个受限位移；关注页关闭按压扩张，
保留按压高光及松手回弹，不改变原生图标大小、alpha、布局或监听器。
首页及其他应用继续使用原交互参数。

新增四项边界测试，覆盖极端手势、非对称留白及祖先范围交集、满尺寸发布图标
保持原位、已有裁剪不一致时不强制跳位。当前网易云单元测试 28 项通过。
Debug/Release 构建、Release lintVital、其他两个 flavor 的 Debug Kotlin 编译通过。

API 36.1 / host GPU 固定逐图标 Canvas.clipRect 测试页中，大幅向右下拖动后
红色图案边界从 `(662,552)-(732,622)` 变为 `(672,562)-(743,633)`，中心位移
10.5px（该密度下 4dp），尺寸不放大，边缘 1px 差为分数像素平移的抗锯齿。
原生图标 alpha/平移/缩放属性检查通过；松手后图标 ROI 像素恢复完全一致。
测试页不是网易云真机，当前仍无手机连接，实际页面仍待用户安装验收。

签名、16KiB zipalign 与网易云独立包作用域/隔离检查通过。交付
`dist/LiquidTab-2.1.110-netease-release.apk`，versionCode=328，18,644,950 字节。
SHA-256：`af2bda12140b9f134d6b5ada2a345a866bb1553c1855db786db44cc809a47f78`。

## 2.1.109 绕开图标父容器的固定绘制裁剪（已撤销覆盖层）

用户确认 2.1.108 仍是玻璃轮廓完整、内部图标被裁切。此前独立测试页没有模拟
父容器在 drawChild/dispatchDraw 中直接裁剪原始按钮矩形，因而只证明普通原生
动画能拖动图案，不能证明这种裁剪被绕开。

本轮先在相同测试页添加固定的逐图标 Canvas.clipRect，用 2.1.108 复现：拖动时
搜索/发布图案被截断，外层玻璃完整。原生 View Animation 仍在原父分支的裁剪
内执行。此为本地机制复现，没有取得当前网易云进程的裁剪实现或真机层级。

关注页改用临时 ViewOverlay，按同一玻璃矩阵绘制原生图标 View 的实时 draw 内容，
绕开其原父容器的 drawChild 裁剪窗口。包含背景、ImageView drawable 和菜单子项，
使用原生资源、状态及 imageMatrix，不使用截图或替代图标。活动期间暂存并隐藏
原控件 alpha，原控件继续接收原生事件；释放、停用、detach/release 时移除覆盖层并
恢复 alpha。布局、View 平移/缩放、原 Animation 与监听器不被替换。其他适配器的
Canvas 内容变换及玻璃材质保持原路径。

API 36.1 / host GPU 的同一固定裁剪用例：旧版拖动中红色发布图案像素边界为
`(694,573)-(749,639)`，右/下方为直线截断；新版为完整圆形
`(694,572)-(770,649)`，搜索图案完整。右下和左上两个方向的拖动均检查；释放后
两个图标的 ROI 像素均与静止时一致，原 alpha 恢复。玻璃边缘少量抗锯齿像素差
没有算作图标区域恢复失败。截图保存在 `captures/top-glass/netease-clip108-drag.png`
和 `captures/top-glass/netease-clip109-drag.png`。

本轮测试宿主最初在连续手势中触发上一手势的延迟断言，已用手势序号隔离；该
测试宿主仅位于 debug source set。修正后同一进程连续长按发布、搜索均触发原生
click 回调，透明度恢复断言通过，该进程无 AndroidRuntime 异常。
Release 不包含该页面。没有真机连接，网易云
实际关注页的图标、菜单及点击仍需用户验收。

Debug/Release 构建、Release lintVital、24 项现有单元测试、其他两个 flavor 的
Debug Kotlin 编译及网易云独立包作用域/适配器隔离检查通过；签名与 16KiB
zipalign 检查通过。交付 `dist/LiquidTab-2.1.109-netease-release.apk`，
versionCode=327，18,644,950 字节，SHA-256：
`bcac81c3d65f47ee77821ccc0c1909a8276d8a3f88c3ce8d023800d94f8c2298`。

## 2.1.108 图标随完整原生 View 拖动（用户确认内部图标仍裁切）

用户实测 2.1.107 图标没有跟随拖动，因此上一版的父容器 drawChild Hook 不作为有效
交付依据。Android 硬件加速的子项 invalidation 可以复用父容器 display list，不能
依赖每帧重新进入 drawChild；本轮移除上一版新增的 drawChild Hook 模式。

关注页按钮改用原生 View Animation，对完整按钮的背景、内容和缓存子 RenderNode
应用与玻璃相同的矩阵。原生动画驱动其所在绘制分支更新，不依赖 Xposed 图标绘制
Hook，不修改 View 的 translation/scale 或布局属性。矩阵计算与原 Canvas 内容
变换共用入口；原有菜单图形居中继续保留。按压开始保存已有 View Animation 并在
当前矩阵中组合；回弹结束、关闭效果、detach/release 时按所有权恢复，应用替换的
动画不被恢复逻辑覆盖。没有增加生产依赖或图片资源。

API 36.1 / host GPU 独立测试页使用普通 ImageView 和以背景绘制发布图案的 View，
放在缓存的嵌套 FrameLayout 中，不启用 Xposed 内容 Hook。两次拖动中两个图案均
跟随玻璃缩放和移动，圆形发布图案完整。第二次拖动时红色图案像素边界由
`(662,552)-(732,622)` 变为 `(691,570)-(767,646)`；释放后回到原边界，
按钮 ROI `(200,460)-(950,800)` 的 RGB 像素差全部为 0。运行时断言确认动画激活、
View 的 translation/scale 属性未变，释放后两个临时 Animation 均清除；无
AndroidRuntime 异常。这仅验证共享动画机制，未安装到用户真机或验收网易云页面。
模拟器测试临时将 animator_duration_scale 从 0 改为 1，测试后恢复为 0。

Debug/Release 构建、Release lintVital、24 项现有单元测试、其他两个 flavor 的
Debug Kotlin 编译及包作用域/隔离检查通过。签名及 16KiB zipalign 检查通过。
交付 `dist/LiquidTab-2.1.108-netease-release.apk`，versionCode=326。

## 2.1.107 关注页菜单居中与拖动裁剪（用户反馈图标未跟随）

用户截图显示菜单图形偏离圆形玻璃中心，右侧搜索和发布图案在拖动时出现直线截断。
关注页补用 `NeteaseTopControls.alignMenuIcon`：按原生 Drawable 的可见像素、
ImageView imageMatrix 和 padding 将菜单图形居中到原生点击容器，停用时恢复。
不对关注标题增加玻璃。

关注页操作按钮改在各自父容器的 `drawChild` 边界变换完整原生 View，覆盖背景、
图案及内部子控件，避免只变换 onDraw/dispatchDraw 内容而遗漏背景，或在控件固定
绘制窗口内移动图案。位移、缩放中心仍来自同一玻璃表面，父容器坐标计入 scrollX/Y；
沿用动画期间的祖先裁剪租约及回弹恢复，不修改按钮布局或接管点击事件。
该绘制模式仅由关注页按钮启用，其他适配继续使用原内容绘制边界。

定位依据为当前适配源码、本机 Android 37 ViewGroup/ImageView 绘制源码，以及
历史 `C:/tmp/liquidtab-netease/follow.xml`（菜单为 FrameLayout 内的 menu_icon，
searchIcon 为 ImageView，postBtn 为 View）。历史层级不代表当前设备状态；
REA Android provider 因未配置 JADX MCP JAR 不可用，未获得新的反编译或运行证据。
本轮离线构建，未安装或运行设备交互，实际居中、拖动和回弹仍需实机验收。

验证：网易云 Debug/Release Kotlin 编译、Release 构建（含 lintVital）、24 项现有
单元测试通过；共享绘制接口的哔哩哔哩和 MX Player Debug Kotlin 编译通过。
APK 的网易云独立包身份、作用域、MeloX/适配器隔离、签名及 16KiB zipalign
检查通过。交付 `dist/LiquidTab-2.1.107-netease-release.apk`，versionCode=325，
18,644,950 字节。以上离线检查不代表截图问题已经通过实机视觉验收。

## 2.1.79/80 关注、我的页顶部

按用户要求新增 NeteasePageTopBars，保留首页 NeteaseTopBar。关注页原生 socialAppbarContainer 高309px、paddingTop155px，friend_track_rn_container 的 paddingTop309px 把 React 正文放在顶栏下方；我的页位于 my_music_fragment_proxy_container，顶部为无固定资源 ID 的 RN ReactViewGroup，五个按钮保留原生事件，正文原本已全屏。

按实际控件位置绘制独立 NativeViewportGlass 表面，邻近按钮的表面合并为胶囊以避免相互重叠；标题用紧凑文字胶囊，控件隐藏/脱离窗口后不继续绘制旧表面。只清理顶栏范围内的大面积装饰背景，保留原生触摸所有者、图标、文字与选中态。各缓存页分别持有 session，不在切页时反复恢复和拆装。配色取原生页面底色亮度，缺失时取原生标题文字配色，不读取系统 uiMode。

渐进模糊放入实际纵向滚动分支的 ViewGroupOverlay，原生顶栏兄弟分支继续绘制在它上方；采样源为滚动子内容，排除 effect 和按钮玻璃。关注页将外层309px留白移入滚动内容，保存并恢复 padding/clip/translation；我的页不重复添加顶部留白。Overlay 采用滚动内容坐标，因此 blur.top 加 feed.scrollY，抵消滚动，固定到窗口顶部，覆盖状态栏及顶栏并在下方24dp渐退。

首轮 2.1.79 未命中两页：APK DEX 直接确认 ReactScrollView 继承 androidx.core.widget.AbstractOverScrollView，标准 android.widget.ScrollView 判断不足。扩展真实类型后，我的页暴露 UnsupportedOperationException: This method is not supported for ReactViewGroup instances，crash buffer PID27654 指向 Session 初始化时的 ReactViewGroup.setBackground。改用 APK DEX 校验存在的 updateBackgroundDrawable(Drawable) 私有桥接，避免调用被禁止的 setter；构造失败由调用方记录而不向帧回调抛出。新增对应契约，检查现为10类/39方法。2.1.79 不作为有效交付。

调试包实机 `C:/tmp/liquidtab-netease/follow-blur-test.png`、`mine-blur-test.png` 已确认两页按钮玻璃及渐进模糊，滚动后上方正文均模糊，原生按钮仍清晰。我的页崩溃修复后反复进入与滚动未再触发该异常。此前无 scrollY 补偿时，blur 会随内容滑出窗口；该几何问题已通过这两张截图验证修正。最终 Release 包仍需独立安装确认，不能把调试截图当作 Release 安装证据。

2.1.80 最终 Release 已构建、签名并安装，设备确认 code298/name2.1.80-bilibili。`follow-280-release.png`、`mine-280-release.png` 为最终包滚动截图，两页渐进模糊和按钮玻璃已显示；相邻右侧按钮合并胶囊，隐藏的旧标题节点不再画残留表面。PID1983 的 crash buffer 为空，菜单点击截图 `page-menu-280.png` 确认打开原生抽屉，抽屉继续覆盖底栏。Debug/Release 编译、Release 构建、签名、作用域、导入哈希及10类/39方法契约检查通过。APK SHA-256：`ee7507f20558f9e175a38a6f2af3e4a194b31bfe597aa75c0f7c47b6eec309c9`。仅当前蓝紫皮肤/设备实测。

## 2.1.81 我的页两排分类玻璃

用户圈定“音乐/播客/笔记”和“近期/创建/收藏/专辑”两排。新增 NeteaseMineTabGlass，按已知原生标签组合定位共同的全宽 RN 行容器，尺寸限定30–65dp，避免把整页或正文条目匹配成顶部行。通过已验证的 RN updateBackgroundDrawable 接口替换行背景，并清理同一行内大面积子背景，保留原生文字、指示线、计数和点击控件。材质复用 NativeViewportGlass，圆角22dp、横向12dp留白、纵向1dp内缩；停用/销毁恢复背景。

采样选取不包含任一行的可见内容兄弟分支，禁止读取分类行的祖先，从而避免将新玻璃录回自身。切换分类后重新查找可见采样分支，缓存行不反复拆装。`C:/tmp/liquidtab-netease/mine-tabs-281debug.png` 已确认调试包显示两条玻璃胶囊；加载中的原生占位保留，没有替换列表数据或播放控制。

2.1.81 Release 安装后 `mine-tabs-281-release.png` 确认两条整排表面和原生音乐选中线。第二排取到局部容器的浅色底，2.1.82 改为优先读取 rn_root_view 的应用主题底色；该调试包安装后的启动发生 start timeout，不能计为实机颜色验收。

用户随后要求第二行独立胶囊。2.1.83 仅将第二行背景改为多个 NativeViewportGlass，按各标签的原生单元格分别定位40dp高胶囊，计数与锁图标包含在对应单元格内；右侧功能图标使用32dp高独立表面，避免相邻按钮玻璃重叠。第一行仍保留整条底座，所有控件位置、选中线与点击区域不变。每次绘制跟随真实窗口坐标，适配横向滚动；没有新建替代 Tab 控件。

## 2.1.84 更新后自动检测

用户提供新版9.6.15 APK（9006015），要求后续更新自动适配，并明确本轮离线修复。原始文件保留，分析副本为 `C:/tmp/liquidtab-netease/netease-updated.apk`，SHA-256：`b8da1bc4dab7bd0979bc301fa880ac351d7d71f3dc058a380b4b18880d464d7e`。对9.6.13及9.6.15的离线DEX检查均确认原有10类/39方法及7个关键UI资源仍存在；此次直接失效路径为 NeteaseAdapter 的 versionCode != 9006013 提前返回，而非新版改掉了所有接口。

删除精确版本门槛，新增 NeteaseNavigationBridge：在实际导航View的live ClassLoader中检查 getTabCount/getSelectedTabPosition，再解析原生tab模型的View getter、tabCode getter及参数枚举含TAB_CLICK的原生动作。优先使用已知且签名正确的入口，改名时仅接受唯一结构匹配；不猜测歧义getter或动作，不通过执行任意方法试探点击。启用前验证2–6个模型、非空且唯一身份码。成功计划及失败仅按当前进程的实际Class缓存，应用更新/新进程重新检测，不持久化混淆方法到下一版。Drawer容器改为识别DrawerLayout继承链，保留抽屉覆盖层级。

宿主读取和切页均通过解析计划，不再在逐帧回调写死k/h/j/l或NavigationTabLayout$d名称。播放器类与静态接口能力单独检测，缺失则不轮询、不隐藏原生播放条，保留底栏能力。顶部组件继续按资源和布局结构检测，不新增版本白名单；界面/关键资源、语义枚举或接口发生重大变化时仍可能需要更新模块，不能保证任何未来版本都兼容。

新增5项 NavigationBridge 测试：旧版双View getter正确选择、方法改名后解析和原生TAB_CLICK派发、歧义accessor拒绝、无TAB_CLICK动作拒绝、歧义身份getter拒绝；5项均通过。APK校验工具移除自身9.6.13版本断言，保留包名、接口、搜索Activity及7个关键资源校验，两个APK均通过。Debug/Release编译、Release构建、作用域和导入哈希检查通过。本轮按用户要求未连接ADB、未安装，9.6.15运行时效果仍由用户验证。

最终2.1.84 APK签名和版本检查通过：versionCode302，SHA-256=`b2aef879de745dd9d61d6313e587323ef9a0929f8f9867001a1706b2d2e2c7ce`。产物为 `dist/LiquidTab-2.1.84-MeloX.apk`，离线交付，没有宣称已在9.6.15实机安装或完整回归。

## 2.1.85 关闭我的页适配

按用户要求，移除我的页顶部识别分支和分类栏玻璃接入，删除专用 NeteaseMineTabGlass。我的页不再修改顶部背景、渐进模糊、滚动留白或两排分类栏表面，恢复原生页面。全局底栏、播放条及首页、关注页适配继续保留。继续离线交付，未连接设备或安装。

Debug Kotlin 编译、Release 构建、APK 签名/版本、导入哈希与作用域检查通过。versionCode=303，APK SHA-256=`9b93cc0befc117f9ce9eecd48ed726ca06821a1494ec8e7f4b7f5b851b83a802`。恢复原生页面的实际显示仍待用户安装并重启网易云后确认。

## 2.1.86 首页分类白名单

用户确认仅隐藏新增分类，菜单和搜索保留。NeteaseTopControls 每次刷新按原生 TabView 的文字识别五项“心动、推荐、音乐、播客、听书”，其他命名分类设为 GONE，并从文字边界适配中排除。保留原生 TabView、模型及 Pager 索引，避免重新编号破坏原生切换；不删除页面数据。关闭适配时恢复原显隐。我的页适配继续关闭，离线交付，设备效果待用户验证。

Debug Kotlin 编译、Release 构建、签名/版本、导入哈希与作用域检查通过。versionCode=304，APK SHA-256=`bc547891772b5a0bfae25240c173f42f7d7567d1affc01262b8f213752fa2e9c`。未安装到设备。

## 2.1.87 补上无文字活动槽位

用户截图显示音乐与播客之间仍存在活动分类。2.1.86 的过滤对非具体 TabView 类或没有非空 TextView 的槽位直接 continue，存在漏过活动图片和容器包装的路径。本版按分类条的直接槽位统一过滤，识别到允许分类后，非白名单和空文字槽位全部 GONE。原生标签未初始化时暂缓，后续刷新继续执行；保留原生索引、菜单、搜索和我的页关闭状态。新增三项回归覆盖无文字活动、分类重排与初始化等待。未读取设备实时层级，实际活动入口隐藏效果仍待用户验证。

Debug Kotlin 编译、三项分类过滤单元测试、Release 构建、签名/版本、导入哈希和作用域检查通过。versionCode=305，APK SHA-256=`a7a53fee0295de313fab91e33f2139cfab309b4cfadbe1386998cf9726a0f8c9`。离线交付 `dist/LiquidTab-2.1.87-MeloX.apk`，未安装。

## 2.1.88 关注页快速滚动的模糊定位

用户反馈关注页快速上滑时顶部模糊向下移。原代码在宿主 pre-draw 读取 scrollY 并重排 feed.overlay 内的模糊 View；惯性滚动在实际绘制期间继续推进存在补偿滞后路径。本版用不可交互的 FrameLayout overlay 承载原模糊 View，在 dispatchDraw 中读取最新 scrollY 和 feed 窗口坐标，更新子 View 的 translationY，连同原生背景模糊 RenderNode 一起固定到窗口顶部。容器仅随视口尺寸变化重排，每帧显式失效以更新定位；释放时移除整层。不改原生列表滚动、触摸或顶部按钮，首页和我的页关闭状态保留。当前为离线修复，快速 fling、回弹及渐进模糊视觉需实机验收。

2.1.88 Debug Kotlin 编译、Release 构建、签名/版本、导入哈希和作用域检查通过。versionCode=306，APK SHA-256=`a8c839bbdbd466fc9c3516ffb7e21101dbec43b7425e71ed2ff60c774843ca22`。产物 `dist/LiquidTab-2.1.88-MeloX.apk`，未安装到设备。

## 2.1.89 补正外层容器滚出首屏

用户反馈滚出初始可见范围后模糊消失。2.1.88 只平移模糊子 View，外层容器仍处于内容原点，滚动超过一屏后存在外层 RenderNode 被裁剪的路径。本版将外层 translationX/Y 同步至 feed.scrollX/Y，内层只抵消 feed 的窗口 Y。定位同时在 pre-draw、overlay 绘制及当前列表 onScrollChanged 后更新；沿实际类继承链查找标准四 int 参数滚动回调，仅对当前实例执行观察，释放时 unhook，不替换滚动结果或触摸。保持容器尺寸等于视口，不扩大到整段内容。尚未实机确认连续多屏滚动、快速 fling 和回弹效果。

Debug Kotlin 编译、Release 构建、签名/版本、导入哈希与作用域检查通过。versionCode=307，APK SHA-256=`9f012c152a26f6868962693a7715cd2e39b2d76bc29bd9ef803fa44c5899f2c4`。离线产物 `dist/LiquidTab-2.1.89-MeloX.apk`，未安装。

## 2.1.90 去掉关注文字玻璃

从关注页 ActionGlass 目标中移除 socialTabLayoutHead 的文字 View，仅保留菜单、搜索与发布按钮的玻璃；原生关注文字与点击不变，渐进模糊和滚动定位保留。离线交付，未安装到设备。

Debug Kotlin 编译、Release 构建、签名/版本、导入哈希与作用域检查通过。versionCode=308，APK SHA-256=`3b281017d1e3a9b65c4b4f2062a833d50ffa3b7ed57a5c1fb1960c3b8f7c5655`。实际视觉待用户验证。
