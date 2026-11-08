# 性能与功耗优化（2026-11-04）

本次基于当前工作区源码消除重复工作，未更改版本号、材质参数或前台视频/手势刷新率。保留既有未提交修改。

## 修改

- `common/src/melox/java/io/github/offlineglass/hook/MeloXHostChrome.kt`：共享导航栏隐藏、面板不可用或窗口不可见时，暂停独立 Recomposer 的 composition frame clock，同时降至 CREATED 生命周期；重新可见后恢复。只在可见状态变化时切换。
- `adapters/netease/src/main/java/io/github/offlineglass/hook/adapters/netease/NeteaseMeloXHost.kt`：网易云独立 Compose 宿主 stop 时暂停帧时钟，sync 时恢复，配合原有媒体停止逻辑。
- `common/src/main/java/io/github/offlineglass/hook/GlassHostLayout.kt`：视图/祖先可见性变化时同步 Compose 宿主与倾斜监听；隐藏的原生渲染宿主不再保留倾斜传感器订阅。预绘制中浮动按钮调整由两次减为一次，原生栏重复抑制由两次减为一次，并使用重绑定后的当前源。保留页面处理前后的必要重绑定与早期抑制。
- `common/src/main/java/io/github/offlineglass/rendering/ProgressiveBackdropBlur.kt`：系统模糊设置改为在挂载及 ContentObserver 通知后读取，普通页面更新复用结果；主题/源不变时不再重复刷新系统效果。回退模糊仅在半径变化时创建 RenderEffect；同一视图并发挂载探测合并为一个任务。主题、源、设置变化与重新挂载仍会更新。
- `common/src/main/java/io/github/offlineglass/rendering/NativeGlassFusion.kt`：融合材质按尺寸、采样边距、密度、胶囊形状/按压/颜色、配置及主题缓存着色器绑定与 RenderEffect，释放时失效。同一次绘制只调用一次融合胶囊快照回调。背景 RenderNode 仍逐次记录，未缓存背景像素，滚动与视频内容继续实时采样。

## 验证与范围

- 合并版 Debug Kotlin 编译通过。
- 合并版 JVM 单元测试 128 项通过，0 失败、0 错误、0 跳过。这些既有测试覆盖配置、几何及适配策略，不等于 Android 生命周期或 GPU 渲染实测。
- 构建/适配工作区工具的 Python 单元测试 12 项通过。
- 修改前后逐文件检查 UTF-8、BOM 和既有非 ASCII 文本，未引入编码变化。
- 使用本机缓存的 Gradle 9.7.1 验证；未修改仓库 Wrapper 配置。
- 合并版 Release 构建及 lintVital 通过，保留 R8 优化、混淆与资源裁剪。历史签名证书 SHA-256 一致性、apksigner、zipalign 16 KiB 对齐、适配隔离及字体体积核验通过。

产物：`dist/signed-release-20261104-231736-617/LiquidTab-1.0.0-all-release.apk`（6,909,196 字节）。同目录保留 `SHA256SUMS.txt` 和 `all-mapping.txt`。

未安装到设备。尚未进行真机帧时间、CPU/GPU、功率或电池消耗对照测试，不能据此量化省电比例。设备回归重点为：隐藏/恢复导航栏、切换页面/主题、退后台/回前台、系统模糊开关，以及网易云融合胶囊拖动和视频背景实时更新。
