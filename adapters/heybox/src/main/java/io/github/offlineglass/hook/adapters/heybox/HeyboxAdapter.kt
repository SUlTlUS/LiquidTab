package io.github.offlineglass.hook.adapters.heybox

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import com.better.heybox.App
import com.better.heybox.HeyboxPrefs
import com.better.heybox.MainModule
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Native binding and page policies feed the shared MeloX host. */
internal object HeyboxAdapter : TargetAdapter {
    override val key = "heybox"
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val managesNativeTabVisibility = true
    override val preserveNativeParentBackground = true
    override val hasPerFrameScene = true
    override val skipNavigationSnapshot = true
    override val navigationBehindIndicator = true
    // Route the live native artwork through the same press/drag optical pass
    // used by Bilibili so the capsule magnification reaches these custom-drawn slots.
    override val drawsNavigationInOptics = true
    override val actionOnlyIndices = setOf(HeyboxSlots.PUBLISH)
    private val chrome = WeakHashMap<ViewGroup, HeyboxNativeChrome>()
    private var latestBinding = WeakReference<HeyboxNativeViews.Binding>(null)

    override fun normalizeConfig(config: GlassConfig): GlassConfig {
        val binding = latestBinding.get() ?: return config
        var mask = config.hiddenMask
        for (slot in 0 until HeyboxSlots.COUNT) {
            val control = binding.control(slot)
            if (control == null || control.visibility != View.VISIBLE || !control.isEnabled ||
                (slot == HeyboxSlots.PUBLISH && (!config.showPostButton || HeyboxPrefs.getBoolean(App.KEY_HIDE_ADD, false)))) {
                mask = mask or (1 shl slot)
            }
        }
        return config.copy(hiddenMask = mask)
    }

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val scene = HeyboxNativeViews.find(root, "vg_main_root") as? ViewGroup ?: return null
        val row = HeyboxNativeViews.find(scene, "rg_main") as? ViewGroup ?: return null
        val binding = HeyboxNativeViews.bind(row)?.takeIf { it.ready() } ?: return null
        if (row.parent !== scene || HeyboxNativeViews.find(scene, "fl_container")?.parent !== scene ||
            binding.selectedSlot() == null) return null
        originalChrome(binding, scene)
        return NavigationCandidate(row, HeyboxSlots.COUNT, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean = HeyboxNativeViews.bind(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? =
        HeyboxSlots.COUNT.takeIf { HeyboxNativeViews.bind(group) != null }
    override fun createNavigationState(context: Context) = HeyboxNavigationState()
    fun originalChrome(binding: HeyboxNativeViews.Binding, scene: ViewGroup): HeyboxNativeChrome {
        val original = chrome.getOrPut(binding.row) { HeyboxNativeChrome(binding, scene) }
        // Use the binding retained by the chrome owner, including rediscovery of
        // the same row; a fresh temporary binding could otherwise be collected.
        latestBinding = WeakReference(original.binding)
        return original
    }
    fun release(row: ViewGroup) {
        chrome.remove(row)
        if (latestBinding.get()?.row === row) latestBinding.clear()
    }

    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!com.better.heybox.liquidglass.LiquidGlassInstaller.isGlassBarActive()) return
                // This callback runs for every nested group in a gesture. Only
                // compare the already-bound controls; never search the view tree here.
                val binding = latestBinding.get() ?: return
                if (param.thisObject === binding.post || param.thisObject === binding.tips || param.thisObject === binding.row) {
                    param.setResult(false)
                }
            }
        })
        val context = runCatching {
            Class.forName("android.app.ActivityThread", false, lpparam.classLoader)
                .getMethod("currentApplication").invoke(null) as? Context
        }.getOrNull()
        if (context != null) MainModule.install(context, lpparam.classLoader)
        else XposedBridge.hookAllMethods(Application::class.java, "onCreate", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val app = param.thisObject as? Context ?: return
                if (app.packageName == spec.packageName) MainModule.install(app, lpparam.classLoader)
            }
        })
    }
}
