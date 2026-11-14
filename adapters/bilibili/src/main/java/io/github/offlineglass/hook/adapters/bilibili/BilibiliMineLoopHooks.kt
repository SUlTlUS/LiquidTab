package io.github.offlineglass.hook.adapters.bilibili

import android.net.Uri
import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * The host loops the mine-page clip with `onCompletion -> start()`, restarting
 * the playback pipeline at every boundary. Seek back shortly before EOF instead,
 * while decoding is still warm, so that completion callback never fires.
 */
internal object BilibiliMineLoopHooks {
    private var installed = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val watched: MutableSet<Any> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))

    fun install(loader: ClassLoader) {
        if (installed) return
        val player = runCatching {
            XposedHelpers.findClass(BilibiliMineLoopContract.IJK_PLAYER, loader)
        }.getOrNull() ?: run {
            BilibiliLog.i("mine loop: IjkMediaPlayer missing")
            return
        }
        runCatching {
            XposedBridge.hookAllMethods(player, "setDataSource", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val source = dataSourceOf(param.args) ?: return
                    if (!BilibiliMineLoopContract.isMineVideoSource(source)) return
                    val instance = param.thisObject ?: return
                    if (watched.add(instance)) watchLoop(instance)
                }
            })
        }.onFailure {
            BilibiliLog.i("mine loop hook unavailable: $it")
            return
        }
        installed = true
        BilibiliLog.i("mine loop hooks installed")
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

    /** The watcher is weakly held and stops after the player is released. */
    private fun watchLoop(player: Any) {
        val ref = WeakReference(player)
        var failures = 0
        var waitingLoop = false
        val poll = object : Runnable {
            override fun run() {
                val instance = ref.get() ?: return
                val playing = runCatching {
                    XposedHelpers.callMethod(instance, "isPlaying") as? Boolean
                }.getOrNull()
                if (playing == null) {
                    if (++failures >= BilibiliMineLoopContract.MAX_FAILURES) {
                        BilibiliLog.i("mine loop: watcher stopped, player gone")
                        return
                    }
                    mainHandler.postDelayed(this, BilibiliMineLoopContract.IDLE_POLL_MS)
                    return
                }
                failures = 0
                if (!playing) {
                    mainHandler.postDelayed(this, BilibiliMineLoopContract.IDLE_POLL_MS)
                    return
                }
                val duration = runCatching {
                    XposedHelpers.callMethod(instance, "getDuration") as? Long
                }.getOrNull() ?: -1L
                val position = runCatching {
                    XposedHelpers.callMethod(instance, "getCurrentPosition") as? Long
                }.getOrNull() ?: -1L
                if (BilibiliMineLoopContract.shouldEarlySeek(position, duration)) {
                    if (!waitingLoop) {
                        waitingLoop = true
                        runCatching { XposedHelpers.callMethod(instance, "seekTo", 0L) }
                            .onFailure { BilibiliLog.i("mine loop: early seek failed: $it") }
                        BilibiliLog.i("mine loop: early seek $position/$duration")
                    }
                } else if (waitingLoop && position >= 0L && duration > 0L &&
                    position < duration - 2 * BilibiliMineLoopContract.EARLY_SEEK_MS) {
                    waitingLoop = false
                }
                mainHandler.postDelayed(this, BilibiliMineLoopContract.POLL_MS)
            }
        }
        mainHandler.post(poll)
        BilibiliLog.i("mine loop: watcher started")
    }
}
