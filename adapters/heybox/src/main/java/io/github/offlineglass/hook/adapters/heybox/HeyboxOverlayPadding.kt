package io.github.offlineglass.hook.adapters.heybox

/** Tracks native changes separately from our own footer, including during rotation/page refresh. */
internal class HeyboxOverlayPadding(nativePadding: Int, val originalClip: Boolean) {
    var nativePadding: Int = nativePadding
        private set
    var applied: Int = nativePadding
        private set

    fun update(currentPadding: Int, overlayHeight: Int): Int {
        if (currentPadding != applied) nativePadding = currentPadding
        applied = (nativePadding.toLong().coerceAtLeast(0L) + overlayHeight.toLong().coerceAtLeast(0L))
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return applied
    }
}
