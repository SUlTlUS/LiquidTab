# 通用核心与独立应用适配

`common/` 是唯一的共享实现。每个 `adapters/<key>/` 只保存该应用的差异；
`app/` 负责把通用代码与一个适配编译为独立 APK。所有适配都使用同一份通用源码，
修改通用后重新构建，各 APK 就会包含修改。已安装的 APK 仍需升级才会生效。

```text
common/src/main/           配置、设置 UI、Xposed 生命周期、导航发现、玻璃渲染
common/src/melox/          Sketch 27 接入层、MeloX 宿主和资源上下文
common/src/meloxRelease/   MeloX 适配的 Release 资源裁剪规则
common/src/debug/          仅 Debug 的预览与调试入口
common/src/test/           通用单元测试
adapters/generic/          可构建的通用适配模板（示例目标 com.example.target）
adapters/<key>/
  adapter.properties      APK 包名、版本、目标包、适配类、可选依赖
  proguard-rules.pro      可选的应用专属混淆规则
  src/main/               注册表、TargetSpec、Hook、资源与 Xposed 作用域
  src/test/               只属于该应用的单元测试
app/build.gradle.kts      自动发现适配、组合源集、统一构建和依赖
```

采用 Gradle product flavors 源集隔离：每次编译只包含 `common + 指定适配`，
保持现有 `:app:assembleBilibiliDebug` 等任务和 APK 输出路径。
源码在同一次 Kotlin 编译中组合，保留 `internal` 接口，不为目录拆分扩大 API 可见范围。
适配之间不能引用彼此的实现；共享代码通过 `TargetAdapter`、`AppNavigationState` 和
`TargetSpec` 接收差异，不能导入具体应用的适配类。

全部适配默认依赖 `dev.liquidglass:liquidglass-ui:2.0.0` 并编译 `common/src/melox/java`，元数据 `melox=true` 用于产物隔离和体积核验。
组件库来自相邻 `liquidglass_sketch/dist/maven`，可用 `-PliquidGlassRepository=<仓库路径>` 覆盖；先在组件库执行 `packageLibrary`。
本仓库原 `melox-tabbar/` 和 `third_party/liquidglass-sketch-interaction/` 保留历史源码，但不再作为 Gradle 模块加入 APK，避免与新库的同名类重复。
`dependencies=` 是逗号分隔的 Maven 坐标，只加入该适配。各适配的包名、版本和专属依赖保持原值。
MeloX 宿主显式使用系统字体；Release 裁掉未使用的米兰字体，保留 SF 图标字体。
默认字体改为按需获取，避免顶层初始化把整份字体间接保留。原始字体仍留在库源码中。
自定义 `assets/xposed_init` 仍覆盖通用入口，例如 MX 的 `MxPlayerEntry`。

## 默认 Sketch 27 底栏

所有现有适配（包括 generic 模板）通过 `Sketch27TabBar` 使用组件库 `GlassTabBar`，固定 `GlassStandard.Ios27`，保留 MeloX 参数预设与原来的导航发现、原生索引、点击、选中态和页面可见性逻辑。
管理页的 Material / Miuix 两种外观也使用 `GlassTabBar` 及独立的 Sketch 背景采样层，系统字体、主题强调色和毛玻璃开关继续传入。
底栏轮廓、光照和运动由新库管理；旧的本地底栏几何/描边设置不覆盖 27 标准，也不再驱动管理页预览。配置数据仍保留供旧 View 表面使用。
MX 复用库已有的 `layout.showSearchButton`、`onSearchClick` 和 `searchEnabled`；额外透传播放图标、名称与显隐动画，不创建第二套独立键。
普通 View 宿主嵌入同一个 `MeloXHostChrome`，采样原宿主的背景；网易云和 MX 保留专用媒体桥接。
MeloX 管理胶囊尺寸、侧边距、底部间距和系统导航栏 inset，宿主不再叠加旧底栏阴影或重复留白。

