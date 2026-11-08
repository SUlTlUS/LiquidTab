# UU 远程底栏未替换的识别修正（2026-11-07）

用户反馈：LSPosed 已勾选 UU 远程，但底栏完全没有变化。

## 发现与修改

旧 `VirtualNavigationProxy.readTabs()` 只保留自身同时具有点击能力和标签的节点。
本地保存的宿主反编译文件 `.tmp/new-uuremote/e9.R0.java` 中，`m()` 在外层
Modifier 上添加点击动作，图标描述和文字则在内部子节点中创建。
这种结构不能保证点击容器自身有标签；旧筛选会漏掉容器，最终保留原底栏。

AndroidX 的可访问节点实现分别从 unmerged semantics 读取文字、描述和点击动作，
因此不能要求三者出现在同一个节点。参考：
[AndroidComposeViewAccessibilityDelegateCompat](https://android.googlesource.com/platform/frameworks/support/+/315a4226eb2151093c25d731e760ca667ef2fabe/compose/ui/ui/src/androidMain/kotlin/androidx/compose/ui/platform/AndroidComposeViewAccessibilityDelegateCompat.android.kt)。

新增可选的子节点标签解析：

- 只在 UU 远程开启；其他适配继续沿用原标签读取路径。
- 同时读取描述与文字，将匹配的导航标签关联到最近的可点击祖先。
- 图标和文字重复发布相同标签时合并；一个动作包含多个不同导航标签时拒绝。
- 点击 ID、选中态和矩形继续取原生点击容器，不把文字/图标叶节点当成点击动作。
- 保留主页限定、三/四项完整行、必需标签、唯一原生选中项、位置及截图检查。
- UU 日志增加选中态 Hook 安装/首次观察、节点读取失败、行缺失和截图失败阶段；
  去重并限制条目数量，不输出页面文本。

## 验证边界

新增 6 项纯 JVM 回归测试，覆盖图标/文字分离、三/四项导航、歧义父动作、
嵌套点击、循环或缺失父节点以及容器自有标签。
这些测试验证标签与动作的关联算法，不等于在宿主中执行过导航。

本次没有 ADB 连接设备，也没有安装 APK、启动宿主或修改设备配置。
此前原始 `UU远程.apk` 已不在历史路径，本次未重新反编译当前宿主版本。
当前发现是源代码中可确认的漏识别条件；用户设备是否还存在其他失败阶段，
仍需新包实机验收及必要时检查 `[LiquidTab][UU]` 日志。

构建日志：`.tmp/uuremote-fix-tests.log`、`.tmp/uuremote-fix-release.log`。

已完成 `:app:testAllDebugUnitTest`：43 个套件、159 项测试，失败/错误/跳过均为 0。
适配工作区身份、作用域、跨适配边界及修改文件 UTF-8 解码检查通过。

`:app:assembleAllRelease` 构建完成，保留 R8 优化、混淆和资源裁剪；lintVital 通过。
使用现有证书签名，apksigner、历史证书 SHA-256、zipalign 16 KiB 对齐、合并作用域、
适配隔离、MeloX 字体预算和 R8 mapping 核验通过。
只构建 all 合并版，版本仍为 1.0.0 / 1；没有安装到设备。

交付：`dist/signed-release-20261107-002834-043/LiquidTab-1.0.0-all-release.apk`。
同目录保存 SHA-256 清单、R8 mapping、验证标记及本次测试/构建日志。

## 用户补发 APK 后的核对

用户随后重新提供 `C:/Users/29373/Documents/OPPO 互联/UU远程.apk`。
通过本机 aapt2、JADX 1.5.5 和只读 DEX 结构读取脚本核对：

- 包名 `com.netease.uuremote`，版本 `4.44.0` / `444000`，minSdk 26、targetSdk 35。
- SHA-256 为 `6413dda915d673cf82a77f7ded9f39c140c23038f663b9c184c00120affd285c`，
  与此前适配输入完全一致，没有因宿主 APK 更新导致的混淆签名变化。
- `e9.N2` 父类是 `java.lang.Enum`，DEX 标志为 `0x4011`，包含公开静态 `values()`。
  这次检查确认了真实 enum 标志，不能将 JADX 的枚举恢复警告视为缺少 enum 能力。
- `e9.R0.m` 标志 `0x19`，完整描述符仍为
  `(LS0/p;Le9/N2;ZZZLYd/a;LF0/r;I)V`，与现有选中态 Hook 一致。
- 包内 `AndroidComposeView` 的可访问委托为 `r1.y`，节点提供器通过 `E2.a.F(int)`
  创建节点。文字读取经 `r1.F.r(y1.m)` 访问节点自身的 semantics 配置；
  描述和点击动作也分别取自节点自身配置。这支持对子节点标签与父动作分别解析。
- `y1.m.l()` 提供语义父节点关系；标签归属使用原生可访问树的父子 ID，
  没有引入固定槽位点击或猜测选中项。

REA 的 Android 工具因缺少 `REA_JADX_MCP_JAR` 不可用，以上是普通本机工具输出，
不是 REA Evidence。`E2.a.F` 的 JADX 输出有结构恢复警告，不能将其当作已运行验证；
未使用其警告区域推断实际分支执行结果。原始结构报告和聚焦源码保存于
`.tmp/uuremote-20261107/`，DEX 检查报告是 `contract.json`。

这次补发没有引出额外源码修改，因此无需重复构建；上方签名包仍是本次修复交付。
ADB 仍无设备，尚不能确认用户设备上实际失败阶段或安装后效果。

## 第二次反馈与实机排查

用户安装后反馈“还是无效”，随后提供无线 ADB 连接。本次连接 PLQ110，读取已安装包、
LSPosed 日志、Activity 视图树和截图；没有清理日志、应用数据或修改设备配置。

观察结果：

- 模块 `io.github.liquidtab.all` 更新于 00:29:19，UU 进程日志在 00:29:40 出现
  `native-selection-hook-installed` 和 `loaded com.netease.uuremote via DEDICATED`。
  配置读取为 `enabled=true`，所以不能再归因于未勾选作用域或模块关闭。
- 亮屏后截图确实为原生三项底栏。Activity 是预期的 `ComposeMainActivity`，
  视图树包含 `android.R.id.content`、`ComposeView`、`AndroidComposeView`，没有玻璃宿主。
- 日志没有 `native-selection-observed`，也没有前一版添加的导航扫描结果。
- 从设备读取的已安装 UU APK SHA-256 仍为上文 `6413dda9…ffd285c`，排除输入包不同。

源代码检查发现更早的入口错误：`findNavigation()` 只从 `DecorView.context` 解包 Activity。
[PhoneWindow.generateDecor](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/com/android/internal/policy/PhoneWindow.java)
使用 Application 创建 `DecorContext`，因此这种查找会在遍历原生提供器之前退出。
实机日志与该错误相符，但旧包没有记录根 Context，未直接观测其运行时类型。

修正为在当前窗口的 content/子视图 Context 中查找 Activity，并核对它的 DecorView
与扫描根视图属于同一窗口；仍保留原有主页白名单。新增 `scan-started` 与
`activity-unavailable` 日志，避免入口失败再次无记录。

选中态增加原生 presenter 状态读取：观察 `b9.Q3()` 构造完成及 `o(e9.N2)` 完成，
从其 `y` 字段获取 `se.Z`，通过 `getValue()` 读取实际已提交的枚举状态。
不把传入的目标 tab 或最后一次点击当成成功切页；原有渲染观察作为后备。
DEX 核对确认无参构造函数和 `se.Z.getValue(): Object` 存在，仍无宿主版本门禁。
日志只能证明原渲染观察没有收到回调，具体是否由 ART 内联导致尚未确认。

尝试用设备已有 Frida helper 做只读 Context/节点探针时，helper 报 SELinux policy
写入失败且没有返回探针数据；已终止此次 helper，没有修改 SELinux 配置或放宽策略，
不能将探针脚本视为运行证据。

修改后 159 项 JVM 测试通过，失败/错误/跳过均为 0；UTF-8 检查通过。
测试日志 `.tmp/uuremote-entry-tests.log`，构建日志 `.tmp/uuremote-entry-release.log`。
需安装本轮新包后继续实机验证扫描、选中态、截图、切页及原生行恢复。

本轮签名交付为 `dist/signed-release-20261107-004702-235/LiquidTab-1.0.0-all-release.apk`，
SHA-256 `d6606d026378c34c84bc0278ba2165ac1c69af5a21008322f9aaecf0c0d4286e`。
Release 构建、R8、lintVital、apksigner、历史证书 SHA-256、16 KiB 对齐、
合并包适配隔离与字体预算检查通过；同目录保留 mapping 和测试/构建日志。

### 获得安装授权后的第一次设备回归

用户明确允许覆盖安装并继续实机验证。00:48 覆盖安装 `004702-235` 模块成功，
强制停止并重开 UU 后，用户反馈“闪了一下又没了”。设备日志出现
`capture-failed IllegalArgumentException`，稳定截图仍为原生底栏。
这证明执行已走到完整行与唯一选中项检查之后，尚不能将此包视为修复验收通过。
该异常版本没有记录消息/堆栈，因此具体异常文本未知。

截图路径原来强制使用软件 Canvas。UU 页面包含 Compose 硬件绘制内容，
需要在真实硬件绘制环境中采集；增加 UU 专用的 `hardwareCapture` 能力开关，
通过独立根 RenderNode 录制原生导航区域，再由公开的
`HardwareRenderer + ImageReader` 光栅化并复制到可读写 ARGB 位图。
底栏以外的像素不进入最终位图，截图不包含模块叠层。其余适配保留原软件路径。
原生区域仍只在截图去底色和导航能力校验成功时裁剪，失败即恢复。

原生 API 参考：[HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer)。
最初尝试的内部 `createHardwareBitmap` API 被 Release lint 的 API 37 限制检查拦下，
最终实现已移除该反射路径，没有通过抑制 lint 或降低 targetSdk 绕过检查。
增加截图成功后端及异常根因消息的去重日志；复用 RenderNode、renderer 和 ImageReader，
结束代理或丢弃失败候选时销毁 renderer、关闭 reader 并丢弃显示列表。

### 硬件采集实测与图标刷新修正

`005608-023` 签名包已按持续安装授权覆盖安装。00:56 后实机截图可见玻璃底栏，
跨越进入“远程协助”和“我的”后仍然显示，没有重现首次截图异常导致的消失。
点击玻璃底栏成功进入对应原生页面，没有发起远控会话。

进一步检查发现“我的”页上可见胶囊/图标仍停留在“远程协助”，而 dumpsys 中
代理第三项已有 `isSelected` 标志，说明原生选中读取正确、可见投影刷新滞后。
修正代理每次更新位图后使槽位显示列表失效，以 revision/选中项变化通知玻璃宿主重绘，
并在原生点击成功后有限次延迟请求更新。所有更新仍重新读取原生状态，不提前提交点击索引。
UU 使用代理已完成的位图直接投影，跳过普通导航快照缓存（后者的完整原生子树条件
不适合只有一层槽位的虚拟代理）。

同时修正硬件截图的抗锯齿背景残留：只为 UU 的硬件路径恢复边缘 alpha，
使去掉纯色底板后的图标/文字不再携带白色边缘。新增两项像素测试检查
回贴原背景后的颜色重建、透明边缘及已有透明素材保持。

### 最新交付与本轮已观察结果

最终包：`dist/signed-release-20261107-010805-137/LiquidTab-1.0.0-all-release.apk`。
SHA-256：`a7b0f505f8e7c43d35d6b37bf9519287ace8ecf9579761d4addb7e93fbd9a654`。
161 项 JVM 测试通过，Release / R8 / lintVital / 签名证书 / 16 KiB 对齐 / 适配隔离
核验通过。已按用户授权覆盖安装此最终包并重开 UU。

最新包设备截图确认：

- 主页玻璃底栏可见；进入“远程协助”后页面、蓝色图标、文字和中间胶囊一致。
- 再进入“我的”，页面、第三项蓝色图标/文字及右侧胶囊一致；前一轮冻结问题未复现。
- 抗锯齿白边已消失，保留宿主图标、文字和红点。
- 观察到离线设备详情页时底栏隐藏。返回流程的触控验证期间前台切到了最近任务/
  LiquidTab 设置，已暂停触控并请求用户选择继续验证方式，不能将此段记为完整返回验收。

截图保存在 `.tmp/uuremote-final-assist.png`、`.tmp/uuremote-final-mine.png` 等本地诊断文件，
含用户页面内容，不复制到交付目录。交付目录只保留针对 UU 过滤后的设备日志、测试日志、
构建日志和签名验证产物。云设备四项动态变化、主题切换、远控会话与长期功耗仍未验证。

### 用户视觉反馈与原生明暗判断

用户补充浅色 TabBar 参考截图，指出当前视觉不对。对照实机确认底板偏灰，
原生 UU 内容为浅色，而设备处于系统夜间模式。只读模块偏好确认主题设置为自动（0）。
旧虚拟导航没有 TextView 可供共享主题探针识别，也没有提供 `resolveAutoDarkMode`，
所以材质退回系统夜间模式，在浅色页面上使用了深色涂层。

修正为在硬件截图通过纯色面板检查后、去除底板之前保存原生面板明暗，
交给 `resolveAutoDarkMode` 选择同一组件库的浅/深色材质。只影响 UU 已启用的硬件路径，
不改组件库的配色/光学参数，不改用户设置；手动明暗选择仍由共享配置优先处理。
透明或未验证面板返回未知，避免把透明黑当成深色背景。
增加原生浅色/深色/透明面板判断测试，并去除边缘 alpha 恢复中的逐像素临时数组分配。
