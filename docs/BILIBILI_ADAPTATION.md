# 哔哩哔哩首页顶栏适配

## 目标与来源

- 基于 big-dictator/LiquidTab 上游，应用 ID 为 `io.github.liquidtab.bilibili`；源码 namespace 与 Xposed 入口类保留 `io.github.offlineglass`。
- 本地版本：2.1.78-bilibili / 296。
- 唯一作用域：国内哔哩哔哩 `tv.danmaku.bili`；国际版及其他应用的适配目录和注册项移除。
- 分析样本：9.16.1 / 9161100。
- APK SHA-256：`68a2b56f72501ddd70034aadc5deb080f0d1a8c5784795aa2cc12828c938fa40`。
- 使用本机已有 JADX 1.5.6 和 Android Build Tools 37 的 aapt2 只读分析；REA Android 工具因缺少 headless JADX JAR 不可用。
- 反编译源码和 APK 留在项目外，不作为本仓库源码分发。

## 静态追踪结果

### 2.1.78 回复返回后的材质恢复

- 不再依据重组瞬间的 nativeOnly 状态跳过输入绘制 modifier；始终挂载，由 draw 阶段判定是否适配。
- Column 代理仅允许接近宿主整页大小的实际测量更新页面模式，隐藏零子项及卡片局部重组不会关闭页面适配；小尺寸 Box 不覆盖列表 RenderNode。
- 输入关联使用 getCurrentCompositeKeyHashCode 的原生 Long 组合键，主评论/回复状态仍按 PageStore 隔离。
- 原生 CommentPage 正文通过 key=1523574891 的 rememberComposableLambda 保存；独立重组不经过 CommentPageKt.a。包装其原始 block，保证每次重启正文均建立 PageScope；header 标志使用当前作用域，避免返回时 Column 被原生策略替换。活动输入页切换后强制原生节点重测以刷新缓存。
- Debug/Release、R8、签名和 16 KiB 对齐通过；目标 APK 56 类契约通过，模块 2.1.78 / 296 已安装。真机通过关闭回复按钮返回主评论，再滚动核对：评论图片可延伸到输入框后方并被实时模糊，未重现适配丢失。证据 C:/tmp/liquidtab-bili-20261024/return78c-after.png、return78c-scroll.png 与 return78c-final.log。系统返回键会退出整个视频页，此路径不作为回复关闭验收。

### 2.1.77 横版视频回复输入条

- BilibiliReplyLayout 明确使用目标 MeasureScope 接口的方法对象，预检默认 layout 调用后才测量子项，保留标题与输入原生事件。默认接口查找失败时不触碰子项，回退原生布局。
- 标题回调内排除采样 Box；PageStore 独立录制回复列表，输入框和表情按钮从同一回复列表采样。
- BilibiliComposeInsets 对回复列表保留原生顶部 padding，避免主评论避让在已有标题的回复页重复占位；按真实 lazy policy 记录，滚动直接重测仍正确。
- 真机首轮已记录 reply interface placed header=144 list=1799 input=156，成功进入回复并绘出玻璃，未重现旧 layout NoSuchMethodError。padding 修正后验收继续进行。

### 2.1.73 回复页退出：稳定性回退

- 用户反馈点入回复退出主页。撤回 2.1.56 新增的 measureReply 手动测量/放置及 header Function2 代理；不在已测量失败后重测原生子项。
- 带原生 header 的页面不进入 Compose 改写作用域；实际测量子项不为两项时关闭该页面的录制与背景覆盖。输入条、表情及分隔线保留原生，主评论两项布局仍委托原生 Box 策略。
- 设备恢复连接后取得 10-26 12:09:50 的 Bilibili 崩溃：NoSuchMethodError androidx.compose.ui.node.c#layout(Integer,Integer,b40,Proxy59)，堆栈直接经过 BilibiliCommentCompose.measureReply。该方法及反射调用已删除；原始日志保存在 C:/tmp/liquidtab-bili-20261024/reply-crash-20261026.txt。
- 当前恢复回复可用性优先；带标题回复页玻璃暂时回退原生。Debug/Release、R8、签名及 16 KiB 对齐通过，测试包 dist/LiquidTab-2.1.73-bilibili-test.apk（291）。安装时 ADB 报 closed/device offline，随后重连失败；未安装新包，未完成真机点击验收。设备先前读取的模块版本为 2.1.71 / 289。

### 2.1.56 Compose 回复纯色背景

- 目标 CommentPageKt 的 Column 在回复页包含标题、列表和输入栏三项。上一版只覆盖两项布局，回复页仍保留截断列表；现在单独测量标题，其余区域由列表铺满、输入栏贴底，保留原生子项及事件。
- 包装原生 header 回调，仅在其执行期间跳过背景 Box 识别，避免标题内的 Box 抢占唯一列表录制 modifier。
- 录制尚未就绪时不抹除输入原生背景。ADB 当前 offline，真机玻璃与点击效果未验收。
- Debug/Release、R8、签名与 16 KiB 对齐通过；目标 APK 54 类契约通过，包括测量、约束创建及原生相对放置签名。测试包 dist/LiquidTab-2.1.56-bilibili-test.apk（274），未安装。

### 2.1.55 评论回复输入条

- Compose 主评论与回复详情按原生 PageStore 分开 RenderNode 和两块玻璃；通过 R0 输入宿主关联独立重组，避免同一 ComposeView 下的回复采到主评论缓存。
- 原生 comment3 回复布局经目标 APK 验证为 TintRelativeLayout：列表 SwipeRefreshLayout 位于标题下方、输入容器上方。仅移除列表 ABOVE 输入容器的规则，恢复时还原；保留标题、输入原位和事件，列表补底部 padding。Story 原约束布局路径保留。
- 输入与表情按钮同时适配，采样仅查找最近评论层内的列表，不再跨窗口取 Activity 或整窗最大列表。
- 设备端点 127.0.0.1:15555 为 offline；视觉、点击和返回流程仍待真机验收。
- 本地 Debug/Release 构建、R8、签名及 16 KiB 对齐通过；目标 APK 50 个原始 DEX 类与回复层 RelativeLayout、PageStore 字段及输入宿主签名契约通过。测试包：dist/LiquidTab-2.1.55-bilibili-test.apk（273）。尚未安装到设备。

### 2.1.41 关注标题、分段高度与发布按钮

按用户截图反馈，DynamicTopChrome 删除标题 setTextColor 及颜色快照逻辑，标题交回原生主题/皮肤；分段底座和内部 MediatorTabLayout 显式 36dp 高，清理最小高度并设上下 3dp 留白，退出时恢复全部原尺寸与 padding。右侧原生 PublishMenuItemView 同步为 36dp，设置独立 8dp elevation、圆形不透明 Outline 和阴影颜色，承载容器允许绘制越界阴影。该按钮原生子 ImageView 包括 Fresco 图像，故同时使用 ImageTintList 与 SRC_IN ColorFilter 保证单色图标对比度；保存并在退出时恢复原 tint/filter，文字型图标同样保存并恢复 ColorStateList。浅色图标为 45/46/50 深灰，深色为白色；标题不参与这一处理。最终包已签名安装，v41-ui.txt 确认底座和按钮均为 126px（560dpi 下 36dp），v41-screen.png 确认原生白色关注标题、较矮底座及浅色页面上的深灰发布图标；深色切换尚未单独验收。

