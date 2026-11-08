package io.github.offlineglass.hook

import io.github.offlineglass.config.GlassConfig

/** UI owners subscribe separately from the process receiver and release their own subscription. */
internal class HookConfigListeners {
    private val listeners = mutableMapOf<String, MutableSet<(GlassConfig) -> Unit>>()

    @Synchronized fun add(packageName: String, listener: (GlassConfig) -> Unit): AutoCloseable {
        listeners.getOrPut(packageName) { linkedSetOf() }.add(listener)
        return AutoCloseable { synchronized(this) {
            listeners[packageName]?.let {
                it.remove(listener)
                if (it.isEmpty()) listeners.remove(packageName)
            }
        } }
    }

    fun publish(packageName: String, config: GlassConfig) {
        val current = synchronized(this) { listeners[packageName]?.toList().orEmpty() }
        current.forEach { it(config) }
    }
}