适配器覆盖 `TargetAdapter.meloX: MeloXAdapterParameters`，无需增加设置页开关：

| 参数 | 含义 |
| --- | --- |
| `showDetachedButton` | 显示右侧独立动作；默认 false，需要真实原生动作 |
| `detachedButtonIndex` | 从主胶囊拆出的原生槽位；索引和隐藏/反序后的点击目标保持不变 |
| `showMiniPlayer` | 显示上方播放条；默认 false，同时需要真实媒体状态与内容 |

按钮默认保持原生顺序，包括发布、搜索和隐藏部分页面后的相对位置；只有明确指定的适配参数才拆分或重排。
哔哩哔哩、小黑盒、米游社的发布键留在原位置。网易云按用户明确指定，将搜索恢复为右侧独立按钮，并保留播放条。
MX 的独立播放键来自导航以外的原生动作，不改变主底栏顺序；TapTap 与 generic 默认仅主底栏。
关闭分离时，原来属于导航的槽位返回主胶囊；MX 的独立播放动作关闭时恢复原生按钮。
共用宿主的媒体状态和内容由 `hasMeloXMedia` / `MeloXMiniPlayer` 提供，未就绪时不占播放条空间。

强调色优先采用用户已设置的自定义色，否则取适配器强调色、原生当前选中项颜色，最后回退到该应用 `TargetSpec.defaultAccentColor`。
MeloX 的主标签、选中层和独立动作共享这个颜色，不默认套用 MeloX 的红色。
哔哩哔哩通过 `preserveMeloXNativeSlotContent` 保留完整原生槽位（含皮肤图标、文字、角标），
复用原适配器去掉背景条的导航快照与夜间文字处理。皮肤背景条通过 `panelDecoration` 单独绘制，
在可见胶囊及折射捕获层中都遵循 MeloX 的轮廓、按压变换和裁剪，不替换原生皮肤素材。
这些是源码行为与构建检查范围；实机视觉、页面切换与手势仍需设备验收。

## 全部适配合并构建

`all` 是额外构建项，身份由 `bundles/all/build.properties` 管理（包名 `io.github.liquidtab.all`）。
它自动包含所有非模板适配，包括哔哩哔哩、小黑盒、米游社、MX Player、网易云、TapTap，
以及 Bambu Handy、Epic Games、Hpoi、Steam、UU远程、X、動畫瘋和森空岛；
`generic` 标记 `template=true`，不把占位包名加入实际作用域。新增真实适配会自动加入合并构建。

`generateCombinedSources` 在 `app/build/generated/all/main` 生成源码/资源并集与唯一注册表，
不复制 `common`，不让各适配互相依赖。身份资源与两种 scope 由元数据统一生成；
冲突源码/资源直接报错，同名 Manifest 节点合并，冲突属性报错。
合并 APK 只声明一个 `HookEntry`；MX 的 APK 路径捕获原本就共享 `MeloXModuleContext`，不再并列启动 MX 入口。
依赖与 ProGuard 规则取全部成员的并集，配置 authority 使用合并包自己的 applicationId。

```powershell
./gradlew.bat :app:testAllDebugUnitTest
./tools/build-signed-release.ps1 -Flavor all
```

不传 `-Flavor` 的签名构建仅构建 `all`。独立包仅在明确指定 `-Flavor` 时构建。
`all` 的 APK 检查验证完整成员集合、真实包的作用域及占位适配缺席；独立包继续检查其他适配不被打入。
合并包使用独立设置空间，不自动迁移独立包设置；同一宿主只启用合并包或对应独立包之一，避免双重 Hook。

## 创建新适配

```powershell
python tools/new-adapter.py example --package org.example.app --name "示例应用"
./gradlew.bat :app:assembleExampleDebug
```

生成器从 `adapters/generic` 复制薄适配，不复制 `common`，同步填写包名、注册表和三处作用域。
Gradle 自动发现新目录，无需在共享注册表或构建文件中增加应用分支。
在 Android Studio 中需要重新同步 Gradle。

