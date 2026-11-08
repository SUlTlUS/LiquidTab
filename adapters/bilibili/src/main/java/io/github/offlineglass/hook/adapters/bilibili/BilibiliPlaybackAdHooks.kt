package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.hook.HookConfigReader
import java.util.WeakHashMap

/** Hide the entire dedicated ad slot, including its layout space, independently of glass. */
internal object BilibiliPlaybackAdHooks {
    private val inflated = WeakHashMap<View, Boolean>()
    private val hidden = WeakHashMap<View, Visibility>()
    private val sessions = WeakHashMap<Activity, Session>()
    private class Visibility(var native: Int)
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        // Some builds inflate the slot without assigning an ID. Track only the
        // exact dedicated layouts and never treat inflate(attachToRoot=true)'s
        // return value (the parent) as the advertisement.
        val childCounts = WeakHashMap<XC_MethodHook.MethodHookParam, Int>()
        XposedBridge.hookAllMethods(LayoutInflater::class.java, "inflate", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val inflater = param.thisObject as? LayoutInflater ?: return
                if (!BilibiliApkContract.isTarget(inflater.context)) return
                val layout = param.args.firstOrNull() as? Int ?: return
                val name = runCatching { inflater.context.resources.getResourceEntryName(layout) }.getOrNull() ?: return
                if (!BilibiliPlaybackAdContract.isLayout(name)) return
                childCounts[param] = (param.args.getOrNull(1) as? ViewGroup)?.childCount ?: 0
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val before = childCounts.remove(param) ?: return
                if (param.getThrowable() != null) return
                val parent = param.args.getOrNull(1) as? ViewGroup
                val result = param.getResult() as? View ?: return
                if (result !== parent) inflated[result] = true
                else for (index in before until parent.childCount) {
                    inflated[parent.getChildAt(index)] = true
                }
            }
        })
        XposedBridge.hookAllMethods(View::class.java, "setVisibility", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val state = hidden[param.thisObject as? View ?: return] ?: return
                state.native = param.args.firstOrNull() as? Int ?: return
                param.args[0] = View.GONE
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity) || !BilibiliPlaybackAdContract.isActivity(activity.javaClass.name)) return
                sessions.getOrPut(activity) { Session(activity) }.start()
            }
        })
        for (method in listOf("onPause", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    sessions.remove(param.thisObject as? Activity ?: return)?.stop()
                }
            })
        }
    }

    private class Session(private val activity: Activity) : ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalLayoutListener {
        private val decor = activity.window.decorView
        private val candidates = WeakHashMap<View, Boolean>()
        private var config = HookConfigReader.read(activity, activity.packageName)
        private var subscription: AutoCloseable? = null
        private var observer: ViewTreeObserver? = null
        private var scan = true
        private var refreshAt = 0L
        private var stopped = false
        private var reported = false

        fun start() {
            if (observer != null) return
            observer = decor.viewTreeObserver.also {
                it.addOnPreDrawListener(this)
                it.addOnGlobalLayoutListener(this)
            }
            subscription = HookConfigReader.observe(activity, activity.packageName) {
                if (!stopped && config != it) { config = it; apply(); decor.invalidate() }
            }
            decor.invalidate()
        }

        override fun onGlobalLayout() { scan = true }

        override fun onPreDraw(): Boolean {
            if (stopped) return true
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (now >= refreshAt) {
                    refreshAt = now + 2_000L
                    BilibiliConfigSync.refresh(activity) {
                        if (!stopped && it != null && config != it) { config = it; apply(); decor.invalidate() }
                    }
                }
                if (scan) {
                    scan = false
                    val pending = ArrayDeque<View>()
                    pending.add(decor)
                    var visited = 0
                    while (pending.isNotEmpty() && visited++ < 4_000) {
                        val view = pending.removeLast()
                        val name = if (view.id == View.NO_ID) null else runCatching {
                            view.resources.getResourceEntryName(view.id)
                        }.getOrNull()
                        if (inflated[view] == true || name?.let(BilibiliPlaybackAdContract::isContainer) == true) {
                            candidates[view] = true
                            continue
                        }
                        if (view is ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
                    }
                    apply()
                }
                if (candidates.keys.any { !it.isAttachedToWindow }) apply()
            }.onFailure {
                stop()
                XposedBridge.log("[LiquidTab][PlaybackAd] native slot retained: $it")
            }
            return true
        }

        private fun apply() {
            candidates.keys.toList().forEach { view ->
                if (config.enabled && view.isAttachedToWindow && view.rootView === decor) {
                    if (hidden[view] == null) {
                        val native = view.visibility
                        view.visibility = View.GONE
                        hidden[view] = Visibility(native)
                        if (!reported) {
                            reported = true
                            XposedBridge.log("[LiquidTab][PlaybackAd] dedicated under-player slot hidden")
                        }
                    }
                } else restore(view)
            }
        }

        private fun restore(view: View) {
            val state = hidden.remove(view) ?: return
            view.visibility = state.native
        }

        fun stop() {
            stopped = true
            subscription?.close(); subscription = null
            observer?.takeIf { it.isAlive }?.let {
                it.removeOnPreDrawListener(this)
                it.removeOnGlobalLayoutListener(this)
            }
            observer = null
            candidates.keys.toList().forEach(::restore)
            candidates.clear()
        }
    }
}
