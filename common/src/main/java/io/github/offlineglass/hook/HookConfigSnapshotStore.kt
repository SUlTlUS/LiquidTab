package io.github.offlineglass.hook

import android.content.Context
import android.os.Bundle
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopGlassConfig

/** Host-private copy of the last module-confirmed settings; no manager process is required. */
internal object HookConfigSnapshotStore {
    private const val SCHEMA = "snapshot_schema"

    private fun prefs(context: Context, packageName: String) = context.getSharedPreferences(
        "${ConfigContract.MODULE_PACKAGE}.config.$packageName", Context.MODE_PRIVATE,
    )

    fun load(context: Context, packageName: String): HookConfigSnapshot? = runCatching {
        val p = prefs(context, packageName)
        if (p.getInt(SCHEMA, 0) != 1 || p.getString(ConfigContract.KEY_PACKAGE, null) != packageName ||
            !p.contains(TopGlassConfig.KEY_STYLE) || !p.contains(ConfigContract.KEY_BOTTOM_BAR_STYLE)) return null
        val bundle = Bundle()
        p.all.forEach { (key, value) ->
            when (value) {
                is Boolean -> bundle.putBoolean(key, value)
                is Int -> bundle.putInt(key, value)
                is Long -> bundle.putLong(key, value)
                is Float -> bundle.putFloat(key, value)
                is String -> bundle.putString(key, value)
            }
        }
        HookConfigSnapshot(GlassConfig.fromBundle(bundle), p.getLong(ConfigContract.KEY_REVISION, 0L))
    }.getOrNull()

    fun save(context: Context, packageName: String, snapshot: HookConfigSnapshot): Boolean {
        val bundle = snapshot.config.toBundle(packageName)
        val editor = prefs(context, packageName).edit().clear()
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION") val value = bundle.get(key)
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
            }
        }
        return editor.putInt(SCHEMA, 1).putLong(ConfigContract.KEY_REVISION, snapshot.revision).commit()
    }
}
