# TapTap 独立适配

## 输入与静态证据

- 用户提供的 `TapTap.apk`：`com.taptap`，`2.96.10-mkt#100000` / `296101000`。
- SHA-256：`8eaf842a494484f8cd42e624ca4ac9b4d52fd6caff268013c4b7d5472ce61eec`。
- 本机 JADX 1.5.6 定向反编译，aapt2 核验包身份与资源；没有执行宿主 APK。
- REA Android 接口因缺少 `REA_JADX_MCP_JAR` 不可用；CodeGraph 仍指向迁移前目录，本轮使用实际新目录源码。
- `HomeContentWidget.e()` 以代码构造 `RelativeLayout`：`tb_layout_home_fragments` 的 ViewPager 与匿名底部阴影在底栏上方，`HomeBottomBar` 对齐底部。骨架内容也使用同一 ABOVE 约束。
- `HomeBottomBar.getTabUris(): List<String>` 给出顺序，`getCurrentTab(): String` 给出真实选中状态。`s()` 按路由创建标签与原生点击监听；`v()`、`w()` 替换社区/我的游戏的实际子控件，`i()`、`j()` 恢复。
- `HomeBottomItemView.c(boolean, boolean)` 修改图标、标签与 Lottie 的选中状态；根 View 的 `isSelected` 不能代表选中页。
- `dl.a.f()` 默认顺序为找游戏、排行榜、社区、消息、我的游戏；绘制从原生标签取文字，设置页使用该默认顺序。
- `night_mode.h.a()` 通过 AppCompatDelegate 应用昼夜模式；适配读取宿主 Configuration。

## 实现边界

`adapters/taptap/` 只编译 TapTap 差异，复用 common 唯一玻璃、光学折射、阴影、高光、手势和设置实现。不修改已有适配或通用源码。独立包名 `io.github.liquidtab.taptap`，首次版本 `1.0.0` / `1`。

运行时验证类、资源、父子结构、无参 getter 返回类型、路由与子控件 tag 的一一对应、选中状态和布局尺寸。按宿主返回的路由顺序工作，不用宿主版本号限制能力。暂时缺失能力时隐藏玻璃、恢复原生 source。不同数量或顺序的控件不会被猜测映射。

玻璃绘制实时原生图标、Lottie、动态游戏图标和徽标区域，标签单独使用原生文字颜色与字体。点击调用当前附着子控件的 `performClick()`，保留重复点击、原生跳转、统计和登录逻辑。子控件替换后重新绑定。

MeloX 图标框按实际原生图像区域缩放：读取 ImageView/Lottie 的 Drawable 边界和 imageMatrix，映射回按钮坐标，排除原生触摸槽的水平留白。
最大图像区域作为主图标，保持宽高比并居中到 MeloX 提供的图标框；继续绘制原生子树的动画和徽标，标题由 MeloX 单独绘制。
无标准图像子控件时回退到标题上方的居中区域。尺寸、偏移和无效边界有独立几何测试，最终显示大小仍需设备验收。

仅解除已确认首页中 MATCH_PARENT 内容的 ABOVE 底栏约束，抑制匿名短阴影；外层纵向列表增加玻璃高度和底部间距的 padding，关闭/退出时按租约恢复。原生底栏控件与索引保留。

## 验证与设备验收

静态契约复核：

```powershell
python adapters/taptap/tools/verify-host-apk.py <TapTap.apk> --aapt2 <aapt2.exe>
```

本轮 `compileTaptapDebugKotlin`、`testTaptapDebugUnitTest`（25 项，含 4 项 TapTap 路由测试）、`lintTaptapRelease` 通过；lint 有 70 条现有共享代码警告、无错误，未报告 TapTap 专属源码问题。宿主 DEX 签名/继承/资源契约和适配目录隔离检查通过。记录在 `.tmp/taptap/` 与最终签名产物目录。编译、单元测试、lint、签名及隔离检查不能代替设备效果验收。

签名 Release：`dist/signed-release-20261030-142559-905/LiquidTab-1.0.0-taptap-release.apk`。R8 优化、混淆和资源裁剪保留；构建脚本完成 apksigner 验证、历史证书 SHA-256 一致性、zipalign 16 KiB 对齐和适配 APK 隔离检查。同目录保留 `SHA256SUMS.txt` 与 `taptap-mapping.txt`。

设备待验收：首次打开及五页切换、重复点击返回顶部、社区/我的游戏动态图标替换、未读徽标、浅色/深色、滑动指示器、隐藏入口、图标/文字大小、列表末项、横竖屏与键盘、进入详情再返回、模块开关恢复。未自动安装或清理设备数据。
