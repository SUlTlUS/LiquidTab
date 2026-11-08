# 本项目修复及上游回退记录

> 连接中段后续修复以 [连续融合修复](NETEASE_FUSION_CONTINUOUS_20261104.md) 为准：局部连接叠加已改为完整联合材质，并修正窄连接中线的折射方向跳变。

用户明确要求撤回对 `liquidglass_sketch` 的修改，将修复放在 LiquidTab。

## 上游恢复

按本次修改前 SHA-256 恢复以下文件，未对上游执行整库重置：

| 文件 | 恢复后的 SHA-256 |
| --- | --- |
| `NativeGlassControlSurface.kt` | `8cf40338b3408f0add941b64f52eb8b8ee9544aed1ba5332dc916a72a1d0626e` |
| `NativeGlassControlSurfaceTest.kt` | `8a8bda1a722517302e5fd4eb0a53439ff02a883fc0529ef813d16b487e414199` |
| `Ios26FusionGroup.kt` | `d899ba35f1c0449167e07b71b641fa4e7ab7decd0a7ffebbf11de6c401d41697` |
| `SketchGooRefraction.kt` | `d03a235c5eeff5d50b3c57e2abe1962643672817101161390aee555805c4bb6b` |
| `sketch_goo_lens.agsl` | `d90822010ceec158268914622e31cf928a5b0a330a879542fa2106cb9a25095b` |

删除本轮新增的 `NativeFusionOptics.kt`、`NativeFusionBridgeTest.kt`、
`NativeFusionSamplingTest.kt` 及三份对应审计文件。恢复合并清单和既有原生桥审计中的对应条目。
原有 Popup、IME、示例图标等十个脏文件按操作前哈希核对保留。
操作前文件副本及撤回清单保存在本项目 `.tmp/upstream-rollback-20261104/`。

恢复后仅运行上游 `packageLibrary` 重建本地 Maven 2.0.1，未推送远端、运行上游测试或操作设备。
发布 AAR、源码包已检查：包含恢复后的源码和原始着色器，不含本轮新增的融合接口。

## LiquidTab 内实现

- `common/.../NativeControlLighting.kt` 与 `NativeControlGeometry.kt`：在消费者端绑定组件库已有的控制高光着色器。使用精确浮点边界和解析角曲线，长胶囊不经过径向轮廓采样；不要求上游新增重载。
- `common/.../NativeGlassFusion.kt` 与 `NativeFusionPolicy.kt`：原生 RenderNode 背景、折射、表面高光和连接遮罩；类型、分组及材质参数都归本项目所有。来源层不得为目标祖先，前景和点击仍由原生 View 持有。
- `common/src/main/assets/liquidtab/native_fusion_lens.agsl`：保留修复后的几何／带边距纹理坐标分离及 26/27 主体光学参数。由撤回前的本地修改版本移入本项目；移入时 SHA-256 为 `0d31153ba6b8c8c148c748005e7829130e3ccec5f6b79453328ab657d5f7c651`。
- `common/src/main/assets/liquidtab/native_fusion_feather.agsl`：基于组件库 `ios26_fusion_feather.agsl` 的本地连接遮罩，加入平滑联合轮廓裁切和 26 高光。异色主体保留各自颜色，连接处不额外混色。

角曲线公式及拟合数据来自组件库 `FlutterRSuperellipse.kt`，原始来源为 Flutter Engine 的 BSD-3-Clause RSuperellipse；许可证随包保留。高光资产仍使用未修改组件库中的 `flclash_control_highlight.agsl`。折射公式沿用已注明来源的 AndroidLiquidGlass／FlClash 实现。

网易云两侧按钮的尺寸和位置、中间文字实测宽度加左右各 12 dp 的布局保持不变；26/27 参数跟随顶部独立设置。已有配置持久化修复保留。

## 验证

- 用恢复后的 2.0.1 编译和构建 Debug，通过 126 项 JVM 回归测试。
- 源码哈希、十个无关脏文件、源码包与 AAR 内容核对通过；Release 依赖审计确认消费恢复后的三个组件包。
- 桌面 Skia 编译本地折射、连接遮罩及未修改的组件库高光着色器。12 组单胶囊光学一致性用例最大预乘 RGBA 通道差为 1，恒色用例为 0；连接遮罩覆盖和羽化检查通过。
- 最终交付 all 合并版签名 Release，保留 R8 与资源裁剪，完成签名、历史证书一致性、16 KiB zipalign 及适配包隔离检查。详细日志、哈希与 mapping 随产物保存。

未安装或重启设备。上述桌面检查与构建不能代替手机上的颜色、融合运动和交互验收。
