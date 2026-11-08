package io.github.offlineglass.hook.adapters.mxplayer

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig

/** Probe the native skin contract by signature; unavailable contracts use the system theme. */
internal class MxPlayerTheme(private val context: Context) {
    private val native = runCatching {
        val type = Class.forName("yri", false, context.classLoader)
        val (dark, factory) = MxPlayerCapabilities.theme(type) ?: error("Native skin contract unavailable")
        val owner = factory.invoke(null)
        require(type.isInstance(owner))
        dark to owner
    }.getOrNull()
    private var lastProbe = 0L
    private var cached: Boolean? = null

    fun nativeDark(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (cached != null && now - lastProbe < 300L) return cached!!
        lastProbe = now
        val value = native?.let { (method, owner) ->
            runCatching { method.invoke(owner) as Boolean }.getOrNull()
        } ?: (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES)
        if (cached != value) XposedBridge.log("[LiquidTab][MXTheme] dark=$value native=${native != null}")
        cached = value
        return value
    }

    fun glassDark(config: GlassConfig): Boolean = when (config.themeMode) {
        GlassConfig.THEME_LIGHT -> false
        GlassConfig.THEME_DARK -> true
        else -> nativeDark()
    }
}