### 2.1.40 仅关注页皮肤迁移

用户进一步明确关注页皮肤放到渐进模糊上、玻璃上的删掉。DynamicTopChrome 将皮肤传给已有 BilibiliProgressiveBlur，MediatorChrome 共用底座和发布按钮撤掉皮肤引用；shared-main-frame 关注入口也使用独立渐进模糊皮肤层。皮肤以原生窗口位置绘制，末端 24dp 渐隐，透明度继续按滚动位置以 220ms 过渡。首页 TopBarSession 的 skin / skinAlpha 赋值保持原样，未迁移首页。紧凑标签宽度和原生滑动胶囊保持 2.1.39 实现。

### 2.1.38–2.1.39 关注页分段底座与皮肤回退

2.1.38 曾将首页与关注页顶栏皮肤迁至 BilibiliProgressiveBlur。用户随后要求“除了关注页的胶囊其他换回去”，2.1.39 已完整撤回该皮肤迁移及 shared-main-frame 新增模糊层，恢复 BilibiliTopBarGlass 原有皮肤绘制和 220ms 动画，BilibiliProgressiveBlur 恢复原实现。仅保留下述关注页分段胶囊。

关注页实际标签为 MediatorTabLayout（dy_tab_layout）内两个原生 TabView，文字 ID dy_tv_title、排序图标 dy_iv_sort。新增 BilibiliFollowingTabs，收紧 dy_app_bar 宽度到两段文字与图标所需空间；不替换 TabView、点击监听、排序入口或 ViewPager。原生 selectedTabIndicator 换为 BilibiliTopBarGlass，使用 STRETCH 和 fullWidth，点击和拖页仍由原生 SlidingTabIndicator 插值。退出时恢复原宽度、模式、重力和指示器。

真机 2.1.38 截图已确认共用紧凑底座和选中胶囊，原生排序入口仍在；2.1.39 皮肤回退后的最终包继续检查。

### 2.1.35 原生评论列表透明采样

用户指出竖屏 Story 输入框在用户名、回复和正文上看似不生效。现场 story-glass-text.png 显示裸露文字仍清晰透出，而卡片与图片有模糊。采样源 CmtRecycleView 自身不包含评论页根底色，其透明显示列表经模糊后仍透明，与屏幕下方原始清晰字发生二次叠加。现在仅为原生评论输入材质设置 backdropBaseColor：沿采样列表宿主查找不透明 ColorDrawable，找不到时解析原生 Bg1，最后按当前深浅主题回退。在离屏 RenderNode 中先绘制该底色，再绘制列表，随后统一模糊折射。页面、输入条自身不增加实色背景，文字内容、点击与列表排布不变。最终真机文字效果待核对。

### 2.1.34 深色底栏标签对比度

用户指出主题判断修正后皮肤文字仍为黑色，现场层级确认底栏标签为 AppCompatTextView / tab_text（0x7f09454c）。BilibiliAdapter.captureNavigation 对深色投影中的这些标签临时提亮：亮度低于 210/255 时与白色混合到目标亮度，保留 Alpha 和原色相；finally 恢复原生 ColorStateList。皮肤图片、红点数字和其他 TextView 均不处理。深浅判断优先使用宿主 AdapterNavigationFrame.darkGlass，与实际玻璃同步，首次采样前回退到应用 Configuration。构建、签名及对齐检查通过。最终签名包已安装，真机日志确认 source=app-configuration dark=true、native night labels lifted=5；theme34-current.png 截图确认深色首页底栏标签已显示为浅色。浅色切换仍待单独交互验收。

### 2.1.33 底栏主题来源

现场页面 Configuration 为 night，首页也使用深色，但导航皮肤仍有偏暗的彩色标签。GlassHostLayout 原有通用检测以导航 TextView 文字中位亮度判断主题，因此可把这类皮肤误判为浅色。BilibiliAdapter 的 AppNavigationState 增加 resolveAutoDarkMode，按当前 host.resources.configuration.uiMode 判断，与 Bilibili 顶部材质统一；手动 THEME_LIGHT/THEME_DARK 仍由 GlassHostLayout 在自动判断之前处理。已有 onConfigurationChanged 会刷新材质和导航快照，不需要重建交互层。日志以 NavigationTheme source=app-configuration 记录实际判断变化。

### 2.1.32 Story 原生评论输入条

现场竖屏视频评论区为 StoryVideoActivity → StoryTabDialogFragment → CommentV3MainFragment，实际使用 dl.c、fake_input_layout、LightPublishEdit 和原生 ImageView 表情按钮。此前页面白名单排除了 Story。已在竖屏条件下纳入，并仅对确认结构的原生 comment3 主列表修改 bottomToTop/bottomToBottom/topToBottom 约束，使列表延伸至输入条下方；保留原 LayoutParams 对象、根底色和控件回调，解绑或关闭时恢复原约束及背景。列表增加输入条高度对应的底部 padding，并关闭 clipToPadding，末项仍可滚到输入条上方。表情背景使用同一玻璃，几何以对称边距补偿保持原图标中心。

真机 LSPosed 日志在 23:14:11 记录 Story native list/input overlay attached、fields=2 backdrop=true enabled=true。44 项目标 APK 类与约束字段契约验证通过。展开编辑器未适配。

### 2.1.30–2.1.31 评论内容透射和右侧按钮

按用户进一步明确的“输入框能透过下方的评论”，对 CommentPageKt.a 组合期间的首个原生 Column 测量策略加代理：仅启用竖屏播放页且 measurables 数量为 2 时使用原生 BottomStart Box 策略。原列表铺满剩余可用区域、输入条固定底部；有额外标题子项时保留原策略。原生列表已有输入条高度相关底部 padding，不额外修改触摸或列表状态。

采样限定为此 Column 后第一个列表 Box 的原生 drawWithContent：将原生 Canvas 临时切到独立 RenderNode，原样绘制评论内容，恢复后把同一记录绘制到屏幕；输入框不包含在列表记录内。胶囊通过两个绘制位置的矩阵平移差确定采样偏移。第一次全页预绘制采样曾污染 Compose 输入框缓存导致消失，已彻底移除此预绘制重录机制。后续截图 v30b-result.png 确认输入框恢复、评论延伸和透射。

2.1.31 对 CommentInputBar 唯一原生 Icon 增加 34dp 圆形玻璃，保留原 44dp 点击区域和回调；Divider 修饰器需清除默认 modifier 位，否则原生函数会覆盖新修饰器，残留分隔线。关闭适配时恢复原生测量策略与绘制，展开编辑器没有挂钩。最终签名包和真机验收状态见后续现场记录。

### 2.1.28 真机 Compose 评论输入条

后续 2.1.29：用户现场确认仍有底下实色层，改为同时装饰 CommentInputBar 自身的矩形 SECTION_BACKGROUND；启用时只省略这条背景，评论页根底色不动。现场日志确认 capsule=false/true 均挂载、1076x120 胶囊实际绘制、outer-background=removed。列表仍按原生位置结束于输入条上方，未作浮动重排；最终视觉待确认。

