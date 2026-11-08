package io.github.offlineglass.hook.adapters.bilibili

/** Main-thread process budget. Broadcasts update values without waiting for this fallback. */
internal class BilibiliRefreshGate(private val intervalMs: Long = 15_000L) {
    private var nextAt = 0L
    private var pending = false

    fun begin(now: Long): Boolean {
        if (pending || now < nextAt) return false
        pending = true
        nextAt = now + intervalMs
        return true
    }

    fun complete() { pending = false }
}
