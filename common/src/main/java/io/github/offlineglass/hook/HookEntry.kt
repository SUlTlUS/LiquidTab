package io.github.offlineglass.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.view.MotionEvent
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.hook.adapters.TargetAdapterRegistry
import io.github.offlineglass.rendering.ViewportGlassTouches
import io.github.offlineglass.rendering.ViewportGlassContent

class HookEntry : IXposedHookLoadPackage, de.robv.android.xposed.IXposedHookZygoteInit {
    override fun initZygote(startupParam: de.robv.android.xposed.IXposedHookZygoteInit.StartupParam) {
        MeloXModuleContext.startupApkPath = startupParam.modulePath
    }
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val spec = AppCatalog.forPackage(lpparam.packageName) ?: return
        if (lpparam.processName != lpparam.packageName &&
            spec.uiProcessSuffixes.none { lpparam.processName == "${lpparam.packageName}:$it" }
        ) return
        android.util.Log.i(
            "LiquidTabInject",
            "HOOK-ENTRY pkg=${lpparam.packageName} key=${spec.key}",
        )

        var initialized = false
        XposedBridge.hookAllMethods(Application::class.java, "attach", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (initialized) return
                val context = param.args.firstOrNull() as? Context ?: return
                initialized = true
                val config = HookConfigReader.readFresh(context, spec.packageName)
                android.util.Log.i("LiquidTabInject", "CONFIG pkg=${spec.packageName} enabled=${config.enabled}")
                if (!config.enabled) {
                    XposedBridge.log(
                        "[OfflineGlass] disabled ${spec.packageName}; no target hooks installed",
                    )
                    return
                }
                installEnabledHooks(lpparam, spec, config.pageHooks.bottomBar)
                android.util.Log.i("LiquidTabInject", "INSTALLED pkg=${spec.packageName}")
            }
        })
    }

    private fun installEnabledHooks(
        lpparam: XC_LoadPackage.LoadPackageParam,
        spec: io.github.offlineglass.targets.TargetSpec,
        navigationEnabled: Boolean,
    ) {
        runCatching {
            val adapter = TargetAdapterRegistry.forSpec(spec)
            ViewportGlassContent.enableHooks()
            TargetHooks.install(lpparam, spec, navigationEnabled)
            XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (spec.covers(activity.packageName)) {
                        AppMasterSwitchReceiver.ensureRegistered(activity, spec.packageName)
                        if (!navigationEnabled) return
                        if (adapter?.isBlockingOverlayActivity(activity) == true) {
                            GlassInstaller.setAdapterBlockingOverlayVisible(activity.packageName, true)
                        }
                        HookCoordinator.onActivityResumed(activity, spec)
                    }
                }
            })
            // Page glass still observes touch when the bottom bar is native.
            XposedBridge.hookAllMethods(Activity::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    ViewportGlassTouches.observe(activity.window.decorView, event)
                    if (navigationEnabled && adapter?.observeWindowTouches == true) {
                        GlassInstaller.notifyWindowTouch(activity, event)
                    }
                }
            })
            if (!navigationEnabled) return
            XposedBridge.hookAllMethods(Activity::class.java, "onStop", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (adapter?.isBlockingOverlayActivity(activity) == true) {
                        GlassInstaller.setAdapterBlockingOverlayVisible(activity.packageName, false)
                    }
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { activity ->
                        if (adapter?.isBlockingOverlayActivity(activity) == true) {
                            GlassInstaller.setAdapterBlockingOverlayVisible(activity.packageName, false)
                        }
                        HookCoordinator.onActivityDestroyed(activity)
                    }
                }
            })
            // Hook Activity.finish() — intercept back-from-video on the main
            // tab activity only, so sub-activities (post detail, etc.) can
            // finish normally.
            XposedBridge.hookAllMethods(Activity::class.java, "finish", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.isNotEmpty()) return
                    val activity = param.thisObject as? Activity ?: return
                    if (TargetAdapterRegistry.forPackage(activity.packageName)?.isBackPeekActivity(activity) == true) {
                        if (GlassInstaller.isAdapterBackPeekTabActive(activity)) {
                            HookCoordinator.onActivityBackPressed(activity)
                            param.setResult(null)
                        }
                    }
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "moveTaskToBack", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (TargetAdapterRegistry.forPackage(activity.packageName)?.isBackPeekActivity(activity) == true) {
                        if (GlassInstaller.isAdapterBackPeekTabActive(activity)) {
                            HookCoordinator.onActivityBackPressed(activity)
                            param.setResult(false)
                        }
                    }
                }
            })
            XposedBridge.log("[OfflineGlass] loaded ${spec.packageName} via ${spec.source}")
        }.onFailure {
            XposedBridge.log("[OfflineGlass] hook install failed for ${spec.packageName}: $it")
        }
    }

}