ADB 现场确认 2.1.27 已由 LSPosed 加载，且历史 XML 输入条有注册记录，但用户当前目标页实际是 TheseusCommentFragment 下的 kntr.common.comment.entry.CommentSectionComposeFragment。底部输入胶囊只有 Compose 语义节点，没有 fake_input_layout / LightPublishEdit。因此此前仅验证 XML 路径的 14 项检查不能证明目标页会生效。

沿目标 APK classes22.dex 追踪到 kntr.common.comment.page.ui.b0.a（CommentInputBar.kt:46）：外层 SECTION_BACKGROUND 为矩形；原生胶囊使用 INPUT_BAR_BACKGROUND、16dp 圆角和 30dp 最小高度。新 BilibiliCommentCompose 只在已注册评论 Fragment、竖屏播放 Activity、此函数组合期间，为首个 RoundedCornerShape 背景加绘制修饰；绘制期间抑制其原生背景，原生文字、点击和布局继续执行。关闭适配时直接绘制保留的原生背景；外层底色、列表边界、表情按钮和展开编辑器均保持原样。

外层底栏是不透明原生底色，列表没有延伸到胶囊背后，因此此处采用玻璃底色和边缘高光，不声称能透视底栏。38 项静态契约检查、debug/release 构建通过；现场最终绘制和交互待验收。抓取证据位于项目外 C:/tmp/liquidtab-bili-20261024/runtime-target.txt、target-ui.xml。

### 2.1.27 范围澄清与白底回退

用户否定 2.1.26 的白底移除，随后明确目标是“横屏播放页竖屏的时候，下面是评论区最下面是输入框”：即普通视频播放详情页处于竖屏时的底部输入框，不是横屏全屏右侧面板，也不是其他页面评论框。此前对白底应清除、列表应延伸的判断属于错误需求解释。

已删除 BilibiliCommentFloatingChrome 及全部调用，撤销页底裁切、短宿主链背景清理、ConstraintLayout/RelativeLayout 边界修改和额外列表底部 padding。新的代码不修改评论区根容器和白底；重新加载模块后使用 APK 原生布局。

Session 只在 ORIENTATION_PORTRAIT 且所属 Activity 类型链为 APK 中的 UnitedBizDetailsActivity 或 UnitedPlaylistActivity 时应用；离开条件即恢复。装饰目标由 fake_input_layout 整条容器改为其 input（0x7f091d1f）文本胶囊，仅替换该控件背景，保留原内边距、文字、点击回调、表情按钮及整个白底。BilibiliTopBarGlass 增加默认关闭的 inputSurface 标记，只为此胶囊提供轻灰玻璃底色和可见边缘高光，既有顶栏材质不受该标记影响。

静态契约补充两种实际播放 Activity 类。离线 JVM 范围检查共 14 项通过，含竖屏播放页允许、横屏排除、横竖屏切换、播放子类、ContextWrapper、普通 Activity 排除，以及原有观察器重连和展开编辑器排除。仍无本版真机视觉和发送交互验收；表面有白底时透射对比受原生背景限制，不能宣称能透视整块白底。

### 2.1.26 收起评论栏外层白底与视口

用户指出前版可能没有移除底下的白底。核对 APK 的 cmt3_main_list_layer / res/Wcy.xml：整页根 TintConstraintLayout 背景是 Bg1（0x7f060029），comment_main（0x7f090c42）的 bottomToTop 指向 cmt3_fake_input_bar_container（0x7f090b72），输入容器 topToBottom 又指向 comment_main。楼中楼 cmt3_comment_container_with_title / res/AmN.xml 也有 Bg1 整页背景，SwipeRefreshLayout（0x7f090b77）以 layout_above 排在输入容器上方。此前只改输入条背景，未处理整页底色及列表终止于输入框上方的问题；不能把前几版的无效果全部归因于 Hook 未命中。

新增 BilibiliCommentFloatingChrome，限定上述收起输入容器与直接同级内容容器：主列表移除 bottomToTop，改为 bottomToBottom=parent，并移除输入容器 topToBottom 的反向依赖；楼中楼移除 ABOVE 并保持 BELOW 标题，补充 ALIGN_PARENT_BOTTOM。保持原父节点和 LayoutParams 类型/对象，不重挂载。对实际大尺寸原生 RecyclerView 增加与输入覆盖区等高的底部 padding，clipToPadding=false，使末项可滚至可见位置，滚动中的评论可经过玻璃后方。

整页背景使用可恢复 Drawable 包装，仅绘制到收起栏上沿，保留上方原生背景；仅清除输入条到 cmt3_fake_input_bar_container 之间短宿主链的背景，不清空整页或任意祖先。开关关闭/视图脱离时恢复背景、约束和列表底部 padding。若原生重新设置页底，记录并包装新底色，退出时恢复最新背景。展开编辑器、IME 和表情面板仍不登记。

当前工作区已有 2.1.24/2.1.25 顶部皮肤滚动透明度及 220ms 过渡改动，本次保留这些变更，在其基础上生成 2.1.26。

离线脚本 C:/tmp/liquidtab-bili-20261024/check_comment_floating.py 加载实际编译类，以模拟 Canvas 验证仅输入区下方透明、上方页底保留、原生页底替换后正确恢复；并验证约束恢复、LayoutParams 身份不变、底部 padding 不累加、宿主背景恢复、楼中楼标题约束保留和未知布局拒绝，共 16 项通过。APK 契约补充两种宿主 XML 的 Bg1/输入容器/列表边界及 ConstraintLayout 原始字段。此验证不替代真实 ConstraintLayout 求解、滚动和 ColorOS 渲染验收。

### 2.1.23 实际评论宿主接入与阶段诊断

用户确认 2.1.22 已强行停止并重开 B 站，仍无效果，不能继续归因于未重启。离线进一步导出 classes5.dex（部分无关方法有 JADX 错误，涉及此处的构造器和挂载代码可读），确认原始类 dl.c（JADX 文件路径 p021dl/c.java）是 comment3 收起栏的实际宿主。其 c(ViewGroup) 方法移除旧父节点、设置 FrameLayout.LayoutParams 并加入目标容器；CommentMainLayer.q() 和 CommentDetailLayer.p() 返回该宿主，主层构造器显式调用 q().c(frameLayout)。这些是 APK 静态调用链证据，尚未证明手机当前执行了对应 Hook。

在保留精确 inflate/attach 入口基础上，增加上述宿主挂载及获取入口，反复获取控件时检查预绘制观察器是否仍有效。登记条件由 LightPublishEdit 精确类名改为已知 fake_input_layout + input TextView + emoji ImageView 的结构组合；只影响收起栏，仍不登记展开编辑器。会话保存真正订阅的 ViewTreeObserver，在重连和脱离时操作该观察器，避免用当前 View 的另一个观察器解绑。

诊断同时写入 LSPosed 日志和 logcat 标签 LiquidTabComment：hooks-ready（带模块版本及宿主类存在状态）、candidate（目标版本门槛）、registered（实际根节点及输入控件类）、mode=collapsed-bar（进入应用阶段、底图是否找到、开关和尺寸）。本版不是已确认解决的视觉修复；需要这些运行时阶段日志来判断是安装、发现、观察器、开关还是绘制路径不生效。静态契约新增 dl.c.c(ViewGroup)、CommentMainLayer.q() 和 CommentDetailLayer.p() 的真实 DEX 签名校验。

