# X 与森空岛：虚拟导航适配

## 安装包证据（2026-11-04）

| 应用 | 包名 / 观察版本 | SHA-256 |
| --- | --- | --- |
| X APKS | com.twitter.android / 12.39.0-prod.01 (312390001) | 6018fd826118b9dd18a7ba35e62a8213a24187fb6ce2a831ac0eca4023bfe0d9 |
| X base.apk | 上述 APKS 内 base.apk | 1969ef11f6e6b0ce0c71bc54d5923007b7684f43ab682fc0e09df5bbb6792c65 |
| 森空岛 | com.hypergryph.skland / 2.3.0 (200300031) | e5029924d0d50ce8d227e38532c7c577ce41e4247e39ee0104bfb8f84901bce7 |

工具：Android SDK aapt2 37.0.0、现有 JADX 1.5.5 Java API。REA Android 检查返回 `capability_unavailable`：本机没有配置 `REA_JADX_MCP_JAR`；没有将失败调用冒充分析证据。没有执行安装包。

- X 的 `com.x.android.main.MainActivity`（classes6.dex）反编译包含 Compose Composer/Modifier 和组合函数。`com.x.main.a0.b` 遍历原生标签 Map，比较当前 `com.x.navigation.wd` 计算选中值；`a0.e` 把该值和原生回调传入 Material 导航项 `androidx.compose.material3.h8.b`。后者调用 `androidx.compose.foundation.selection.c.a(..., selected, ..., Role(4), onClick)`，明确提供选中 Tab 语义。原生玻璃导航分支 `com.google.android.gms.internal.mlkit_vision_common.j` 同样以当前索引调用 selectable、Role(4)；收起到单项时不强行替换。
- X 的 `com.x.android.main.n00.invoke` case 3 依据 `wd` 标签类型选择 `home_title`、`tab_explore_title`、`grok_tab_name`、`settings_notifications_timeline`、`home_direct_messages`、`tab_communities`、`spaces_tab_name`，传入 `a0.f` 作为原生图标内容描述。适配只接受这些宿主本地化资源，且要求首页项存在，避免误选底部内容操作组。无需额外猜测选中状态 Hook。APKS 中另外含 arm64、en、zh、xxxhdpi 配置分包；代码检查以 base 为界，运行时图标和本地化由宿主真实资源/语义提供。
- 森空岛公开 DEX 为 SecNeo 包装层（JADX 26 loaded classes / 顶层列表含包装类与 R），没有恢复受保护的导航控制器。资源 `res/Wr.xml` 对应 `container_page_fragment`；底部 `androidx.compose.ui.platform.ComposeView` 使用 `bottomNavCompose` (0x7f0900be)，`layout_gravity=bottom`、宽 match_parent、高 wrap_content。Manifest 明确声明 `com.hypergryph.skland.MainActivity`。
- 详细本地中间文件位于 `.tmp/social-evidence/`；不将第三方完整反编译源码加入适配源码。

## 实现

两个适配通过独立元数据/注册表接入合并包，使用共享 `VirtualNavigationAdapter`，没有复制渲染核心，也不设置版本门槛。X 限主 Activity，森空岛进一步限 `bottomNavCompose` 子树。导航数、屏幕横向顺序、标签、选中状态、点击全部取运行时 accessibility provider；没有硬编码坐标或以点击成功代替真实选中状态。

共享桥接检查底部横向的 2–7 个（X 至少 3 个）可见可点击语义节点，并要求唯一选中项。缺失提供器、隐藏反射 API 不可用、角色/布局不符、截取失败或无法安全去除底栏背景时，不替换原生导航。点击前刷新并核对 virtual ID 与标签，拒绝过期路由。使用透明代理行接入既有 Sketch 27 宿主；只裁掉原生画布里已识别的导航矩形，不对全屏 Compose 根设置 alpha。原生图标从该区域截取，剥离一致的纯色背景；渐变/纹理背景不承诺可替换。关闭、页面离开、宿主销毁时撤销裁剪。

## 验证边界

纯 JVM 策略测试覆盖有效动态槽位、顶部/重叠/歧义候选拒绝、过期点击身份和透明化/空白截图拒绝。实际构建和签名核验见本次合并包交付记录。

尚未进行 X/森空岛设备运行、登录态切换、辅助功能提供器可达性、实时背景/图标视觉和点击验收。X 静态确认了普通/玻璃底栏的 selectable 语义及七种原生标签资源，运行时有效节点和画布截图仍需设备确认；森空岛受保护控制器未解包。`iconOnly` 使用原生单槽图像，原生槽内部若自带文字，图像中仍保留这些文字。以上属于能力检测接入，不能描述为八个应用均已实机适配通过。
