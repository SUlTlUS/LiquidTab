package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import com.lladlam.melox.ui.player.MeloXQueueEntry
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType

/** The listen panel's controller owns the same live token as the native player. */
internal class BilibiliListenPlayback private constructor(
    private val controller: Any,
    private val token: Field,
    private val playerState: Method,
    private val playableParams: Method,
    private val displayParams: Method,
    private val title: Method,
    private val author: Method,
    private val cover: Method,
    private val avid: Method,
    private val cid: Method,
    private val pending: PendingPlayback?,
    private val queue: QueueActions?,
) {
    data class Snapshot(
        val queue: List<MeloXQueueEntry> = listOf(MeloXQueueEntry(0, "listen", "listen", "听视频", "", null)),
        val currentIndex: Int = 0,
        val playing: Boolean = false,
        val hasSession: Boolean = false,
    )

    private var queuedParams = emptyList<Any?>()
    private var queuedEntries = emptyList<MeloXQueueEntry>()

    fun hasSession(): Boolean = runCatching { token.get(controller) != null }.getOrDefault(false)

    fun skip(next: Boolean) {
        runCatching { queue?.skip(controller, next) }
    }

    fun snapshot(): Snapshot? = runCatching {
        val current = token.get(controller)
        val params = current?.let { playableParams.invoke(it) } ?: pending?.firstItem(controller)
        if (current == null && params == null) return@runCatching null
        val item = params?.let { entry(it, 0) }
        val entries = if (item != null) runCatching { playlistEntries() }.getOrDefault(emptyList()) else emptyList()
        val index = entries.indexOfFirst { it.mediaId == item?.mediaId }
        val tracks = when {
            item == null -> Snapshot().queue
            index < 0 -> listOf(item)
            else -> {
                val live = item.copy(index = index)
                if (entries[index] == live) entries else entries.toMutableList().apply { this[index] = live }
            }
        }
        Snapshot(
            queue = tracks,
            currentIndex = index.coerceAtLeast(0),
            playing = current?.let { playerState.invoke(it) } == PLAYING,
            hasSession = current != null,
        )
    }.getOrNull()

    private fun entry(params: Any, index: Int): MeloXQueueEntry? {
        val display = displayParams.invoke(params) ?: return null
        val aid = (avid.invoke(display) as? Number)?.toLong() ?: 0L
        val videoCid = (cid.invoke(display) as? Number)?.toLong() ?: 0L
        val text = (title.invoke(display) as? String).orEmpty().ifBlank { "听视频" }
        val coverUrl = (cover.invoke(display) as? String)?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("//")) "https:$it" else it
        }
        val id = if (aid != 0L || videoCid != 0L) "$aid:$videoCid" else "$text:${coverUrl.orEmpty()}"
        return MeloXQueueEntry(index, id, id, text, (author.invoke(display) as? String).orEmpty(), coverUrl)
    }

    private fun playlistEntries(): List<MeloXQueueEntry> {
        val params = queue?.playlist(controller) ?: return emptyList()
        if (params.size != queuedParams.size || params.indices.any { params[it] !== queuedParams[it] }) {
            val snapshot = params.toList()
            queuedEntries = snapshot.mapNotNull { item -> item?.let { entry(it, 0) } }
                .mapIndexed { index, item -> item.copy(index = index) }
            queuedParams = snapshot
        }
        return queuedEntries
    }

    companion object {
        private const val TOKEN = "tv.danmaku.video.bilicardplayer.player.BiliCardPlayerScene\$CardPlayTask\$Token"
        // State used by the native ListenMode panel to choose pause or resume.
        private const val PLAYING = 4

        fun resolve(listener: View.OnClickListener, panel: View): BilibiliListenPlayback? = runCatching {
            listener.javaClass.declaredFields.asSequence()
                .filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }
                .mapNotNull { field -> field.apply { isAccessible = true }.get(listener) }
                .firstNotNullOfOrNull { owner ->
                    val fields = generateSequence<Class<*>>(owner.javaClass) { it.superclass }
                        .flatMap { it.declaredFields.asSequence() }
                        .filterNot { Modifier.isStatic(it.modifiers) }.toList()
                    val token = fields.singleOrNull { it.type.name == TOKEN } ?: return@firstNotNullOfOrNull null
                    val ownsPanel = fields.filter { View::class.java.isAssignableFrom(it.type) }
                        .any { it.apply { isAccessible = true }.get(owner) === panel }
                    if (!ownsPanel) return@firstNotNullOfOrNull null

                    val state = token.type.getMethod("getPlayerState")
                    val params = token.type.getMethod("getCurrentPlayableParams")
                    val display = params.returnType.getMethod("getDisplayParams")
                    val title = display.returnType.getMethod("getTitle")
                    val author = display.returnType.getMethod("getAuthor")
                    val cover = display.returnType.getMethod("getCover")
                    val avid = display.returnType.getMethod("getAvid")
                    val cid = display.returnType.getMethod("getCid")
                    if (state.returnType != Int::class.javaPrimitiveType ||
                        title.returnType != String::class.java || author.returnType != String::class.java ||
                        cover.returnType != String::class.java || avid.returnType != Long::class.javaPrimitiveType ||
                        cid.returnType != Long::class.javaPrimitiveType
                    ) return@firstNotNullOfOrNull null

                    val pending = runCatching { PendingPlayback.resolve(fields, token.type) }.getOrNull()
                    val queue = runCatching { QueueActions.resolve(fields, params.returnType) }.getOrNull()
                    BilibiliListenPlayback(
                        owner, token.apply { isAccessible = true }, state, params, display, title, author,
                        cover, avid, cid, pending, queue,
                    )
                }
        }.getOrNull()
    }

    /** The deferred start callback holds the selected playback task before a token exists. */
    private class PendingPlayback(
        private val callback: Field,
        private val request: Field,
        private val task: Field,
        private val playlist: Method,
    ) {
        fun firstItem(controller: Any): Any? {
            val start = callback.get(controller) ?: return null
            val queued = request.get(start) ?: return null
            val playbackTask = task.get(queued) ?: return null
            return (playlist.invoke(playbackTask) as? List<*>)?.firstOrNull()
        }

        companion object {
            fun resolve(fields: List<Field>, tokenType: Class<*>): PendingPlayback? {
                val loader = tokenType.classLoader
                val function = Class.forName("kotlin.jvm.functions.Function0", false, loader)
                val taskType = Class.forName(tokenType.name.substringBeforeLast('$'), false, loader)
                val playlist = taskType.getMethod("getPlayableParamsList")
                if (!List::class.java.isAssignableFrom(playlist.returnType)) return null
                return fields.filter { function.isAssignableFrom(it.type) }.flatMap { callback ->
                    callback.type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.mapNotNull { request ->
                        val task = request.type.declaredFields.singleOrNull {
                            it.type == taskType && !Modifier.isStatic(it.modifiers)
                        } ?: return@mapNotNull null
                        PendingPlayback(
                            callback.apply { isAccessible = true }, request.apply { isAccessible = true },
                            task.apply { isAccessible = true }, playlist,
                        )
                    }
                }.singleOrNull()
            }
        }
    }

    private class QueueActions(
        private val bridge: Field,
        private val manager: Field,
        private val nextItem: Method,
        private val previousItem: Method,
        private val queueItems: Field?,
    ) {
        fun playlist(controller: Any): List<*>? = currentManager(controller)?.let { queueItems?.get(it) as? List<*> }

        private fun currentManager(controller: Any): Any? = bridge.get(controller)?.let { manager.get(it) }

        fun skip(controller: Any, next: Boolean) {
            val currentManager = currentManager(controller) ?: return
            (if (next) nextItem else previousItem).invoke(currentManager)
        }

        companion object {
            fun resolve(fields: List<Field>, paramsType: Class<*>): QueueActions? = fields.firstNotNullOfOrNull { bridge ->
                val manager = bridge.type.declaredFields.singleOrNull {
                    it.type.name == "com.bilibili.mini.player.biz.a" && !Modifier.isStatic(it.modifiers)
                } ?: return@firstNotNullOfOrNull null
                // The native next/previous methods traverse both episode sublists and the queue.
                val next = manager.type.getMethod("p")
                val previous = manager.type.getMethod("q")
                if (next.returnType != Boolean::class.javaPrimitiveType ||
                    previous.returnType != Boolean::class.javaPrimitiveType) return@firstNotNullOfOrNull null

                val items = manager.type.declaredFields.singleOrNull {
                    List::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers) &&
                        (it.genericType as? ParameterizedType)?.actualTypeArguments?.singleOrNull() == paramsType
                }?.apply { isAccessible = true }
                QueueActions(bridge.apply { isAccessible = true }, manager.apply { isAccessible = true }, next, previous, items)
            }
        }
    }
}