离线 JVM 脚本 `C:/tmp/liquidtab-bili-20261024/check_comment_registration.py` 加载实际编译的登记类，使用模拟 Android 控件测试替代输入控件类型、观察器初次登记/替换、展开编辑器排除、缺少表情按钮的结构排除、脱离和重挂载，共 7 项通过。该检查不包含真实 Canvas 绘制、键盘交互或 LSPosed 在设备上的 Hook 执行。

### 2.1.22 仅适配底部收起评论栏

用户截图显示视频详情评论页底部仍是灰色输入框。APK 新版 `cmt3_input_fake_bar` / `0x7f0c10c9`（res/jiG.xml）与旧版共享 fake_input_layout / `0x7f0915dd` 和 LightPublishEdit input / `0x7f091d1f`；布局最小高度 44dp，输入框独立灰底、表情按钮位于右侧，符合截图结构。2.1.21 只监听旧版 `0x7f0c05f9`，没有覆盖该布局，不能将此前静态契约通过当作截图场景已覆盖。

现在明确监听两种收起布局，并在 View.dispatchAttachedToWindow 后仅对 fake_input_layout + 实际 LightPublishEdit 子节点组合进行补充登记，覆盖预加载或不同 inflate 调用路径。契约脚本同时检查两个 XML 的实际控件和资源编号。

用户明确要求“里面不要适配”：已移除传统 input_bar_v5 / input_container 的登记及新版 CommentLightPublishDialogFragment.onViewCreated Hook。只给收起输入条应用背景玻璃，并清除其非焦点输入提示控件原来的灰底；点开后的真实编辑器、发送按钮、表情面板与 IME 工具栏均保持原生。日志 mode 改为 collapsed-bar。仍无本轮真机图层或日志证据，待安装后验证命中及视觉效果。

### 2.1.21 评论输入框

9.16.1 的 `bili_app_layout_comment2_fake_input_bar` / `0x7f0c05f9` 根节点为 fake_input_layout，包含 LightPublishEdit 输入提示及原生表情按钮；传统 CommentInputBar 构造时 inflate `bili_app_layout_comment2_input_bar_v5` / `0x7f0c05fc`，实际输入行 input_container 为 `0x7f091fd5`，包含 edit_container / `0x7f0913f3`、BiliEditText、发布按钮及其他原生控件。新版 CommentLightPublishDialogFragment.onCreateView 返回 ComposeView，onViewCreated(View, Bundle) 为登记点；只适配它子树中的原生 LightPublishEdit/BiliEditText，不重写其 Compose 面板。

新增 BilibiliCommentInputHooks：精确过滤以上两个 layout inflate 结果，另 Hook 新版评论 Fragment 的 onViewCreated；仅对 9161100 版本登记。传统收起栏及输入行使用水平 8dp、竖向 4dp 内缩的背景玻璃和 20dp 圆角，输入子项及 edit_container 的旧填充可恢复清除。新版只装饰原生编辑控件背景。复用 BilibiliTopBarGlass 的背景采样、折射、深浅材质与轮廓；新增加的内缩与圆角参数默认保持原顶栏绘制方式。

输入控件不重挂载，不修改布局参数、输入类型、光标、selection、文本、spans、监听器、IME 配置或窗口避让。更换背景前后保持当前四向 padding，避免 Drawable 内边距改变文本测量。保留原生文字、提示颜色和发送按钮状态。应用后若原生重新设置背景，会记录最新原生请求再覆盖；退出只恢复仍由模块持有的背景，避免覆盖后来的原生变化。视图脱离时释放材质并恢复，原 View 重挂载时可再次适配，弱引用登记不保留废弃窗口。

采样不读取包含输入框自身的祖先：独立原生 Dialog 优先取其下方 Activity 的 decor；同窗口则查找输入框之外的独立竖向 RecyclerView，找不到时仅保留材质底色。没有复制文本/发送控件，未把纯色降级声明为真实背景模糊。日志为 `[LiquidTab][CommentInput] mode=native-bar|compose-native-edit fields=... backdrop=...`。

静态契约脚本补充三个实际 DEX 类、onViewCreated 签名及五个固定资源编号检查。当前无设备，待验收收起栏点击、表情/键盘切换、回复对象、多行输入、草稿恢复、发送按钮状态、深浅色、开关恢复和退出页面；没有实际发送评论。

### 2.1.20 ColorOS ViewSeamless 与材质重绘坐标

用户确认 2.1.19 返回仍错位。继续离线检查现有 ColorOS 框架包 `C:/IDE/Android/actionbottom/evidence/oplus-framework.jar`（SHA-256 `089f58f66f1073ae5c4acfe6be5c65bcfbdfb043cd4ba29b9fdf6dba7f7a2411`），本机 JADX 导出保存在 `C:/tmp/liquidtab-bili-20261024/`，未修改框架包或手机。该包不是当前设备在线重新拉取的证据。

`ViewSeamlessThirdParty.hookPerformClick` 明确包含 B 站卡片类型匹配；`OplusViewSeamlessRemoteManager.setSeamlessView` 使用 View.getBoundsOnScreen 获取卡片边界；`ViewSeamlessRemoteTransition.registerPositionUpdateListener` 把位置监听器装在卡片的原 RenderNode 上。监听器 `positionChanged` 以绘制位置与 mOriginRect 的差值更新动画偏移。顶栏材质的 RenderNode.drawRenderNode 会在采样坐标中重绘同一列表子树，这条路径有把材质副本位置传入系统监听器的风险。它独立于标准 Activity 过渡状态，因此 2.1.19 的生命周期保护不足以排除这条路径；仍缺当前设备日志来证明该冲突实际触发。

新增 BilibiliSeamlessCoordinates：仅登记由 FeedPadding 管理的列表；ColorOS 注册对应卡片的位置监听器时建立弱引用记录。主线程每次预绘制采集真实屏幕边界和窗口边界，RenderThread 的 positionChanged 仅消费不可变快照，以真实边界替换有差异的位置参数，不访问视图树。遵循 initPositionListenerOrigin 的屏幕/窗口坐标选择；取消适配和监听器 deactivate 时清理。未知系统类或方法契约不匹配则保留原路径，不全局 Hook View 坐标 API，不关闭动画或模糊。

诊断日志：`[LiquidTab][Seamless] real-card coordinate bridge installed`；每个受控监听器首次遇到不一致坐标时输出 `sampled position=... real=...`。只有实机出现这两类日志并结合返回录像，才能确认桥接命中及最终视觉效果。

离线 JVM 验证脚本 `C:/tmp/liquidtab-bili-20261024/check_seamless_bridge.py` 加载实际编译的桥接类，使用模拟 Android/Xposed 回调环境，检查采样错位校正、真实卡片移动、屏幕/窗口切换、未受控视图不修改、脱离/重新挂载、关闭适配、监听器撤销共 9 项，并断言 RenderThread 无视图读取。此验证不能替代 ColorOS 的真实渲染和 LSPosed 安装验收。

### 2.1.19 视频详情返回首页的共享元素布局保护

用户截图显示返回首页期间，封面过渡画面与列表卡片未对齐，用户确认触发点为视频详情返回首页，并要求离线修复。尚无该场景的运行时动画轨迹，以下是代码中已确认风险路径的修复，不代表 ColorOS 17 实机验收。

