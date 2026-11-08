# 哔哩哔哩播放页广告与独立页面开关

- 在应用详情的“页面 Hook”中增加“顶栏 Hook”和“播放页 Hook”，默认均开启，沿用既有表现。
- 顶栏开关覆盖首页、分区和动态页顶部效果；播放页开关覆盖标签、弹幕输入、传统与 CMP 评论输入、回复布局及返回顶部效果。关闭时使用原有恢复路径。
- 配置沿用应用独立设置、Provider/广播、LSPosed 首次读取和宿主私有快照链路。通用配置和 UI 只声明能力，哔哩哔哩适配在自身 TargetSpec 中开启入口。
- 视频下方广告按专用 `underplayer_container` 资源和 `bili_ad_under_player_container_view`、`bili_ad_videodetail_underplayer_banner` 布局识别，仅在原有播放详情与播放列表 Activity 生效。使用 GONE 收起占位，并阻止宿主重新显示已识别容器；应用总开关关闭或页面释放时恢复宿主最后请求的可见性。
- 广告隐藏独立于两个页面效果开关；关闭播放页效果后仍可隐藏广告。未增加宿主版本号限制，也不按文字或通用 `ad_container` 匹配。

资源依据为工作区已有的 `.tmp/bilibili-9.17-resources.txt` 转储。本次旧路径中的原始 APK 不存在，REA 未能打开，未将普通文件分析记为 REA 验证。新增测试覆盖开关默认值、独立组合往返、缺失配置继承及广告资源/页面的精确匹配边界。

合并版 Debug 构建与 133 项 JVM 测试通过。完整 `lintAllRelease` 未通过：既有 `VirtualNavigationAdapter.kt:215` 的 `AccessibilityNodeInfo.getChildId` 反射触发 `SoonBlockedPrivateApi`（target API 37）；本次新增和修改的文件没有 lint 错误，未更改无关导航实现或关闭 lint 规则。

合并版 Release（1.0.0，版本号保持不变）及 `lintVitalAllRelease` 通过，保留 R8 混淆优化与资源裁剪。`tools/build-signed-release.ps1` 完成历史证书一致性、apksigner、16 KiB 对齐、适配隔离与字体预算检查。交付目录：`dist/signed-release-20261106-112401-767/`，包含 `LiquidTab-1.0.0-all-release.apk`、`all-mapping.txt`、`SHA256SUMS.txt` 和 `SUCCESS.txt`。

未自动安装或操作设备。编译、单元测试和签名检查不能替代 LSPosed 下的实际验收。设备需检查：截图位置广告及空白收起、切换评论/简介和视频后不重新出现、两个开关各自恢复原生样式、底栏不受影响、关闭应用总开关后恢复宿主广告显示策略。
