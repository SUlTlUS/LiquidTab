package io.github.offlineglass.hook

/** Coalesce simultaneous reads only; every later polling cycle may still start a fresh read. */
internal class HookConfigReadBatches<T> {
    private val pending = mutableMapOf<String, MutableList<(T) -> Unit>>()

    @Synchronized fun enqueue(key: String, complete: (T) -> Unit): Boolean {
        val current = pending[key]
        if (current != null) { current.add(complete); return false }
        pending[key] = mutableListOf(complete)
        return true
    }

    @Synchronized fun take(key: String): List<(T) -> Unit> = pending.remove(key).orEmpty()
}