此前 TopBarSession 只处理 onPostResume/onDestroy，后台期间仍可执行 onPreDraw 的布局更新；按 getGlobalVisibleRect/isShown 扫描不到列表便 restore 原 padding，返回后再次添加留白，可能改变共享元素目标坐标。首页另有每帧 source.offsetTopAndBottom(-source.top) 操作。

现在 onPause 只暂停预绘制适配，保留现有材质、留白和刷新图标偏移；onPostResume 恢复会话并使扫描失效。Activity.isActivityTransitionRunning 为真时不执行预绘制布局更新，onEnterAnimationComplete 请求一次更新，不引入定时冻结或循环帧。暂时未被可见性扫描选中的列表继续保留 FeedPadding，仅在脱离视图树时清理；关闭适配和销毁时仍完整恢复。首页容器的初始归零移入首次激活块，后续正常坐标仍由原有 CoordinatorLayout behavior Hook 维护，取消预绘制每帧强制移动。

本版保留共享元素动画，不改造封面、系统全局坐标 API 或视频详情页。ColorOS 厂商过渡是否完全通过标准 Activity 状态暴露，未获运行时确认；需要用户验证返回时封面位置、列表滚动锚点、首页/关注切换及刷新图标位置。

### 2.1.18 下拉刷新指示器遮挡

列表的可滚动 padding 已为顶栏预留空间，但 SwipeRefreshLayout 的独立刷新图标仍从容器顶部绘制。9.16.1 的自定义 SwipeRefreshLayout.onLayout 按 n 布局 mCircleView，不参考列表 padding；setProgressViewOffset 会调用 e() 并清除 d 刷新状态，不能在预绘制中反复设置。

FeedPadding 现在在稳定视口几何改变时查找最近的原生刷新容器，仅给已识别的刷新指示器增加 translationY，偏移为列表遮挡边界在刷新容器中的坐标。列表本身仍可滚入玻璃后方；原生指示器布局、刷新进度动画、拖拽阈值和刷新回调保持原生控制。恢复列表时撤销该平移。匹配自定义 swiperefresh.b 与 APK 中 AndroidX CircleImageView 的原始类名 a，不修改未知刷新实现或 Compose 内部控件。此版 ADB 连接中断，修复效果尚待真机验收。

### 2.1.17 浅色渐进模糊下的状态栏图标

用户反馈浅色模糊下白色系统状态栏图标看不清。TopBarSession 在首页或动态页实际挂载渐进模糊时，使用与材质一致的 themeMode / UI_MODE_NIGHT 判断，通过 WindowInsetsController 只设置 APPEARANCE_LIGHT_STATUS_BARS 位：浅色开启（深色图标），深色关闭（白色图标）。预绘制时仅在该位不一致时写入，避免原生皮肤更新后持续出现错误颜色。

首次接管保存原生状态；观察到原生后续改变时更新恢复值。没有渐进模糊、关闭适配、异常回退或会话销毁时恢复仍由本模块持有的状态栏位，不覆盖原生已改变的状态。其他系统栏 appearance 位不受修改。当前 ADB 无在线设备，浅色/深色、皮肤切换、离开页面和关闭适配的实际表现待真机复测。

2026-10-24 15:02，通过用户提供的新 ADB 端口安装 2.1.17 / 235，并重启 B 站进程。首页截图 `C:/tmp/liquidtab-bili-20261024/status-home.png` 确认浅色背景上的状态栏时间及系统图标为深色。随后前台切到 UU 远程，暂停触控；本轮未完成关注页、按压皮肤缩放、深色切换及关闭适配恢复的实机回归。

### 2.1.16 顶部渐进模糊、动态工具栏与按压皮肤

参考 `C:/IDE/Android/liquidglass_sketch/liquidglass/src/main/java/dev/liquidglass/components/ColorOs17ProgressiveBlur.kt`、`ColorOs17BlurPolicy.kt` 和 `docs/coloros17-progressive-blur.md`，适配为原生 View 桥接 `BilibiliProgressiveBlur`。参考项目保持只读，没有引入整套 Compose 库或打包厂商桩类。

调用 `OplusRenderEffect.createGradientBlurEffect(30f, 0f, true, 3f, 0, 0, 0)` 和 `OplusViewBackgroundRenderEffect.setBackgroundRenderEffect`。保留 ColorOS 17 营销版本、Oplus SDK >33 或 33.34+、材质/窗口模糊开关、动画等级 1/2 和硬件加速检查，监听开关变化，卸载时清除系统效果。浅色覆盖渐变 alpha 1/.7/0，位置 0/.6/1；深色 .4/0，位置 0/1；滚动覆盖范围为顶部栏底边 +24dp。没有使用 View.setRenderEffect 冒充背景模糊。

动态页保留原生“关注”标题，移除其胶囊背景；按当前深浅模式设置文字颜色。原生 `fo_publish_menu`（含监听器）移到分类栏同一行右侧的 44dp 圆按钮，分类胶囊为其保留空间。`dy_app_bar` 保持原生 CoordinatorLayout 父节点、Behavior 和 LayoutParams；独立渐进模糊 View 是它的低层级兄弟，编辑按钮在外层前景。正文的测量和可滚动顶部留白仍由原适配维护。退出时恢复编辑控件的原父节点、顺序、布局参数，以及顶部颜色和背景。

2.1.14 调试版曾将分类 AppBar 移入 FrameLayout，触发 CoordinatorLayout 旧依赖图在 onPreDraw 中把 FrameLayout.LayoutParams 转为 CoordinatorLayout.LayoutParams 的 ClassCastException。2.1.15 已移除这条重挂载路径，并在真机重新进入关注页成功。系统模糊和编辑玻璃的回退采样改为独立的 dy_fragment_container，避免采样含模糊层的 pager。

2.1.16 的主题底图绘制使用与 onDraw 面板一致的 outerPanelScale 和中心点，并在缩放后使用同一 clipPath；选中镜片的场景也使用相同绘制入口。修复前独立皮肤底图没有面板缩放，按压时会与放大的玻璃脱节。

首页模糊为页面与工具栏之间的独立层，传统分类栏与其共享父容器并提高分类栏层级。非 ColorOS/禁用/接口失败时，回退只读取独立 pager RenderNode，使用常规模糊和纵向淡出；不采样包含自身的父页面。日志为 `[LiquidTab][TopBlur] scene=home|dynamic backend=...`。接口日志成功仍须结合截图和滚动确认固件实际渲染。

### 2.1.11 内侧皮肤矩形边角

用户反馈 2.1.10 仍有直角。重新观察发现此前截图确认的是玻璃外侧未越界，遗漏了胶囊内部较窄皮肤底图的矩形边缘。底图随图标快照一起使用了槽位内边距和高度缩放，外层裁剪无法清除胶囊内部的矩形边缘。

现在快照中排除 `tab_background`，只保留人物、文字和角标；主题背景通过独立的面板背景绘制回调铺满玻璃宽高，并复用玻璃外轮廓裁剪。选中镜片的采样场景也包含同一背景。原生主题 ImageView 的尺寸和布局不变，快照期间暂时设置的 alpha 在 finally 中恢复。

