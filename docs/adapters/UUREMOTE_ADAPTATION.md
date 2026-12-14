# UU 远程导航适配证据（2026-11-04）

输入是用户提供的 `UU远程.apk`，SHA-256：`6413dda915d673cf82a77f7ded9f39c140c23038f663b9c184c00120affd285c`。本文仅记录静态包检查，不表示设备验证通过。

REA 缺少 `REA_JADX_MCP_JAR` 配置，本次使用本机既有 JADX 1.5.5、aapt2 及临时 Androguard DEX 读取脚本。未修改宿主安装包。源码摘取在 `.tmp/new-uuremote/`。

## 手机主页与导航数量

`ComposeMainActivity` 通过 `ComposePageFragment` 承载 Compose。页面调用链为：

`ComposePageFragment` → `Cc.m` case 2 → `B1.a` case 15 → `A0.m` case 1 → `S8.a` 将 Home ordinal 7 映射到 case 4 → `e9.R0.Q0()`。

`R0.Q0()` 创建 `b9.Q3`，其 `z` 状态提供导航列表，`y` 状态提供当前原生选中项。`Q3.l()` 根据宿主 `isCloudPcEnable()` 返回：

- 启用云设备：Device、CloudPc、Assist、Mine，共四项。
- 未启用云设备：Device、Assist、Mine，共三项。

`e9.N2` 的实际 DEX 父类为 `java.lang.Enum`。`e9.R0.m()` 原生文字及图标映射为：

| 枚举名 | 原生文字 | 资源前缀 |
| --- | --- | --- |
| Device | 我的设备 | `ic_home_device_` |
| CloudPc | 云设备 | `ic_home_cloud_pc_` |
| Assist | 远程协助 | `ic_home_assist_` |
| Mine | 我的 | `ic_home_mine_` |

这些文字直接编译进 Compose 函数；仅搜索 Android `R.string` 引用会漏掉主导航。适配允许三/四项，但要求实际可访问节点包含我的设备、远程协助、我的，按原生节点的屏幕位置保持原顺序。

## 原生选中态与动作

`R0.n()` 遍历当前原生列表，并将 `tab == selectedTab` 作为 `R0.m()` 的第 3 个参数。这个布尔值选择原生图标和文字颜色。`R0.m()` 本身通过 `fd.z.E()` → `fd.z.M()` 添加普通点击 Modifier，没有把该布尔值写入 selected 语义。

直接读取 DEX 得到精确方法签名：

```text
Le9/R0;->m(LS0/p;Le9/N2;ZZZLYd/a;LF0/r;I)V
```

适配只在该静态 void 方法、全部参数类型、真实 Enum 父类及四个枚举名均匹配时安装观察 Hook。每次原生渲染回调成功且 `args[2] == true` 时，将 `args[1].name()` 映射为当前选中标签。它只补充共享虚拟导航桥缺失的唯一选中态，不调用或替换宿主的 Compose 函数。

点击继续派发实际可访问节点的 `ACTION_CLICK`，不按硬编码索引切页。虚拟导航桥仍须通过主页 Activity、原生节点标签、点击能力、位置、数量和唯一选中项检查；选中态 Hook 缺失且原生节点不提供选中态时保留原生底栏。主页之外不因缓存标签创建导航。

## 验证范围

源证据确认了页面链路、两种原生导航列表、四个标签和选中态参数；最终编译、合并包检查由本次主构建执行。尚未验证：实际 Compose 可访问节点暴露、截图/遮罩材质、云设备开关动态变化、导航点击、系统返回、应用重建和二级页退出时机。缓存选中标签仅用于该宿主进程，实际显示仍以当前可访问导航行成立为前提。
