# 動畫瘋底栏阴影与浮层避让（2026-11-06）

用户反馈：底栏上方多出横线，首页 VIP 按钮在向下滚动时下移，「所有動畫」的分类选项被玻璃底栏遮住一半。

## 证据与原因

- 现有本地 APK 的 `activity_animad.xml`：`bottom_bar_shadow` 与 `bottom_navigation` 位于同一 LinearLayout；AH 导航还设置了平台 elevation。原适配只处理独立阴影。
- `fab`（包含首页 VIP）、`selector_view`、`season_info_fab`、`acg_quiz_fab` 是外层 CoordinatorLayout 的底部浮层，原始底部间距为 72dp 或 144dp，再加系统 inset。
- `AHBottomNavigationBehavior.onNestedScroll()` 调用 `f()`，向下滚动会将目标 `translationY` 动画移动到控件自身高度。玻璃栏独立固定在屏幕底部，因此原浮层会移到玻璃栏后面。
- 宿主已混淆 CoordinatorLayout 的布局参数：行为存放在 Behavior 类型字段，设置行为的方法为单个 Behavior 参数、void 返回值。不能假设存在未混淆的 `getBehavior()` / `setBehavior()`。

证据来自 `.tmp/media-adaptation/anigamer-base.apk`、既有反编译布局及本次 `.tmp/anigamer-scroll-fix/` 下的 JADX 输出。REA Android provider 缺少 `REA_JADX_MCP_JAR`，使用本机已有 JADX 1.5.5。静态证据不代表真机验证。

## 修改

动画疯适配新增 `AnigamerBottomChrome`，在玻璃栏启用时隐藏独立阴影、清除导航及外壳 elevation/translationZ。按已确认的浮层资源 ID、行为类及实际字段/方法签名暂时解绑滚动行为，停止接管时已有的滚动动画。

使用玻璃宿主屏幕坐标、CoordinatorLayout 的实际底部、浮层实时原生 bottomMargin 计算统一向上位移，保留 12dp 间隔和次级按钮的原生堆叠间距。位移不逐帧累加，不修改原生 margin、点击、显隐或分类回调；布局参数替换时重新绑定。关闭、解绑或宿主移除时恢复保存的行为、位移及阴影属性。

## 验证与验收边界

合并版 Debug Kotlin 编译和 148 项 JVM 单元测试通过（失败、错误、跳过均为 0），包含新增的 5 项几何测试：底栏间距、按钮堆叠、系统 inset、尺寸/原生 margin 变化和重复更新。适配工作区边界检查、修改文件 UTF-8 无 BOM 和空白检查通过。使用本机缓存的 Gradle 9.7.1，未修改 Wrapper。

合并版 Release 构建与 lintVital 通过，保留 R8 优化、混淆和资源裁剪。历史证书 SHA-256 一致性、apksigner、zipalign 16 KiB 对齐、适配隔离与字体体积核验通过。产物为 `dist/signed-release-20261106-115953-458/LiquidTab-1.0.0-all-release.apk`，同目录保留 SHA-256 清单和 R8 mapping。

尚未安装到设备。仍需真机确认横线消失、首页 VIP 与分类按钮在上下滚动时保持完整可见，以及切页、旋转、登录/VIP 状态变化、关闭模块后的还原。
