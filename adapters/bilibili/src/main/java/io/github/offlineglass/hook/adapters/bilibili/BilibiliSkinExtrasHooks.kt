package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * Feeds the locally downloaded extra theme components back into Bilibili's own
 * renderers. `com.bilibili.lib.ui.garb.Garb` is a stable, unobfuscated
 * contract: its mine-page getters are consumed by HomeUserCenterFragment and
 * GarbBackgroundImageKt, which play `headMineBgAnimatorPath` with ijkplayer.
 * Hooking those getters avoids shipping a video / SVGA decoder in the module.
 */
internal object BilibiliSkinExtrasHooks {
    private const val GARB = "com.bilibili.lib.ui.garb.Garb"
    @Volatile private var appContext: Context? = null
    @Volatile private var skinReceiverRegistered = false
    private var installed = false

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        // Garb getters are called during the very first inflation, well before
        // any Activity reaches onPostResume. Resolve the context up front and
        // keep it cached so no getter has to wait for a lifecycle callback.
        context()
        ensureSkinReceiver()
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (BilibiliApkContract.isTarget(activity)) {
                    context()
                    ensureSkinReceiver()
                }
            }
        })
        val garb = runCatching { XposedHelpers.findClass(GARB, loader) }.getOrNull()
        if (garb == null) {
            BilibiliLog.i("Garb class missing; mine-page extras disabled")
        } else {
            hookMineVideo(garb)
            hookMineStatic(garb, "getHeadMineBgPath", squared = false)
            hookMineStatic(garb, "getHeadMineSquaredBgPath", squared = true)
            hookLoop(garb)
        }
        // Refresh and progress hooks must install even when Garb is unavailable.
        installRefreshAnimation(loader)
        installPlayerProgressIcon(loader)
        BilibiliMineLoopHooks.install(loader)
        BilibiliLog.i("extras hooks installed: garb=${garb != null}")
    }

    /**
     * Without a local clip, clear the animator path: HomeUserCenterFragment.eg()
     * returns early for an empty path, which is what makes the host draw its
     * static mine background. With no local skin at all we leave the value
     * untouched so an official dynamic theme keeps working.
     */
    private fun hookMineVideo(garb: Class<*>) {
        runCatching {
            XposedBridge.hookAllMethods(garb, "getHeadMineBgAnimatorPath", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = context() ?: return
                    val hasLocalSkin = BilibiliSkinLibrary.current(context) != null
                    val video = BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.MINE_VIDEO)
                    val resolved = BilibiliMineBackground.animatorPath(video, hasLocalSkin) ?: return
                    param.result = resolved
                }
            })
        }
    }

    private fun hookMineStatic(garb: Class<*>, method: String, squared: Boolean) {
        runCatching {
            XposedBridge.hookAllMethods(garb, method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = context() ?: return
                    val uri = BilibiliSkinExtrasStore.mineBackground(context, squared) ?: return
                    param.result = uri
                }
            })
        }
    }

    private fun hookLoop(garb: Class<*>) {
        runCatching {
            XposedBridge.hookAllMethods(garb, "isMineAnimateLoop", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = context() ?: return
                    if (!BilibiliSkinExtrasStore.currentHas(context, BilibiliThemeExtras.MINE_VIDEO)) return
                    param.result = BilibiliSkinExtrasStore.currentLoop(context)
                }
            })
        }
    }

    /**
     * Apply a new skin immediately: drop the TTL cache, rebuild the mine-page
     * header, make every mounted SwipeRefreshLayout re-read its load-equip
     * file, and repaint player seek bars that already have a stock thumb.
     */
    fun notifySkinChanged(context: Context) {
        BilibiliLog.i("skin changed: applying")
        BilibiliSkinExtrasStore.invalidateCurrent()
        runCatching {
            XposedHelpers.findClass(BilibiliThemeRefreshContract.GARB_BROADCAST, context.classLoader)
                .getDeclaredMethod("a").invoke(null)
        }.onFailure { BilibiliLog.i("GARB_CHANGE failed: $it") }
        // The official "skin applied" broadcast carries the serialized Garb.
        // Our getter hooks already put the local file:// paths into that JSON.
        runCatching {
            val garbClass = XposedHelpers.findClass(GARB, context.classLoader)
            val current = XposedHelpers.findClass(
                BilibiliThemeRefreshContract.GARB_MANAGER, context.classLoader)
                .getDeclaredMethod("getCurGarb").invoke(null) ?: return@runCatching
            XposedHelpers.findClass(BilibiliThemeRefreshContract.GARB_BROADCAST, context.classLoader)
                .getDeclaredMethod("i", garbClass,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
                .invoke(null, current, false, false, false)
        }.onFailure { BilibiliLog.i("GARB_DATA broadcast failed: $it") }
        runCatching {
            val action = BilibiliThemeRefreshContract.loadEquipAction(context.packageName)
            context.sendBroadcast(Intent(action).setPackage(context.packageName))
        }.onFailure { BilibiliLog.i("LOAD_EQUIP_CHANGE failed: $it") }
        // Cross-class-loader signal: the hook side owns the mounted View sets.
        runCatching {
            context.sendBroadcast(Intent(BilibiliThemeRefreshContract.INTERNAL_SKIN_ACTION)
                .setPackage(context.packageName))
        }.onFailure { BilibiliLog.i("internal skin signal failed: $it") }
        runCatching { BilibiliThemeRefreshHooks.refreshNow(context) }
            .onFailure { BilibiliLog.i("refresh rebuild failed: $it") }
        runCatching { BilibiliThemePlayIconHooks.refreshNow(context) }
            .onFailure { BilibiliLog.i("thumb rebuild failed: $it") }
        BilibiliLog.i("skin changed: current=" +
            "${BilibiliSkinLibrary.current(context)}, loading=" +
            "${BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.LOADING)}, video=" +
            "${BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.MINE_VIDEO)}, mineStatic=" +
            "${BilibiliSkinExtrasStore.mineBackground(context, squared = true)}, parts=" +
            "${BilibiliSkinPartsStore.state(context).size}/${BilibiliSkinParts.ORDER.size}")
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
                BilibiliThemeRefreshHooks.refreshNow(c)
                BilibiliThemePlayIconHooks.refreshNow(c)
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
            BilibiliLog.i("skin receiver registered")
        }
    }

    // Implemented by the two companion modules once their host contracts are resolved.
    private fun installRefreshAnimation(loader: ClassLoader) =
        BilibiliThemeRefreshHooks.install(loader, ::context)

    private fun installPlayerProgressIcon(loader: ClassLoader) =
        BilibiliThemePlayIconHooks.install(loader, ::context)
}
