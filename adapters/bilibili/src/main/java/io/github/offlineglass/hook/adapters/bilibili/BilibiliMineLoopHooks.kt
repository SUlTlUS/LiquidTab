package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * Configures Bilibili's host IjkMediaPlayer for local silent mine-page video
 * clips so playback stays at steady frame pacing, immediately switches source
 * when the user applies a different theme, and never flashes a stale previous
 * theme clip on later tab switches.
 */
internal object BilibiliMineLoopHooks {
    private class PlayerState {
        @Volatile var isPreview: Boolean = false
        @Volatile var tracked: Boolean = false
        @Volatile var forceLoop: Boolean = true
        @Volatile var source: String? = null
        @Volatile var pendingSource: String? = null
        @Volatile var surface: WeakReference<Surface>? = null
        @Volatile var display: WeakReference<SurfaceHolder>? = null
        @Volatile var preparedListener: Any? = null
        @Volatile var videoSizeListener: Any? = null
        @Volatile var completionListener: Any? = null
        @Volatile var errorListener: Any? = null
    }

    private var installed = false
    private var contextLookup: () -> Context? = { null }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val applyingOptions = ThreadLocal.withInitial { false }
    private val playerStates: MutableMap<Any, PlayerState> =
        Collections.synchronizedMap(WeakHashMap())

