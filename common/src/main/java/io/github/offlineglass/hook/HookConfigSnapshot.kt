package io.github.offlineglass.hook

import io.github.offlineglass.config.GlassConfig

internal data class HookConfigSnapshot(val config: GlassConfig, val revision: Long)

/** Confirmed module snapshots outlive IPC failures and reject older replies. */
internal class HookConfigSnapshots {
    private val values = mutableMapOf<String, HookConfigSnapshot>()
    private val scheduled = mutableMapOf<String, HookConfigSnapshot>()

    @Synchronized fun get(packageName: String): HookConfigSnapshot? = values[packageName]

    fun fallback(packageName: String, bootstrap: () -> GlassConfig): GlassConfig {
        get(packageName)?.let { return it.config }
        val candidate = bootstrap()
        // A broadcast may arrive while the bootstrap XML is being read.
        return get(packageName)?.config ?: candidate
    }

    @Synchronized fun accept(packageName: String, snapshot: HookConfigSnapshot): HookConfigSnapshot {
        val current = values[packageName]
        if (current != null && current.revision > snapshot.revision) return current
        values[packageName] = snapshot
        return snapshot
    }

    /** Receiving the same value through a second receiver must not skip its first disk save. */
    @Synchronized fun pendingSave(packageName: String): HookConfigSnapshot? {
        val value = values[packageName] ?: return null
        if (scheduled[packageName] == value) return null
        scheduled[packageName] = value
        return value
    }

    @Synchronized fun saveFailed(packageName: String, snapshot: HookConfigSnapshot) {
        if (scheduled[packageName] == snapshot) scheduled.remove(packageName)
    }
}