Debug 实机再次验证当前主题：首页与动态页内侧皮肤底图已延伸至玻璃圆弧，不再出现此前较窄底图的竖直边缘和下角接缝；人物图标与选中态保留。

最终 Release 测试包已签名安装并重启进程，首页截图再次确认当前主题底图铺满胶囊至圆弧。构建、作用域、签名与 16 KiB 对齐检查通过。

### 2.1.10 底栏皮肤边角

原生主题底图随导航快照在 `dispatchDraw` 中绘制，此时 `onDraw` 的玻璃背景裁剪已恢复。现在 `drawNavigationSource` 独立保存 Canvas、应用同一条外层 `clipPath`，绘制后通过 finally 恢复，确保主题底图不会越过胶囊角部；材质、图标和点击映射不变。

PLQ110 / 哔哩哔哩 9.16.1 的当前主题已完成 Debug 实机截图对照：首页和动态页两侧下角均沿玻璃胶囊收口，底栏标签切换正常。

最终 Release 测试包已签名安装并重启 B 站，截图再次确认首页两侧下角无皮肤直角外露，主题人物图标和角标正常。Debug/Release 构建、作用域、签名、16 KiB 对齐检查通过。

### 2.1.9 实机修正与皮肤

Debug 已在设备观察顶部图案、原生底栏人物图标和选中态，全部/视频切换及滚动通过。最终 Release 测试包已签名并安装，versionCode 227；构建、APK 契约、作用域、签名和 16 KiB 对齐检查通过。设备随后在使用其他应用，因此安装后仅停止后台 B 站进程，下一次打开加载新版；最终 Release 和最后的底图 alpha 调整未再进行截图验收。SVGA 连续动画尚未验证。

动态页实际使用 ExhibitionFragment / MediatorFragment。`fo_app_bar` 内的原生 Toolbar 名为 `nav_top_bar`；MediatorFragment 的 U8 写入页面根 paddingTop，`dy_app_bar` 下的 MediatorTabLayout 则含两个自定义分类按钮。

底栏通过共享原生导航投影绘制当前应用的图标、文字及角标，保留原生图标/文字尺寸，停用内置固定 B 站图标绘制；原有导航控制器和点击映射继续使用。已确认原生 `TabHost` 的直接子 ImageView `tab_background` 是主题底图，独立快照时仅将其 alpha 乘以 0.38，绘制后立即恢复，不降低人物图标、文字或角标的透明度。

本版把页面根的固定留白移到 `dy_list` 等实际滚动列表，正文使用完整视口，两个原生顶栏覆盖内容；分类标题父容器的实心背景被单独保存并清除，文字、选中态和点击仍归原生处理。退出时恢复这些状态。

皮肤继续由应用自身加载。首页装饰 `main_top_layout`、传统分类图片及动态 `fo_main_top_layout` 在玻璃内部按原视图绘制，使用 96/255 的图案透明度，再叠加现有玻璃底色；保留页面内容穿透，避免整块皮肤背景挡住内容。采样拒绝目标视图及其祖先，不会把包含玻璃的页面再次采样。已实测当前蓝色图片皮肤、全部/视频切换、滚动穿透、第一项顶部留白和底部内容延伸。未遍历皮肤商城或验证切换到所有其他皮肤。

新版布局 `bili_app_list_home_frame_fragment_layout`（样本中为 `res/YE8.xml`）：

- 根 CoordinatorLayout 的 `content` FrameLayout 承载页面。
- `main_top_layout` ComposeView 负责大面积顶栏装饰。
- `tv.danmaku.bili.home.widget.top.HomeAppBarLayout` 包含 `top_bar_collapsible`、`top_bar_fixed` 两个原生 ComposeView。
- `tv.danmaku.bili.home.components.topbar.e` 为混淆后的 TopBarComponent。它设置上述 Compose 内容并监听 AppBar 偏移；这些业务回调保持原样。
- `tv.danmaku.bili.widget.PinnedBottomScrollingBehavior` 继承 Material `AppBarLayout.ScrollingViewBehavior`，原有 `overlayTop` 可用于内容重叠。
- Compose 背景节点真实 DEX 名为 `androidx.compose.foundation.p`，绘制方法为 `e(V0.P)`，末尾调用 `drawContent()`。不能拿反编译别名 BackgroundNode 直接反射。

传统布局 `bili_app_fragment_main`（样本中为 `res/6R5.xml`）包含旧版 `tv.danmaku.bili.ui.main2.widget.HomeAppBarLayout` 与原生 Toolbar；同样通过原组件加材质，不构造替代导航。

## 实现与边界

`BilibiliTopBarHooks` 独立于底栏发现流程，在主 Activity 恢复时注册布局会话。仅接受 9161100，作用于上述精确宿主及其 `content` 同级页面。

- 原生行增加左右 12 dp、上下 4 dp 边距，背景和裁剪为胶囊。
- 搜索行和分类行都采样独立分页容器（原生 ViewPager/ViewPager2）的 RenderNode，复用上游圆角折射 shader 与 `NativeBackdropBlur`。分类行是该容器的同级视图，不采样包含玻璃行的 content/root。材质还会拒绝以自身或其祖先作为采样对象，避免绘制反馈。
- 根据 native row 绘制作用域与尺寸过滤整行 Compose 背景，保留小搜索框、徽标等背景；不修改 Compose 状态或导航回调。
- 在已验证的首页 AppBar 可见且总开关开启时保留玻璃，不以是否存在 RecyclerView 决定外观。通过已确认的 `PinnedBottomScrollingBehavior` 测量/布局回调将 content 扩展为父容器完整高度，固定到父容器顶部。RecyclerView、ScrollView 和 NestedScrollView 设置顶部 padding，覆盖状态栏、搜索行、分类行及间距；`clipToPadding=false`。ComposeView 保持原有尺寸和 padding，在实际大尺寸竖向 LazyColumn/LazyGrid 的测量策略中注入 contentPadding。未识别到上述容器的分页使用页面根容器留白，分页容器自身保持全高；分页容器暂不可用时保留玻璃底色，不复用旧页面采样。
- 原生 behavior 的字段 `c` 缓存状态栏高度，并在测量时设置 content 的底部 padding。全高模式下，在原生测量期间将缓存临时置零，测量后恢复缓存值；避免把这段高度再次从页面底部扣除，也避免每次 traversal 将 padding 在原值与零之间来回切换。
- 旧版分类栏来自 `bili_app_fragment_primary_multi_page`（`res/wXA.xml`）的 `tabs_layout`，其中包含 `tabs_shader_container` 和原生 `HomePagerSlidingTabStrip`；pager 是其同级。移除 pager 对 tabs_layout 底部的顶部约束、改为对齐父容器顶部；分类栏在绘制和触摸坐标上跟随搜索栏底部，成为覆盖在内容上的第二行胶囊。仅隐藏分类行原来的背景图和分隔线，保留文字、指示条及分类菜单。
- 深浅色、模糊、液态玻璃、纯色、描边及总开关复用现有设置。顶栏行高由原组件决定，底栏高度滑块不改变原生顶栏行高。
- 关闭总开关或 Activity 销毁时恢复背景、边距、outline、装饰 alpha、分类行位移/层级、pager 原有约束、列表 padding/clipToPadding、容器 padding 及原生 behavior 布局，并释放 RenderNode 显示列表。
- 跟随原生内容脏帧和滚动刷新，没有固定帧率的顶栏刷新循环。配置通过既有异步读取接口更新。
- GPU/反射失败会记录诊断并退化为材质底色；不能把这种状态称为实时折射已生效。

