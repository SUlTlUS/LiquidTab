# LiquidTab 项目规范

## 目录结构与各文件夹职责

| 路径 | 职责与内容约束 | 是否纳入 Git |
| --- | --- | --- |
| `common/` | 唯一的通用实现：`src/main`（核心 Hook、渲染桥接、配置、UI）、`src/melox` & `src/meloxRelease`（MeloX 宿主集成与资源）、`src/debug`（调试清单）、`src/test`（通用单元测试）。禁止引用或导入任何具体 `adapters.<key>`。 | 是 |
| `adapters/<key>/` | 各目标应用的独立工作区，包含 `adapter.properties`、源码、资源、清单、Xposed 作用域、可选 `proguard-rules.pro` 与单测。严禁跨适配互相引用。 | 是 |
| `adapters/generic/` | 新适配的唯一模板目录，供 `tools/new-adapter.py` 复制生成；`template=true`，不打入 `all` 合并包。 | 是 |
| `bundles/all/` | `all` 合并版构建元数据（`build.properties`）与合并版专属测试。 | 是 |
| `app/` | Gradle 统一打包模块：自动发现 `adapters/` 并生成 `all` 组合源码与各独立 flavor；禁止在此手写或保留业务源码。 | 是（`build/` 除外） |
| `xposed-stubs/` | 编译期使用的 Xposed API 最小桩声明（`compileOnly`），不打包进 APK。 | 是（`build/` 除外） |
| `tools/` | 构建、签名、结构/隔离校验、APK 验收脚本及历史独立工具归档（`cainiao-standalone/`、`mxplayer-standalone/`）。 | 是 |
| `docs/` | 项目文档总目录；根目录仅保留交接索引 `AI_HANDOFF.md` 与 `melox-import.json` 溯源清单。 | 是 |
| `docs/architecture/` | 架构、组件库、底栏/顶栏材质规范及整体发布说明。 | 是 |
| `docs/adapters/` | 各目标应用的适配方案、版本兼容分析与实机验收清单。 | 是 |
| `docs/records/` | 历史功耗优化、修复记录、交接快照（如 `AI_HANDOFF_2_1_92.md`、`RELEASE_2_1_92.md`）。 | 是 |
| `design/` | 模块图标源图与底层交互/模糊设计规范。 | 是 |
| `third_party/` | 第三方源码摘录、本地改进说明及许可证/溯源记录（如 `BetterHeybox`、`liquidglass-sketch-interaction`）。 | 是 |
| `melox-tabbar/` | 历史本地 MeloX TabBar 组件源码及许可证留档（当前构建改用 `dev.liquidglass:liquidglass-ui`）。 | 是（`build/` 除外） |
| `licenses/` | 仓库引用的开源协议文本（如 `Apache-2.0.txt`）；根目录保留 `LICENSE`、`NOTICE.md`、`THIRD_PARTY_ASSETS.md`、`README.md`。 | 是 |
| `gradle/` | Gradle Wrapper 配置与版本锁定文件。 | 是 |
| `dist/` | **正式签名交付产物目录**（由 `tools/build-signed-release.ps1` 生成，禁止提交进 Git）。 | 否 |
| `.tmp/` | **本地临时文件唯一存放处**（按 `captures/`、`decompile/`、`examples/` 等分类存放，禁止散落到仓库根目录）。 | 否 |

## 产物与临时文件规范

- **正式交付产物（`dist/`）**：每次签名 Release 构建输出到独立目录 `dist/signed-release-<时间>/`，必须同时保留已签名 APK、`*.idsig`、`SHA256SUMS.txt`、`SUCCESS.txt` 与对应 `<flavor>-mapping.txt`（R8 mapping），禁止覆盖历史产物。
- **中间编译产物（`**/build/`）**：Gradle 编译输出、未签名 APK、单测报告与 `app/build/generated/all/` 合并源码均归属各自模块 `build/`，不得复制到仓库根目录或源码目录。
- **调试与逆向临时文件（`.tmp/`）**：设备截图/录屏/视图树导出放在 `.tmp/captures/`，APK/DEX 反编译产物放在 `.tmp/decompile/`，测试皮肤/脚本示例放在 `.tmp/examples/`。**严禁**在仓库根目录新建 `out/`、`device-*.png/.mp4/.xml`、`examples/`、`analysis/` 等散落文件或目录。
- **文档归档（`docs/`）**：新增架构/组件规范放入 `docs/architecture/`，应用适配方案放入 `docs/adapters/`，问题修复/功耗优化/版本快照放入 `docs/records/`；`docs/` 根目录除 `AI_HANDOFF.md` 与 `melox-import.json` 外不得平铺新增文档，仓库根目录不再放置交接/发布笔记。

## 构建与交付

- 用户要求“构建”“重新构建”“打包”时，默认构建并交付**已签名的 Release APK**；只有用户明确要求 Debug 时才交付 Debug。
- Release 必须保留 R8 优化、混淆和资源裁剪。不得为了可安装而用未裁剪的 Debug 包替代 Release。
- 签名沿用用户现有证书，保持与历史安装包一致。当前本机历史包使用 Android Debug 证书签署 Release；这不改变 Release 构建类型。不得自行生成或更换证书。
- 私钥和签名口令不得写入仓库、日志或交接文档。自定义证书使用本机配置或环境变量提供。
- 签名后必须通过 apksigner 验证、证书 SHA-256 一致性检查、zipalign 16 KiB 对齐检查及适配包隔离检查。
- 产物放入 `dist/signed-release-<时间>/`，保留 SHA-256 清单及 R8 mapping，避免覆盖历史产物。交付时提供已签名 APK 链接，说明构建、验证与设备验收的实际范围。
- 优先使用 `tools/build-signed-release.ps1`，默认只构建 `all` 合并版，包括通用代码变化和常规重新构建。分应用独立包（含 generic）仅在用户明确指定时构建，用 `-Flavor` 选择；只有用户明确要求全部独立包时才覆盖所有适配。不得因通用代码变化自动构建分应用包。
- `-SkipBuild` 只用于签署和核验现有 Release，不能将其描述为重新构建。保持原版本号，除非用户另行要求升级版本。
- 本规范是每次构建的交付要求，不是每日计划；不得据此创建定时任务。

## 结构、适配与工作区规范

- 所有适配按运行时类、方法签名、资源和视图结构检测能力，不得用宿主应用的 versionName/versionCode 白名单或范围阻止适配或单项功能。版本号可用于日志、已验证版本说明和缓存分隔；Android 系统 API 条件判断仍需保留。
- `common/` 保留唯一的通用实现；各应用差异、资源、注册表、依赖和测试放在对应 `adapters/<key>/`，不得互相引用。
- 修改 Android Kotlin、Gradle 或 XML 时遵循 UTF-8 安全编辑流程，优先小范围 apply_patch。
- 保留工作区既有的未提交修改；禁止为构建重置源码、清理用户数据或自动安装到设备。
