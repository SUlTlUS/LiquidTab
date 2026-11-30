package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/** Installs local skin adapters and receives committed selections from the theme page. */
internal object BilibiliSkinExtrasHooks {
    @Volatile private var appContext: Context? = null
    @Volatile private var skinReceiverRegistered = false
    private var installed = false

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        // Start loading before first inflation if the host application is available.
        runCatching { BilibiliNativeSkinHooks.install(loader, ::context) }
            .onFailure { BilibiliLog.i("native skin hooks: $it") }
        runCatching {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            XposedBridge.hookMethod(attach, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val app = param.thisObject as? Application ?: return
                    if (!BilibiliApkContract.isTarget(app)) return
                    appContext = app
                    ensureSkinReceiver()
                }
            })
        }.onFailure { BilibiliLog.i("skin application attach unavailable: $it") }
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (BilibiliApkContract.isTarget(activity)) {
                    if (appContext == null) appContext = activity.application
                    ensureSkinReceiver()
                }
            }
        })
        // Refresh and progress hooks must install even when Garb is unavailable.
        installRefreshAnimation(loader)
        installPlayerProgressIcon(loader)
        BilibiliMineLoopHooks.install(loader)
        ensureSkinReceiver()
        BilibiliLog.i("extras hooks installed")
    }

    /** Refresh the native skin consumers after the local selection is committed. */
    fun notifySkinChanged(context: Context) {
        // Cross-class-loader signal: the hook side owns the mounted View sets.
        runCatching {
            context.sendBroadcast(Intent(BilibiliThemeRefreshContract.INTERNAL_SKIN_ACTION)
                .setPackage(context.packageName))
        }.onFailure { BilibiliLog.i("internal skin signal failed: $it") }
    }

    private fun context(): Context? {
        appContext?.let { return it }
        val current = runCatching {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication").invoke(null) as? Context
        }.getOrNull() ?: return null
        val resolved = (current.applicationContext ?: current)
            .takeIf(BilibiliApkContract::isTarget)
        if (resolved != null) appContext = resolved
        return resolved
    }

    /**
     * The theme page may run under a different class loader than the hooks, so
     * a direct object call from notifySkinChanged() can land on an empty set of
     * mounted Views. A module-internal broadcast always reaches the hook side.
     */
    @Synchronized
    private fun ensureSkinReceiver() {
        if (skinReceiverRegistered) return
        val ctx = context() ?: return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                reload(c, notifyEquip = true)
            }
        }
        val filter = IntentFilter(BilibiliThemeRefreshContract.INTERNAL_SKIN_ACTION)
        val modern = runCatching {
            Context::class.java.getMethod("registerReceiver",
                BroadcastReceiver::class.java, IntentFilter::class.java, Int::class.javaPrimitiveType)
                .invoke(ctx, receiver, filter, 4)   // Context.RECEIVER_NOT_EXPORTED
        }
        val ok = if (modern.isSuccess) true else runCatching {
            Context::class.java.getMethod("registerReceiver",
                BroadcastReceiver::class.java, IntentFilter::class.java)
                .invoke(ctx, receiver, filter)
        }.onFailure {
            BilibiliLog.i("skin receiver unavailable: $it")
        }.isSuccess
        if (ok) {
            skinReceiverRegistered = true
            reload(ctx, notifyEquip = false)
            BilibiliLog.i("skin receiver registered")
        }
    }

    private fun reload(context: Context, notifyEquip: Boolean) {
        BilibiliNativeSkinHooks.reload(context) {
            if (notifyEquip) runCatching {
                val action = BilibiliThemeRefreshContract.loadEquipAction(context.packageName)
                context.sendBroadcast(Intent(action).setPackage(context.packageName))
            }.onFailure { BilibiliLog.i("LOAD_EQUIP_CHANGE failed: $it") }
            BilibiliThemeRefreshHooks.refreshNow()
            BilibiliThemePlayIconHooks.refreshNow(context)
            BilibiliMineLoopHooks.refreshNow()
        }
    }

    // Implemented by the two companion modules once their host contracts are resolved.
    private fun installRefreshAnimation(loader: ClassLoader) =
        BilibiliThemeRefreshHooks.install(loader)

    private fun installPlayerProgressIcon(loader: ClassLoader) =
        BilibiliThemePlayIconHooks.install(loader, ::context)
}