随后编辑新目录的 `TargetSpec.kt`，依据目标应用实际结构填写 Activity、资源 ID、类名提示及槽位数量。
普通 View 导航可以直接使用通用发现、原生点击与渲染；特殊结构在适配目录实现
`TargetAdapter` 所需的方法，并通过该目录的 `AppAdaptation` 注册。
复制模板只能建立构建入口，不能证明新应用已经适配成功。设备视觉与交互需单独验收。

Compose 等虚拟导航通过共用 `VirtualNavigationAdapter` 接入：各适配提供实际 Activity、
可选容器和标签证据，桥接读取原生虚拟节点的布局、点击与选中态，再交给既有玻璃宿主。
不对整个 Compose 根隐藏或设置透明；只在能力与截图检查通过后裁掉原生导航区域。
没有发布 selected 语义的应用，需要适配目录提供有来源依据的原生状态桥。
缺少能力时保留原生界面；静态接入、单元测试及 APK 核验不能代替实机验收。

## 修改边界与验证

全部适配按运行时能力启用，不设宿主版本号白名单或版本范围门槛。
已验证版本仅作证据记录；实际检查目标包、类/方法签名、资源和视图结构。
能力缺失时跳过对应功能并保留原生行为。版本仍可用于日志和缓存分隔，
Android SDK API 条件检查与模块自身的版本元数据保留。

保留的 View 底栏外阴影使用 `common` 中的 `BottomBarShadowSpec`，
参数来自历史 `LiquidBottomTabs` 的 `Shadow.Default`：
24dp 模糊、下移 4dp、黑色 alpha 0.10、图层 alpha 恒定为 1。
上述参数仅描述保留的 View 绘制路径；新的组件库底栏采用库自己的 27 材质层、高光及 MeloX 参数，不再使用本仓库旧的 `MeloXGyroscopeHighlight`。

高光描边宽度与柔化半径共用 `BottomBarHighlightSpec`：0.5dp / 0.25dp。
保留的 View 底栏使用 `MeloXStrokeRenderer`，按 MeloX 的 HighlightNode
规则进行像素向上取整、双倍笔宽、轮廓内裁剪及边缘模糊。
新底栏与管理页均通过库的 27 `surfaceLayerBlock` 绘制高光，不再套用旧 MeloX 的 `Highlight.Default` 覆盖。

保留的 View 光照使用 `BloomTiltTracker`；新组件底栏使用库自身光照。View 路径可见后立即开始采样，
先由加速度计提供启动姿态，首个有效旋转向量到达后交接并注销加速度计；
每次重新进入前台的首个有效样本强制刷新，首样本不沿用上一轮的平滑状态。
`LiquidTabTilt` 日志记录首样本、事件派发延迟及融合姿态就绪耗时，便于区分传感器启动与事件派发延迟。

- 单应用行为：修改对应 `adapters/<key>/`，运行该变体测试、构建和作用域检查。
- 共同材质、默认配置、宿主生命周期：修改 `common/`，构建并测试所有变体。
- 通用默认实现对继承它的适配生效；适配主动覆盖的能力仍遵循自己的实现。
- 新增共同能力时先在通用接口提供默认行为，再由有差异的适配选择覆盖。

```powershell
python tools/verify-adapter-workspaces.py
python tools/test_adapter_structure.py
./gradlew.bat :app:assembleDebug :app:testAdaptersDebug
python tools/verify-split-apks.py --aapt2 "$env:ANDROID_HOME/build-tools/37.0.0/aapt2.exe"
```

目录检查和 APK 检查均自动发现 `adapter.properties`，新适配无需修改检查工具名单。
APK 检查验证身份、配置 authority、权限、作用域、其他适配字节码隔离和 MeloX 依赖边界。
`generic` 也可独立构建，用于通用框架开发；其示例作用域不对应任何已验证的正式应用。