两组已退役应用图标的物理删除被工具自动审批拒绝；原文件仍在 `assets/weibo/` 和 `assets/mi_market_icons/`。Gradle 将二者排除出所有 APK。

## 验证

只读样本契约检查（Python 标准库）：

```powershell
python tools/verify-bilibili-apk.py <APK路径> --aapt2 <aapt2.exe路径>
pwsh -NoProfile -File tools/verify-adapter-workspaces.ps1
```

首个检查验证版本、7 个真实 DEX 类及所需方法、原生资源名、新版布局中的 ComposeView 数量和旧版分类/pager 布局，并输出 SHA-256。它不证明 Hook 已执行。

## 真机验收待办

2026-10-24 已连接 PLQ110，哔哩哔哩 9.16.1。旧版日志为 `mode=unmatched`；实际动态页为 ExhibitionFragment / MediatorFragment，顶栏资源名是 `nav_top_bar`，不是此前静态别名 `toolbar`。修正后日志为 `mode=fragment-toolbar`。已验证顶部玻璃、全部/视频分类切换和当前所选皮肤图案。其余项目仍按下列清单验收。

- 启用模块且仅勾选国内版 B 站，重启进程，查看 `LiquidTabTopBar` 安装/降级日志。
- 首页顶栏搜索、头像、消息、频道点击与横向切换；列表第一条完整可见。
- 快速滚动、回顶、顶栏折叠/展开、下拉刷新、底部标签切换、横竖屏重建。
- 深浅色与默认皮肤、各顶栏布局实验分组。自定义图片皮肤可能继续盖住部分玻璃，尚无实测。
- 背景运动时确认模糊与折射更新，无黑块、递归反馈、明显掉帧。
- 跳转搜索、视频详情、动态、会员购、我的、Web 页面，确认回退正确且无跨页面残留。
- 关闭总开关确认原始边距/背景/分类栏约束恢复；重新开启确认布局不重复偏移。

## 2.1.1 截图反馈修正

用户提供的 2026-10-24 00:18 截图显示搜索胶囊后为黑底，分类行仍有蓝色实色背景。静态追踪确认旧版分类行处于 content 内部而非 AppBar 内部；此前的直接子项发现漏掉这一行。此版补充原生分类栏适配，并将内容视口铺到顶部、移除本模块额外引入的列表顶部空白。没有 ADB 设备可用，尚未对该截图场景进行修正版真机复测。

## 2.1.2 顶部遮挡与底部黑边反馈

用户的下一张截图已显示两行玻璃，但首条内容被覆盖、视口底部出现黑边。此版按展开状态下的固定几何为列表添加顶部 padding，滚动或下拉刷新期间不跟随动画逐帧改变 padding；布局尺寸或方向变化时重新计算。全高模式清除 native content 底部状态栏 inset，保留列表自身的原生底部 padding。检查脚本补充校验原生 behavior 缓存字段 `c`，以约束此处反射修改。仍无 ADB 设备，修正版视觉结果须实机确认。

## 2.1.3 切换分区恢复实色背景

用户反馈任意分区切换后分类栏重新上色。样本 HomeFragmentV2 的背景切换逻辑会再次对基类成员 Q（tabs_layout 的背景 ImageView）调用 setVisibility(0)、setAlpha(1)，并在 ValueAnimator 更新中写入 alpha。此前仅首次隐藏，因而会被原生动画恢复。现在仅对已登记的分类背景图与分隔线拦截 View.setAlpha，将显示透明度保持为零，并记录原生请求值；退出玻璃模式时解除登记、恢复原生请求的透明度。分类控件、指示条、菜单及其他 ImageView 不登记，不受此 Hook 影响。没有进行修正版真机分区切换验收。

## 2.1.4 动画、影视、S16 恢复原顶栏

用户确认上述分区会回退。检查发现会话此前在未找到大尺寸竖向 RecyclerView 时调用 restoreAppearance，将外观、几何和背景抑制全部撤销；页面采用不同容器或处于加载阶段也会触发。此版移除此列表识别回退门槛，使用独立分页容器作为材质采样源，并扩展原生滚动容器 padding 识别。外观仍在关闭总开关、原生首页 AppBar 隐藏、宿主销毁/替换或异常时恢复。未连接设备，不能将静态修正当作三个分区的真机验收。

## 2.1.5 分区留白及首次布局

目标 APK 的 `BangumiHomeFlowFragmentV5.onCreateView` 使用 ComposeView.setContent，原先只检查传统滚动容器，因而遗漏 OGV 内容。此版补充 ComposeView，并对分页中没有识别到滚动容器的可见页面根容器添加可恢复留白。布局完成和分页滚动立即使扫描失效，消除 250 ms 节流错过首次布局、需要刷新才出现 padding 的路径；原生重新设置 padding 时也重新应用。分页根容器与滚动容器互斥，不叠加留白。未连接设备，动画、影视、S16、新征程的首屏及切换验收仍待实机确认。

## 2.1.6 Compose 可滚动留白与动态页原生顶栏

2.1.5 的 ComposeView 外层 padding 是固定视口留白，不会随 Compose 内部滚动。改为仅在已登记首页 ComposeView 的大尺寸竖向原生 lazy 测量中临时代理 PaddingValues.calculateTopPadding，测量结束恢复原字段；原生 scroll state 和内容继续管理滚动。目标 APK 的 raw policy 为 `androidx.compose.foundation.lazy.C` / `lazy.grid.F`，字段 `b` 表示竖向，`c` 为 PaddingValues。AndroidComposeView.onMeasure/v/w 提供归属范围，约束过滤水平及小尺寸嵌套列表。覆盖高度变化时使用目标 APK 原生 LayoutNode 子树重测接口，避免普通 requestLayout 复用未变化的 Compose 约束。关闭/离开后撤销登记并触发原生重测。此桥接不适用于未知的自定义滚动渲染器。

动态页 `FollowingHomeFragment` 原生分支装载 `ExhibitionFragment`：`fragment_following_home_exhibition` 的原生 Toolbar 位于 `fo_app_bar` 内，与 ViewPager 是兄弟。为该 Toolbar 添加玻璃材质，保留状态栏 padding 及原生列表的滚动留白；材质从状态栏留白下方开始绘制，从分页内容采样，抑制 fo_main_top_layout/tabs_divider 装饰，并在退出动态页、关闭开关或销毁时恢复。发布按钮、分页、刷新、原生滚动回调均保留。未登录页面可应用同一 Toolbar 材质，但没有分页时使用底色。

APK 还包含由 `following.following_list_use_cmp` 控制的灰度 `FollowingListCmpRootFragment`，通过路由加载 Compose 动态页。这套界面没有上述独立 Toolbar，当前保持原样并记录明确日志，不强制改写原生灰度开关。无 ADB 设备，尚未验收 Compose 分区留白滚走、动态页背景采样及页面往返效果。

## 2.1.7 CMP 动态顶栏与底部空白

