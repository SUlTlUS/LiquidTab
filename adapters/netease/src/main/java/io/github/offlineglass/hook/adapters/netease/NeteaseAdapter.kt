package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.widget.FrameLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import java.util.WeakHashMap

/** The Compose renderer is separate from Bilibili's View/Canvas host. */
internal object NeteaseAdapter : TargetAdapter {
    override val key = "netease"
    override val meloX = io.github.offlineglass.hook.adapters.MeloXAdapterParameters(
        showDetachedButton = true, showMiniPlayer = true,
    )
    override val ownsNavigationFinding = true
    private val hosts = WeakHashMap<Activity, NeteaseMeloXHost>()
    private val touchDispatchers = HashSet<Class<*>>()

    override fun beforeNavigationScan(activity: Activity) {
        if (activity.javaClass.name != MAIN_ACTIVITY) return
        ensureLiveTouchObserver(activity)
        hosts[activity]?.let {
            if (it.sourceAttached) { it.sync(); return }
            hosts.remove(activity)
            it.dispose()
        }
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val navigation = findNavigationView(content) ?: return
        val bridge = NeteaseNavigationBridge.create(navigation) ?: return
        // Keep the renderer inside the drawer's main-content branch. DrawerLayout
        // then draws its scrim and panel above both the native page and MeloX.
        val drawerContent = generateSequence(navigation.parent as? ViewGroup) { it.parent as? ViewGroup }
            .firstOrNull { branch ->
                val parent = branch.parent as? ViewGroup
                branch is FrameLayout && generateSequence(parent?.javaClass as Class<*>?) { it.superclass }
                    .any { it.name == "androidx.drawerlayout.widget.DrawerLayout" || it.name == "com.netease.cloudmusic.ui.HackyDrawerLayout" }
            } ?: return
        runCatching { NeteaseMeloXHost(activity, drawerContent, navigation, bridge) }
            .onSuccess { hosts[activity] = it }
            .onFailure { XposedBridge.log("[LiquidTab][MeloX] install failed: $it") }
    }

    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        runCatching {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/view/View;")
        }
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                if (hosts.values.any { it.suppressesNativeTouch(view) }) param.setResult(false)
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onStop", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                hosts[param.thisObject as? Activity]?.stop()
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                hosts.remove(param.thisObject as? Activity)?.dispose()
            }
        })
    }

    /** Tinker installs a DelegateLastClassLoader after Application.attach. Resolve
     * from the live Activity, never the original load-package PathClassLoader.
     */
    private fun ensureLiveTouchObserver(activity: Activity) {
        runCatching {
            val dispatcher = activity.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java).declaringClass
            if (dispatcher in touchDispatchers) return
            val hooks = XposedBridge.hookAllMethods(dispatcher, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject as? Activity ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    hosts[owner]?.onWindowTouch(event)
                }
            })
            check(hooks.isNotEmpty()) { "No live dispatchTouchEvent method was hooked" }
            touchDispatchers += dispatcher
            XposedBridge.log("[LiquidTab][MeloX] live scroll observer=${dispatcher.name} classId=${System.identityHashCode(dispatcher)} loader=${dispatcher.classLoader?.javaClass?.name}")
        }.onFailure { XposedBridge.log("[LiquidTab][MeloX] live scroll hook unavailable: $it") }
    }

    private fun findNavigationView(view: View): ViewGroup? {
        if (generateSequence(view.javaClass as Class<*>?) { it.superclass }
                .any { it.name == "com.netease.cloudmusic.theme.ui.NavigationTabLayout" }) return view as? ViewGroup
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            findNavigationView(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private const val MAIN_ACTIVITY = "com.netease.cloudmusic.activity.MainActivity"
}
