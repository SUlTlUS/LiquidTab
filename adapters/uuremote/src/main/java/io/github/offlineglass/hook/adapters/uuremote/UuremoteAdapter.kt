package io.github.offlineglass.hook.adapters.uuremote

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.adapters.VirtualNavigationAdapter
import io.github.offlineglass.hook.adapters.VirtualNavigationProfile
import io.github.offlineglass.targets.TargetSpec
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference

/** Native Compose actions and bounds; selected state comes from the native rendered tab. */
internal object UuremoteAdapter : VirtualNavigationAdapter(
    "uuremote",
    VirtualNavigationProfile(
        activityNames = setOf("com.remote.app.ui.activity.ComposeMainActivity"),
        labelTexts = setOf("我的设备", "云设备", "远程协助", "我的"),
        requiredLabelTexts = setOf("我的设备", "远程协助", "我的"),
        minSlots = 3,
        maxSlots = 4,
        resolveDescendantLabels = true,
        hardwareCapture = true,
    ),
) {
    private val labels = mapOf(
        "Device" to "我的设备", "CloudPc" to "云设备", "Assist" to "远程协助", "Mine" to "我的",
    )
    @Volatile private var selectedLabel: String? = null
    private var installed = false
    @Volatile private var readNativeSelection: (() -> String?)? = null
    private val reportedStatuses = HashSet<String>()

    @Synchronized
    override fun reportNavigationStatus(status: String) {
        if (reportedStatuses.size < 32 && reportedStatuses.add(status)) {
            XposedBridge.log("[LiquidTab][UU] $status")
        }
    }

    override fun selectedLabelFor(owner: View): String? {
        if (owner.context.packageName != "com.netease.uuremote") return null
        return runCatching { readNativeSelection?.invoke() }.getOrElse {
            reportNavigationStatus("presenter-selection-read-failed ${it.javaClass.simpleName}")
            null
        } ?: selectedLabel
    }

    @Synchronized
    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        if (installed || lpparam.packageName != spec.packageName) return
        runCatching {
            val loader = lpparam.classLoader
            val tabClass = Class.forName("e9.N2", false, loader)
            val names = tabClass.enumConstants?.mapNotNull { (it as? Enum<*>)?.name }?.toSet()
            check(tabClass.isEnum && names == labels.keys) { "Native tab enum capability missing" }
            val method = Class.forName("e9.R0", false, loader).getDeclaredMethod(
                "m",
                Class.forName("S0.p", false, loader), tabClass,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Class.forName("Yd.a", false, loader), Class.forName("F0.r", false, loader), Int::class.javaPrimitiveType,
            )
            check(Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE) {
                "Native tab render signature changed"
            }
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.throwable != null || param.args.getOrNull(2) != true) return
                    val tab = param.args.getOrNull(1) as? Enum<*> ?: return
                    selectedLabel = labels[tab.name]
                    reportNavigationStatus("native-selection-observed")
                }
            })
            installed = true
            reportNavigationStatus("native-selection-hook-installed")
            // The presenter owns committed state even when ART bypasses a composable hook.
            runCatching {
                val presenter = Class.forName("b9.Q3", false, loader)
                val field = presenter.getDeclaredField("y").apply { isAccessible = true }
                val stateClass = Class.forName("se.Z", false, loader)
                val getValue = stateClass.getMethod("getValue")
                val observer = object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.throwable != null) return
                        val state = field.get(param.thisObject) ?: return
                        if (!stateClass.isInstance(state)) return
                        val reference = WeakReference(state)
                        readNativeSelection = {
                            val current = reference.get()?.let { getValue.invoke(it) }
                            if (!tabClass.isInstance(current)) null else labels[(current as Enum<*>).name]
                        }
                        reportNavigationStatus("presenter-selection-observed")
                    }
                }
                XposedBridge.hookMethod(presenter.getDeclaredConstructor(), observer)
                XposedBridge.hookMethod(presenter.getDeclaredMethod("o", tabClass), observer)
                reportNavigationStatus("presenter-selection-hook-installed")
            }.onFailure {
                reportNavigationStatus("presenter-selection-unavailable ${it.javaClass.simpleName}")
            }
        }.onFailure {
            selectedLabel = null
            XposedBridge.log("[LiquidTab][UU] native selected-state capability unavailable: ${it.javaClass.simpleName}: ${it.message}")
        }
    }
}