用户截图的“关注”标题、发布按钮和独立全部/视频切换行符合 CMP 分支，前版仅覆盖传统 Toolbar。目标 APK 的 `kntr.app.following.followinglist.ui.FollowingListPageKt.e` 创建原生顶栏，`ui.x.invoke` 在原生 Column 中依次创建顶栏和列表。此版在 CMP Fragment 创建其容器后登记会话，通过原生 Composer 的 LocalView 确定范围。顶栏外层使用原生 drawWithContent/zIndex Modifier；在该顶栏绘制期间仅抑制满尺寸皮肤图片、背景和细分隔线，保留文本、图标、语义和点击。根节点测量策略代理在启用时委托原生 Box 策略，禁用时委托原生 Column；顶部留白交给已验证的原生 lazy contentPadding，原生列表可以滚到玻璃后方。

在预绘制阶段独立录制 CMP 内容显示列表，录制时整个原生顶栏不绘制，再供顶栏玻璃采样；不直接采样包含自身玻璃的原生 RenderNode，以免反馈或环形引用。停止/销毁释放录制节点及材质，原生 padding/测量委托随会话撤销。反射或绘制契约失败时撤销对应适配并记录日志。

底部另有确定的状态恢复问题：进入动态页前，原生代码会清除共享 content 的首页留白，而旧版 restoreAppearance 又把首页保存的底部 padding 写回。动态分支现在保留原生切页后的 padding 状态，登记同一个受控全高 content，在动态页期间清除多余底部留白并保留原生底部导航点击层。没有连接 ADB 设备，CMP 顶栏玻璃、列表滚过顶栏、底部填充、开关恢复及页面往返仍待真机确认。

## 2.1.8 动态页主框架顶栏遗漏

用户反馈 2.1.7 顶部仍不变。继续检查目标 APK，`BaseMainFrameFragment.fg` 会按当前 tab 的配置决定共享 HomeAppBarLayout 的高度，并更新 ToolbarCenterTextView；动态 Fragment 内部并不总是拥有可见顶栏。2.1.7 只在 following_home_container 子树找 Toolbar，且仅发现 CMP 容器就提前返回，遗漏了 content 兄弟节点中的共享顶栏。此前仅依据截图把界面归为 CMP，不能据此确定实际顶栏归属。

动态分支现在首先查找共享 content 所属 CoordinatorLayout 中可见、有尺寸的 HomeAppBarLayout，复用已经用于首页的原生 Compose 行/Toolbar 玻璃处理，抑制同级 main_top_layout 装饰，从独立 content 采样，并给其原生竖向内容设置可滚动留白；退出时恢复。只有没有共享顶栏时才进入 CMP 或 Fragment Toolbar 路径。CMP 须实际挂载顶栏 Modifier 才算命中，不再仅凭容器存在截断查找，也不会为未创建顶栏的 CMP 内容添加假定的顶部留白。

LSPosed 日志增加 `[LiquidTab][Dynamic] mode=shared-main-frame`、`mode=fragment-toolbar`、`mode=unmatched`，以及 CMP Modifier 挂载与安装/绘制失败原因，便于实机确认匹配分支。仍无 ADB 设备；此版修正了已确认的代码覆盖遗漏，实际顶栏归属与视觉效果尚不能由本地编译证明。

debug 使用本机调试签名；release 未配置发布密钥，输出为 unsigned。不要声称能覆盖签名不同的既有安装。

本次本地检查结果：APK 静态契约、三处作用域一致性、Debug/Release 构建（含 lintVitalRelease、R8）通过。默认 wrapper 的 Gradle 9.6.1 下载超时，使用本机已有 Gradle 9.7.1、JDK 21 和 SDK 37 完成构建，未修改 wrapper URL。`dist/` 中可生成使用 Android 调试证书签名的精简测试包，不能当作正式发布签名。

### 2.1.24 列表到顶时皮肤不透明

顶部玻璃的皮肤图层不再固定为 96/255。使用当前可见列表的 canScrollVertically(-1) 判断是否到顶：到顶为 255/255，滚离顶部恢复 96/255。ComposeView 继续检查内部 AndroidComposeView 的滚动语义；没有可识别的可见列表时保留 96/255。首页顶栏、分类栏、动态页共享顶栏及独立分类/编辑按钮均应用该规则。透明度变化只使 Drawable 失效，不增加定时刷新。玻璃采样、原生皮肤加载与文字图标保持现有路径。尚待真机验证到顶、滚离顶部和切换分页时的视觉效果。

### 2.1.25 顶部皮肤透明度过渡

皮肤目标透明度改变时，通过 ValueAnimator 在 220ms 内减速过渡；反向切换从当前显示值续接。同一目标不会在每帧 update 时重新启动。无皮肤或视图未挂载时直接设置，release 取消动画并同步最终值。尊重系统动画时长设置。只对皮肤图层透明度插值，尚待真机视觉验收。

### 2.1.36 播放详情页简介／评论与弹幕栏

适配 9.16.1 竖屏普通播放详情页的 `UnitedTabLayout` 和 `danmaku_input_parent`。左右使用现有玻璃材质，原生标签文字、选中指示条、弹幕输入与开关保持原生处理。只在已登记弹幕 ComposeView 的绘制范围内去除满尺寸背景，保留小尺寸开关背景。隐藏 `tabs_back_board`、`shadow_dig` 与 `tabs_gradient_shadow`；分页顶约束从 tabs 下方改为容器顶部，原生 RecyclerView 与 Compose lazy 列表补可滚动的顶部留白。背景采样限定为独立 pager，不包含标签与输入胶囊。暂停、横屏或关闭模块时恢复背景、透明度、分页约束和列表留白。

依据：本地 APK `theseus_united_video_details` 布局及设备的 `UnitedBizDetailsActivity` 视图层级。静态契约检查覆盖资源 ID、分页约束及原生类。编译与静态检查不代表实际视觉验收。

本次验证：Debug/Release（含 lint、R8）构建及 46 项类契约检查通过。使用同一 Android Debug 证书签名的 2.1.36 已覆盖安装至 PLQ110，重启 B 站后检查深色播放详情页。层级显示 pager 顶部为 0，原背景板与分隔线 alpha 为 0；滚动截图 `C:/tmp/liquidtab-playback-backdrop.png` 可见推荐图在左侧玻璃内模糊透射。简介切到评论后列表正常加载，既有底部评论输入玻璃仍显示；点击上方弹幕输入胶囊可正常打开原生编辑器和键盘，未发送内容。浅色、弹幕开关状态切换、横竖屏往返及关闭模块恢复尚未真机验证。

### 2.1.37 紧凑标签底座与滑动选中胶囊

用户明确选择“两个标签共用紧凑玻璃底座，选中项有滑动胶囊”。前版把整块剩余宽度涂成胶囊且保留了下划线，造成大段留白和指示条落在底座外。本版按原生标题、评论数和字体尺寸确定等宽分段；底座左对齐，宽度受右侧弹幕胶囊边界限制。通过 `TabLayout.setSelectedTabIndicator` 将原生下划线替换为整高内缩玻璃胶囊，沿用其点击及 ViewPager 滑动动画、原生触控与无障碍节点。选中胶囊使用更亮的填色，与共用底座区分；暂停或退出时恢复原生宽度、对齐、Tab 模式及指示器。契约检查扩展至原生 TabLayout API 和反射字段。

