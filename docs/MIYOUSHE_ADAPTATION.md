# 米游社普通底栏适配

独立 flavor：`miyoushe`。模块包名 `io.github.liquidtab.miyoushe`，版本
2.1.111 / 329；三处 LSPosed scope 仅包含 `com.mihoyo.hyperion`。
使用独立配置，可覆盖前版米游社模块，与其他 LiquidTab 构建共存。

用户明确要求使用普通底栏。该构建使用项目现有 `GlassHostLayout`，没有
MeloX 依赖、资源、Compose 注入宿主或专属资源加载器，Xposed 入口为标准 HookEntry。

## 输入与证据

用户提供米游社 2.117.0 / 2117000。APK SHA-256：
`55e139c67b3c1864bf1414690b783561eff9e69ba98dc65c746c08e1f78a15c9`。

REA Android provider 缺少 `REA_JADX_MCP_JAR`，使用本机 JADX 1.5.5、
Android aapt2 37 和 DEX 结构解析，没有 REA Evidence ID。APK 和反编译输出保留本机。

- `activity_hyperion_main` 的 `mHomeAcRoot` 是 FrameLayout，包含内容
  `mHomeAcContent`（原 bottomMargin 54dp）和 `ll_bottom_button`。
- 底栏类为 `com.mihoyo.hyperion.main.views.HomeBottomContainerLayout`。
  四个页面控件为 `mHomePageRbHome`、`mHomePageRbDynamic`、
  `mHomePageRbMessage`、`mHomePageRbMe`，中间的 `mHomePageIvPost` 是独立 ImageView。
- `HyperionMainActivity.R4()` 绑定 HOME / DYNAMIC / MESSAGE / MYSELF，
  页面点击进入 `f9()`，发布进入 `g9()`，由后者继续原生登录及发布流程。
- `HomeRadioButton.getMSelectedStatus(): boolean` 返回真实选中状态。
  ScrollTopRadioButton 继承它，DynamicHomeRatioButton 继承 ScrollTopRadioButton。
- `view_home_tab_radio_btn` 的 `mHomeTabIconSlot` 包含 ImageView 和 Lottie；
  `mHomeTabRadioBtnTvName` 是标签，`mTextDot` 和 `mSmallDotContainer` 是角标。

`tools/verify-miyoushe-apk.py` 检查 5 个类、getter 原型、继承关系和 12 个布局 ID。
JADX 中未还原的大型方法不作为适配依据。静态契约不代表运行效果，也不能
证明其他版本、热修复或全部服务器配置均兼容。

## 实现范围

适配位于 `adapters/miyoushe/src/main/`。底栏使用普通玻璃、滑块、手势、配置和生命周期，
不修改共享渲染或其他应用适配器。物理顺序为首页、动态、发布、消息、我的；
发布保留中间操作位，不参与页面选择，关闭发布后由普通底栏压缩剩余槽位。
MiyousheSlots 显式转换页面索引与物理槽位，避免消息、我的被中间操作位错移。

点击转发原生 `performClick()`，选中状态读取专用 getter，不预先提交点击的
页面；保留重复点击回顶、登录拦截与发布流程。图标绘制米游社已有的图标槽
和角标，文字使用原生内容和颜色，同时跟随普通底栏的字号、图标缩放及仅图标设置。
不添加第三方图标资源。

仅发现确认的主页布局和资源；四个 getter 必须恰有一个返回 true。
内容延伸到玻璃后方，纵向滚动容器增加末尾留白；不重复为嵌套列表增加空间。
关闭或宿主移除时恢复所持有的 margin、padding 和原生底栏属性。
原生场景与共享玻璃宿主为兄弟节点，避免背景自采样。
自动主题采用目标进程 Configuration，手动深浅色及普通材质参数由共享宿主处理。
没有顶部栏、帖子详情工具条、青少年模式、播放条或收缩适配。

## 检查与验收

```powershell
./gradlew.bat :app:assembleMiyousheDebug :app:assembleMiyousheRelease :app:testMiyousheDebugUnitTest
powershell -NoProfile -File tools/verify-adapter-workspaces.ps1
python tools/verify-miyoushe-apk.py <用户APK> --aapt2 <aapt2.exe>
python tools/verify-split-apks.py --aapt2 <aapt2.exe> --flavor miyoushe
```

本次 Debug / Release 构建、Release lintVital（No issues found）、12 项单元测试
通过，其中 3 项覆盖发布位和页面索引映射。原生 APK 静态契约、四套源码作用域、
Debug 和签名 Release 的独立配置/字节码隔离检查通过；两种包均确认无 MeloX
类和资源。签名 Release 同时确认无 INTERNET 权限和 Xposed 编译桩定义。
没有运行完整 Debug Lint。

使用本机缓存 Gradle 9.7.1、JDK 21、Android SDK 37，未修改 Wrapper。
使用与前版相同的 Android debug 测试证书签名，v3 签名与 16KB zipalign 检查通过。
产物 `dist/LiquidTab-2.1.111-miyoushe-release.apk`，3,627,765 字节；SHA-256：
`25a0fb02c54815f145e18829516a51a5e3f359a364f1380d8c20e22972d59b8e`。

设备由用户验收，本次不安装、重启或操作设备。安装覆盖包，在 LSPosed 中启用
米游社专属模块及米游社作用域，重启米游社。重点检查五个入口、发布不移动滑块、
关闭发布后的四槽映射、重复点击回顶、消息角标、深浅色、列表末尾、键盘、
返回主页与模块关闭恢复。构建或静态检查不能替代这些设备行为。
