package io.github.offlineglass.hook.adapters.netease

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.player.MeloXQueueEntry
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Reads the supplied 9.6.13 service facade, including its actual adjacent songs.
 * Native commands retain focus handling, subscriptions, queue modes and restrictions.
 */
internal class NeteaseMeloXPlayback(classLoader: ClassLoader, private val changed: (MeloXPlaybackUiState) -> Unit) {
    private val service = runCatching { Class.forName(SERVICE, false, classLoader) }.getOrNull()
    private val available = service?.let { type -> listOf("getPlayingMusicInfo", "isRealPlaying", "getCurrentTime",
        "getCurrentPlayIndex", "getDisplayPlayingMusicList", "getPlayingMusicList", "togglePauseMusic",
        "playNextMusic", "playPreMusic").all { name -> runCatching { type.getMethod(name) }.isSuccess } } == true
    private val methods = ConcurrentHashMap<String, Method>()
    private val main = Handler(Looper.getMainLooper())
    private val audio = NeteaseAudioReactive()
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidTab-NeteaseMedia").apply { isDaemon = true }
    }
    private val pending = AtomicBoolean(false)
    @Volatile private var disposed = false
    private var active = false
    private var lastQueueAt = 0L
    private var cachedQueue = emptyList<Any>()
    private var loggedError = false
    private var lastLoggedId = ""
    private val poll = object : Runnable {
        override fun run() {
            if (disposed || !active) return
            refresh()
            main.postDelayed(this, 500L)
        }
    }

    init {
        XposedBridge.log("[LiquidTab][MeloX] live media available=$available classId=${System.identityHashCode(service)} loader=${service?.classLoader?.javaClass?.name}")
    }

    fun resume() {
        if (disposed || active || !available) return
        active = true
        main.post(poll)
    }

    fun stop() {
        active = false
        main.removeCallbacks(poll)
        audio.stop()
    }

    fun setAudioVisible(visible: Boolean) = audio.setVisible(visible)
    fun audioSample(mediaId: String?) = audio.sample(mediaId)

    private fun invoke(name: String): Any? = methods.getOrPut(name) { requireNotNull(service).getMethod(name) }.invoke(null)
    private fun field(item: Any, name: String): Any? = item.javaClass.getMethod(name).invoke(item)

    private fun entry(item: Any, index: Int): MeloXQueueEntry {
        val id = (field(item, "getId") as Number).toLong().toString()
        return MeloXQueueEntry(
            index = index, entryId = "$id:$index", mediaId = id,
            title = field(item, "getMusicName")?.toString().orEmpty(),
            artist = field(item, "getSingerName")?.toString().orEmpty(),
            artworkUrl = field(item, "getCoverUrl")?.toString()?.takeIf(String::isNotBlank),
            durationMs = (field(item, "getDuration") as Number).toLong().coerceAtLeast(0),
        )
    }

    private fun refresh() {
        if (disposed || !pending.compareAndSet(false, true)) return
        worker.execute {
            try {
                val current = invoke("getPlayingMusicInfo")
                val state = if (current == null) {
                    uiState(emptyList(), 0, false, 0L, 0L)
                } else {
                    val currentEntry = entry(current, 0)
                    val now = SystemClock.uptimeMillis()
                    if (now - lastQueueAt >= 2_000L || currentEntry.mediaId != lastLoggedId) {
                        cachedQueue = (invoke("getDisplayPlayingMusicList") as? List<*>)?.filterNotNull().orEmpty()
                        if (cachedQueue.isEmpty()) cachedQueue = (invoke("getPlayingMusicList") as? List<*>)?.filterNotNull().orEmpty()
                        lastQueueAt = now
                    }
                    val nativeIndex = (invoke("getCurrentPlayIndex") as Number).toInt()
                    fun id(item: Any) = (field(item, "getId") as Number).toLong().toString()
                    val actualIndex = if (cachedQueue.getOrNull(nativeIndex)?.let(::id) == currentEntry.mediaId) nativeIndex
                        else cachedQueue.indexOfFirst { id(it) == currentEntry.mediaId }
                    val adjacent = ArrayList<MeloXQueueEntry>()
                    if (actualIndex >= 0 && cachedQueue.size > 1) {
                        val previous = (actualIndex - 1 + cachedQueue.size) % cachedQueue.size
                        adjacent += entry(cachedQueue[previous], previous)
                    }
                    val selected = adjacent.size
                    adjacent += currentEntry
                    if (actualIndex >= 0 && cachedQueue.size > 1) {
                        val next = (actualIndex + 1) % cachedQueue.size
                        adjacent += entry(cachedQueue[next], next)
                    }
                    if (lastLoggedId != currentEntry.mediaId) {
                        lastLoggedId = currentEntry.mediaId
                        android.util.Log.i("LiquidTabMeloX", "media id=$lastLoggedId queue=${cachedQueue.size} index=$actualIndex cover=${!currentEntry.artworkUrl.isNullOrBlank()}")
                        XposedBridge.log("[LiquidTab][MeloX] media id=$lastLoggedId queue=${cachedQueue.size} index=$actualIndex cover=${!currentEntry.artworkUrl.isNullOrBlank()}")
                    }
                    uiState(adjacent, selected, invoke("isRealPlaying") as Boolean,
                        (invoke("getCurrentTime") as Number).toLong(), currentEntry.durationMs)
                }
                // An unavailable optional session API must not break playback data.
                val session = if (state.isPlaying) runCatching {
                    (invoke("getAudioSessionId") as Number).toInt()
                }.getOrDefault(0) else 0
                main.post {
                    if (!disposed && active) {
                        audio.publish(state.mediaId, state.isPlaying, state.positionMs, session)
                        changed(state)
                    }
                }
            } catch (failure: Exception) {
                if (!loggedError) {
                    loggedError = true
                    android.util.Log.e("LiquidTabMeloX", "Native media bridge unavailable; keep native player", failure)
                    XposedBridge.log("[LiquidTab][MeloX] media read failed: $failure; cause=${failure.cause}")
                }
            } finally { pending.set(false) }
        }
    }

    private fun uiState(queue: List<MeloXQueueEntry>, index: Int, playing: Boolean, position: Long, duration: Long) =
        MeloXPlaybackUiState(queue = queue, currentIndex = index, isPlaying = playing,
            // The original mini's Next button must dispatch at a queue boundary too;
            // the native service decides its real repeat/radio/automatic-next behavior.
            repeatMode = 2, positionMs = position, durationMs = duration,
            onTogglePlayPause = { command("togglePauseMusic") },
            onNext = { command("playNextMusic") },
            onPrevious = { command("playPreMusic") })

    private fun command(name: String) {
        if (disposed) return
        runCatching { invoke(name) }
            .onSuccess {
                android.util.Log.i("LiquidTabMeloX", "native command=$name")
                XposedBridge.log("[LiquidTab][MeloX] native command=$name")
                // Native service commands are asynchronous. Refresh promptly while
                // the row animates instead of waiting for the next 500ms poll.
                listOf(40L, 120L, 240L, 400L).forEach { delay ->
                    main.postDelayed({ if (active && !disposed) refresh() }, delay)
                }
            }
            .onFailure { android.util.Log.e("LiquidTabMeloX", "Native command failed: $name", it) }
    }

    fun dispose() {
        stop()
        disposed = true
        main.removeCallbacksAndMessages(null)
        worker.shutdownNow()
    }

    companion object {
        const val SERVICE = "com.netease.cloudmusic.service.MainProcessPlayService"
    }
}
