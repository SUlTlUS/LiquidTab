package io.github.offlineglass.hook.adapters.bambu

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.adapters.VirtualNavigationAdapter
import io.github.offlineglass.hook.adapters.VirtualNavigationProfile
import io.github.offlineglass.targets.TargetSpec
import java.lang.reflect.Modifier

/** Compose owns current tab order; RN's legacy tab indices are deliberately unused. */
internal object BambuAdapter : VirtualNavigationAdapter("bambu", VirtualNavigationProfile(
    activityNames = setOf("com.bambulab.bambulab.MainActivity"),
    labelResourceNames = setOf("models", "device", "store", "mine"),
    requiredLabelResourceNames = setOf("models", "device", "mine"),
    minSlots = 3,
    maxSlots = 4,
)) {
    private val labelResources = mapOf(
        "MODELS" to "models", "DEVICES" to "device", "MALL" to "store", "MINE" to "mine",
    )
    @Volatile private var selectedResource: String? = null
    private var installed = false

    override fun selectedLabelFor(owner: View): String? {
        if (owner.context.packageName != "com.bambulab.creator") return null
        val name = selectedResource ?: return null
        val id = owner.resources.getIdentifier(name, "string", owner.context.packageName)
        return if (id == 0) null else runCatching { owner.resources.getString(id) }.getOrNull()
    }

    @Synchronized
    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        if (installed || lpparam.packageName != spec.packageName) return
        runCatching {
            val loader = lpparam.classLoader
            // These are raw DEX names; JADX's synthetic "defpackage" is not a runtime package.
            val tabClass = Class.forName("iy0", false, loader)
            val names = tabClass.enumConstants?.mapNotNull { (it as? Enum<*>)?.name }?.toSet()
            check(tabClass.isEnum && names == labelResources.keys) { "Native tab enum capability missing" }
            val method = Class.forName("a41", false, loader).getDeclaredMethod(
                "j", tabClass, Boolean::class.javaPrimitiveType,
                Class.forName("nod", false, loader), Class.forName("o07", false, loader),
                Int::class.javaPrimitiveType,
            )
            check(Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE) {
                "Native tab render signature changed"
            }
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.throwable != null || param.args.getOrNull(1) != true) return
                    val tab = param.args.getOrNull(0) as? Enum<*> ?: return
                    selectedResource = labelResources[tab.name]
                }
            })
            installed = true
        }.onFailure {
            selectedResource = null
            XposedBridge.log("[LiquidTab][Bambu] native selected-state capability unavailable: ${it.javaClass.simpleName}")
        }
    }
}
