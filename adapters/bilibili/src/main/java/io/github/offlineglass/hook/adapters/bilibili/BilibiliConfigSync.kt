package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.os.SystemClock
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader

/** One fallback IPC for all page owners; one process listener keeps pushed values current. */
internal object BilibiliConfigSync {
    private val gate = BilibiliRefreshGate()
    private var latest: GlassConfig? = null
    private var subscription: AutoCloseable? = null
    private val waiting = mutableListOf<(GlassConfig?) -> Unit>()

    fun refresh(context: Context, complete: (GlassConfig?) -> Unit) {
        val owner = context.applicationContext ?: context
        if (subscription == null) subscription = HookConfigReader.observe(owner, "tv.danmaku.bili") { latest = it }
        if (!gate.begin(SystemClock.uptimeMillis())) {
            if (latest != null) complete(latest) else waiting.add(complete)
            return
        }
        waiting.add(complete)
        HookConfigReader.readFreshAsync(owner, "tv.danmaku.bili") { value ->
            gate.complete()
            // Reader resolves newer broadcasts before invoking this callback.
            if (value != null) latest = value
            val callbacks = waiting.toList()
            waiting.clear()
            callbacks.forEach { it(latest) }
        }
    }
}
