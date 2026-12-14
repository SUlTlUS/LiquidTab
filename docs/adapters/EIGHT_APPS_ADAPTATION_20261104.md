# 八应用模板接入（2026-11-04）

本次按用户提供的八个 APK/APKS 新增独立适配目录，共用现有 Sketch 27 / MeloX 模板。
保留原生导航顺序，未增加独立动作或播放条。构建只交付 `all` 合并包，保留原版本
`1.0.0` / versionCode `1`；没有安装或操作设备。

## 实现与证据

| 应用 / 目录 | 导航接入 | 静态证据 |
| --- | --- | --- |
| Bambu Handy / `bambu` | Compose 3–4 项，观察原生渲染选中参数，按当前语言解析标签 | [Bambu](BAMBU_ADAPTATION.md) |
| Epic Games / `epicgames` | Compose 2–5 项，原生动态列表、选中语义和点击 | [Steam / Epic](STEAM_EPIC_ADAPTATION_20261104.md) |
| Hpoi / `hpoi` | 原生 Material 菜单，沿用登录、重选和选中状态 | [Hpoi / 動畫瘋](HPOI_ANIGAMER_ADAPTATION.md) |
| Steam / `steam` | RN TAB 角色、选中状态与根视图触摸派发 | [Steam / Epic](STEAM_EPIC_ADAPTATION_20261104.md) |
| UU远程 / `uuremote` | Compose 3–4 项，观察原生渲染选中参数 | [UU远程](UUREMOTE_ADAPTATION.md) |
| X / `x` | Compose 原生虚拟节点，主页限定 | [X / 森空岛](X_SKLAND_ADAPTATION.md) |
| 動畫瘋 / `anigamer` | AHBottomNavigation，沿用登录拦截、重选和已提交索引 | [Hpoi / 動畫瘋](HPOI_ANIGAMER_ADAPTATION.md) |
| 森空岛 / `skland` | 已证实的 `bottomNavCompose` 容器，运行时虚拟节点识别 | [X / 森空岛](X_SKLAND_ADAPTATION.md) |

新目录均由 `tools/new-adapter.py` 模板生成，随后补入上述宿主实际能力。
Gradle 自动注册到合并包；当前包含 14 个真实包作用域，不含 generic 示例目标。
不使用宿主 versionName/versionCode 白名单。反射 Hook 检查完整方法签名及枚举，
缺少能力时退出相应接入。用户既有未提交修改保持原状。

## 共用虚拟导航桥

`VirtualNavigationAdapter` 通过原生 AccessibilityNodeProvider 获取当前可见节点、
点击动作、位置及标签；仅接受完整横向底栏与唯一真实选中项。
Bambu 和 UU 的原生代码没有发布 selected 语义，由应用独立观察 Hook 补足；
不会把最后点击位置当成成功切页。点击前重新核对节点 ID 和标签。

桥接以透明且触摸穿透的代理行进入现有玻璃宿主，截图剥离纯色面板，保留原生图标。
只在截图、节点与宿主均有效时裁剪原生导航矩形，不隐藏整个 Compose 根。
失败、禁用或退出页面会撤销裁剪；图像采集失败会隐藏玻璃并保留原生底栏。
背景变化、遮罩恢复与原生行更新使用既有宿主 pre-draw 回调。

## 验证边界

静态反编译、纯 JVM 策略测试、编译及签名包检查不等于真实设备验收。
本次没有安装 APK、启动宿主、登录或修改设备配置。

特别保留以下限制：森空岛业务 DEX 加固，尚未取得控制器行为证据；
所有虚拟导航都依赖实际运行时提供器和软件截图能力，能力不足时保留原界面。
原生单槽截图含文字时，虚拟导航的 iconOnly 模式仍可能保留该文字。
需要实机验证首次进入、系统返回、详情页/播放页隐藏、登录拦截、动态槽位、
主题变化和关闭模块后的恢复效果，不能把本次交付描述为八款应用均已验收。

## 最终构建核验

- `:app:testAllDebugUnitTest`：29 个套件，104 项测试，失败/错误/跳过均为 0。
- `test_adapter_structure.py` 与 `test_combined_build.py`：各 6 项，共 12 项通过。
- 工作区身份、注册表、作用域、跨适配边界和 59 个新适配相关文件的 UTF-8 检查通过。
- `:app:assembleAllDebug` 与 `:app:assembleAllRelease` 通过；Release 保留 R8、混淆及资源裁剪，lintVital 通过。
- `tools/build-signed-release.ps1 -Flavor all -Offline` 使用现有证书完成签名，apksigner、证书 SHA-256、zipalign 16 KiB 对齐、合并作用域、模板排除、MeloX 字体预算与 R8 mapping 检查全部通过。
- 使用本机已缓存的 Gradle 9.7.1（脚本 `-GradlePath` 指定）；仓库 wrapper 9.6.1 下载超时，未修改 wrapper 配置。

产物：`dist/signed-release-20261104-034554-331/LiquidTab-1.0.0-all-release.apk`，
6,872,077 字节（约 6.55 MiB）。同目录保留 `SHA256SUMS.txt`、`all-mapping.txt`、
`SUCCESS.txt`、`build-verification.log`、`tests-build.log` 和 `test-summary.json`。
没有构建分应用独立包，没有升级版本，没有安装或设备验收。
