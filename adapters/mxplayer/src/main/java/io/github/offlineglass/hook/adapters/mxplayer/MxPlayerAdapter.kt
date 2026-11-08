package io.github.offlineglass.hook.adapters.mxplayer

import android.app.Activity
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.TargetHookSignal
import io.github.offlineglass.targets.TargetSpec
import java.util.WeakHashMap

/** The MX flavor owns a MeloX host; the shared View glass is not installed too. */
internal object MxPlayerAdapter : TargetAdapter {
    override val key = "mxplayer"
    override val meloX = io.github.offlineglass.hook.adapters.MeloXAdapterParameters(showDetachedButton = true)
    override val ownsNavigationFinding = true
    private val hosts = WeakHashMap<Activity, MxPlayerMeloXHost>()
    private val statuses = WeakHashMap<Activity, String>()
    private val retryAt = WeakHashMap<Activity, Long>()

    override fun beforeNavigationScan(activity: Activity) {
        if (activity.javaClass.name != MAIN_ACTIVITY) return
        if (SystemClock.uptimeMillis() < (retryAt[activity] ?: 0L)) return
        hosts[activity]?.let {
            if (it.sourceAttached) { it.sync(); return }
            hosts.remove(activity)
            it.dispose()
        }
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: return report(activity, "waiting: content")
        val navigation = AdapterNavigationSearch.findFirst(root) {
            MxPlayerNativeViews.name(it) == "online_bottom_layout" && it.isShown &&
                it.width > 0 && it.height > 0 && MxPlayerNativeViews.tabs(it).size in 2..7
        } ?: return report(activity, "waiting: native navigation")
        val ancestors = generateSequence(navigation.parent as? ViewGroup) { it.parent as? ViewGroup }.take(16).toList()
        val scene = ancestors.firstOrNull { MxPlayerNativeViews.name(it) == "toolbar_activity_layout" }
            ?: ancestors.firstOrNull { it !== root && it.width > root.width * .8f && it.height > root.height * .6f }
            ?: return report(activity, "waiting: native scene")
        val content = generateSequence(scene.parent as? ViewGroup) { it.parent as? ViewGroup }
            .firstOrNull { it is FrameLayout } as? FrameLayout
            ?: return report(activity, "waiting: overlay parent")
        runCatching { MxPlayerMeloXHost(activity, content, scene, navigation) }
            .onSuccess {
                hosts[activity] = it
                retryAt.remove(activity)
                report(activity, "host attached")
            }
            .onFailure {
                retryAt[activity] = SystemClock.uptimeMillis() + 1_500L
                report(activity, "install failed: ${android.util.Log.getStackTraceString(it)}")
            }
    }

    override fun hookSignals(): List<TargetHookSignal> = listOf(
        TargetHookSignal(MAIN_ACTIVITY, listOf("P7", "Q7")),
    )

    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? ViewGroup ?: return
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
                statuses.remove(param.thisObject as? Activity)
                retryAt.remove(param.thisObject as? Activity)
            }
        })
    }

    private const val MAIN_ACTIVITY = "com.mxtech.videoplayer.ad.ActivityWelcomeMX"

    private fun report(activity: Activity, status: String) {
        if (statuses.put(activity, status) != status) XposedBridge.log("[LiquidTab][MXMeloX] $status")
    }
}