    fun install(loader: ClassLoader, contextProvider: () -> Context? = { null }) {
        contextLookup = contextProvider
        if (installed) return
        val player = runCatching {
            XposedHelpers.findClass(BilibiliMineLoopContract.IJK_PLAYER, loader)
        }.getOrNull() ?: run {
            BilibiliLog.i("mine loop: IjkMediaPlayer missing")
            return
        }
        runCatching {
            XposedBridge.hookAllMethods(player, "setSurface", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = stateFor(instance)
                    val surface = param.args.firstOrNull() as? Surface
                    state.surface = surface?.let(::WeakReference)
                    if (surface != null && surface.isValid) {
                        reloadPendingIfReady(instance, state)
                    }
                }
            })
            XposedBridge.hookAllMethods(player, "setDisplay", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = stateFor(instance)
                    val holder = param.args.firstOrNull() as? SurfaceHolder
                    state.display = holder?.let(::WeakReference)
                    if (holder?.surface?.isValid == true) {
                        reloadPendingIfReady(instance, state)
                    }
                }
            })
            hookListener(player, "setOnPreparedListener") { state, listener -> state.preparedListener = listener }
            hookListener(player, "setOnVideoSizeChangedListener") { state, listener -> state.videoSizeListener = listener }
            hookListener(player, "setOnCompletionListener") { state, listener -> state.completionListener = listener }
            hookListener(player, "setOnErrorListener") { state, listener -> state.errorListener = listener }

            XposedBridge.hookAllMethods(player, "setDataSource", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = playerStates[instance]
                    if (state?.isPreview == true) return
                    val source = dataSourceOf(param.args) ?: return
                    if (!BilibiliMineLoopContract.isMineVideoSource(source)) return
                    val currentUri = currentMineVideoUri(contextLookup()) ?: return
                    if (BilibiliMineLoopContract.isStaleMineSource(source, currentUri)) {
                        replaceDataSourceArg(param.args, currentUri)
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = stateFor(instance)
                    if (state.isPreview) {
                        applySteadyOptions(instance, forceLoop = false, includeLoop = false)
                        return
                    }
                    val source = dataSourceOf(param.args)
                    if (!BilibiliMineLoopContract.isMineVideoSource(source)) {
                        state.tracked = false
                        state.source = null
                        state.pendingSource = null
                        return
                    }
                    state.tracked = true
                    state.source = source
                    state.pendingSource = null
                    state.forceLoop = shouldForceLoop(source, contextLookup())
                    applySteadyOptions(instance, state.forceLoop, includeLoop = true)
                }
            })
            XposedBridge.hookAllMethods(player, "setOption", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val category = param.args.getOrNull(0) as? Int ?: return
                    val name = param.args.getOrNull(1) as? String ?: return
                    if (category == BilibiliMineLoopContract.OPT_CATEGORY_PLAYER &&
                        name == BilibiliMineLoopContract.PREVIEW_TAG_OPTION
                    ) {
                        val state = stateFor(instance)
                        state.isPreview = true
                        state.tracked = false
                        param.result = null
                        return
                    }
                    val state = playerStates[instance]?.takeIf { it.tracked } ?: return
                    val replacement = BilibiliMineLoopContract.overridePlayerOption(
                        category = category,
                        name = name,
                        forceLoop = state.forceLoop,
                    ) ?: return
                    if (param.args.getOrNull(2) is Long) {
                        param.args[2] = replacement
                    }
                }
            })
            XposedBridge.hookAllMethods(player, "setLooping", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = playerStates[instance]?.takeIf { it.tracked } ?: return
                    if (state.forceLoop && param.args.firstOrNull() == false) {
                        param.args[0] = true
                    }
                }
            })
            val reassertBeforePrepare = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = playerStates[instance] ?: return
                    if (state.isPreview) {
                        applySteadyOptions(instance, forceLoop = false, includeLoop = false)
                        return
                    }
                    if (!state.tracked) return
                    applySteadyOptions(instance, state.forceLoop, includeLoop = true)
                }
            }
            XposedBridge.hookAllMethods(player, "prepareAsync", reassertBeforePrepare)
            XposedBridge.hookAllMethods(player, "prepare", reassertBeforePrepare)
            XposedBridge.hookAllMethods(player, "start", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    val state = playerStates[instance] ?: return
                    if (state.isPreview || !state.tracked) return
                    val context = contextLookup()
                    val currentUri = currentMineVideoUri(context)
                    if (state.pendingSource != null) {
                        param.result = null
                        reloadPendingIfReady(instance, state)
                        return
                    }
                    if (BilibiliMineLoopContract.isStaleMineSource(state.source, currentUri)) {
                        param.result = null
                        if (currentUri == null) {
                            stopStalePlayer(instance, state)
                        } else {
                            val loop = context?.let(BilibiliSkinExtrasStore::currentLoop) ?: state.forceLoop
                            switchPlayerSource(instance, state, currentUri, loop)
                        }
                    }
                }
            })
        }.onFailure {
            BilibiliLog.i("mine loop hook unavailable: $it")
            return
        }
        installed = true
        BilibiliLog.i("mine loop hooks installed")
    }

    fun refreshNow(context: Context) {
        val runRefresh = {
            val currentUri = currentMineVideoUri(context)
            val forceLoop = BilibiliSkinExtrasStore.currentLoop(context)
            val entries = synchronized(playerStates) { playerStates.entries.toList() }
            for ((player, state) in entries) {
                if (state.isPreview || !state.tracked) continue
                if (currentUri == null) {
                    stopStalePlayer(player, state)
                } else if (BilibiliMineLoopContract.isStaleMineSource(state.source, currentUri) ||
                    (state.pendingSource != null && state.pendingSource != currentUri)
                ) {
                    switchPlayerSource(player, state, currentUri, forceLoop)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runRefresh()
        } else {
            mainHandler.post(runRefresh)
        }
    }

    private fun hookListener(
        playerClass: Class<*>,
        methodName: String,
        save: (PlayerState, Any?) -> Unit,
    ) {
        runCatching {
            XposedBridge.hookAllMethods(playerClass, methodName, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (applyingOptions.get() == true) return
                    val instance = param.thisObject ?: return
                    save(stateFor(instance), param.args.firstOrNull())
                }
            })
        }
    }

    private fun stateFor(player: Any): PlayerState = synchronized(playerStates) {
        playerStates.getOrPut(player, ::PlayerState)
    }

    private fun currentMineVideoUri(context: Context?): String? =
        context?.let { BilibiliSkinExtrasStore.currentUri(it, BilibiliThemeExtras.MINE_VIDEO) }

    private fun stopStalePlayer(player: Any, state: PlayerState) {
        applyingOptions.set(true)
        try {
            runCatching { XposedHelpers.callMethod(player, "pause") }
            runCatching { XposedHelpers.callMethod(player, "stop") }
            runCatching { XposedHelpers.callMethod(player, "reset") }
            state.source = null
            state.pendingSource = null
            state.tracked = false
        } finally {
            applyingOptions.set(false)
        }
    }

    private fun reloadPendingIfReady(player: Any, state: PlayerState) {
        val pending = state.pendingSource ?: return
        val context = contextLookup()
        val currentUri = currentMineVideoUri(context) ?: run {
            stopStalePlayer(player, state)
            return
        }
        val targetUri = if (BilibiliMineLoopContract.isStaleMineSource(pending, currentUri)) currentUri else pending
        val forceLoop = context?.let(BilibiliSkinExtrasStore::currentLoop) ?: state.forceLoop
        switchPlayerSource(player, state, targetUri, forceLoop)
    }

    private fun switchPlayerSource(
        player: Any,
        state: PlayerState,
        targetUri: String,
        forceLoop: Boolean,
    ) {
        val holder = state.display?.get()?.takeIf { runCatching { it.surface?.isValid == true }.getOrDefault(false) }
        val surface = state.surface?.get()?.takeIf { runCatching { it.isValid }.getOrDefault(false) }
        applyingOptions.set(true)
        try {
            runCatching { XposedHelpers.callMethod(player, "pause") }
            runCatching { XposedHelpers.callMethod(player, "stop") }
            runCatching { XposedHelpers.callMethod(player, "reset") }
            if (holder == null && surface == null) {
                state.source = null
                state.pendingSource = targetUri
                state.forceLoop = forceLoop
                return
            }
            if (holder != null) {
                runCatching { XposedHelpers.callMethod(player, "setDisplay", holder) }
            } else if (surface != null) {
                runCatching { XposedHelpers.callMethod(player, "setSurface", surface) }
            }
            state.preparedListener?.let { listener ->
                runCatching { XposedHelpers.callMethod(player, "setOnPreparedListener", listener) }
            }
            state.videoSizeListener?.let { listener ->
                runCatching { XposedHelpers.callMethod(player, "setOnVideoSizeChangedListener", listener) }
            }
            state.completionListener?.let { listener ->
                runCatching { XposedHelpers.callMethod(player, "setOnCompletionListener", listener) }
            }
            state.errorListener?.let { listener ->
                runCatching { XposedHelpers.callMethod(player, "setOnErrorListener", listener) }
            }
            runCatching { XposedHelpers.callMethod(player, "setVolume", 0f, 0f) }
            runCatching {
                XposedHelpers.callMethod(
                    player,
                    "setOption",
                    BilibiliMineLoopContract.OPT_CATEGORY_PLAYER,
                    "start-on-prepared",
                    1L,
                )
            }
            applySteadyOptionsInternal(player, forceLoop, includeLoop = true)
            runCatching { XposedHelpers.callMethod(player, "setDataSource", targetUri) }
            state.source = targetUri
            state.pendingSource = null
            state.forceLoop = forceLoop
            runCatching { XposedHelpers.callMethod(player, "prepareAsync") }
        } finally {
            applyingOptions.set(false)
        }
    }

    private fun shouldForceLoop(source: String?, context: Context?): Boolean {
        if (source == null || context == null) return true
        val appliedUri = BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.MINE_VIDEO)
        return if (appliedUri != null && source.removePrefix("file://") == appliedUri.removePrefix("file://")) {
            BilibiliSkinExtrasStore.currentLoop(context)
        } else {
            true
        }
    }

    private fun applySteadyOptions(player: Any, forceLoop: Boolean, includeLoop: Boolean) {
        if (applyingOptions.get() == true) return
        applyingOptions.set(true)
        try {
            applySteadyOptionsInternal(player, forceLoop, includeLoop)
        } finally {
            applyingOptions.set(false)
        }
    }

    private fun applySteadyOptionsInternal(player: Any, forceLoop: Boolean, includeLoop: Boolean) {
        BilibiliMineLoopContract.STEADY_PLAYER_OPTIONS.forEach { (name, value) ->
            runCatching {
                XposedHelpers.callMethod(
                    player,
                    "setOption",
                    BilibiliMineLoopContract.OPT_CATEGORY_PLAYER,
                    name,
                    value,
                )
            }
        }
        if (includeLoop && forceLoop) {
            runCatching {
                XposedHelpers.callMethod(
                    player,
                    "setOption",
                    BilibiliMineLoopContract.OPT_CATEGORY_PLAYER,
                    "loop",
                    0L,
                )
            }
            runCatching {
                XposedHelpers.callMethod(player, "setLooping", true)
            }
        }
    }

    private fun replaceDataSourceArg(args: Array<Any?>, targetUri: String) {
        for (i in args.indices) {
            when (args[i]) {
                is Uri -> {
                    args[i] = Uri.parse(targetUri)
                    return
                }
                is String -> {
                    args[i] = targetUri
                    return
                }
            }
        }
    }

    /** setDataSource has several overloads; the clip is a Uri or plain String arg. */
    private fun dataSourceOf(args: Array<Any?>): String? =
        args.firstNotNullOfOrNull { arg ->
            when (arg) {
                is Uri -> arg.toString()
                is String -> arg
                else -> null
            }?.takeIf(String::isNotBlank)
        }
}
