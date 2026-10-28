package io.github.offlineglass.hook

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.cainiao.CainiaoAdapter

internal object HookConfigReader {
    fun read(context: Context, packageName: String) = GlassConfig()
    fun readFresh(context: Context, packageName: String) = GlassConfig()
    fun readFreshAsync(context: Context, packageName: String, result: (GlassConfig?) -> Unit) = result(GlassConfig())
    fun acceptPushedConfig(packageName: String, config: GlassConfig) = Unit
}

internal object GlassInstaller {
    fun ensureNavigationBarImmersion(activity: Activity) = setNavigationBarImmersion(activity, true)
    fun updateAdapterNavigationBarForPage(activity: Activity) = setNavigationBarImmersion(activity, true)
    fun setNavigationBarImmersion(activity: Activity, enabled: Boolean) {
        if (!enabled) return
        val decor = activity.window.decorView
        val flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (decor.systemUiVisibility and flags != flags) decor.systemUiVisibility = decor.systemUiVisibility or flags
        if (activity.window.navigationBarColor != Color.TRANSPARENT) activity.window.navigationBarColor = Color.TRANSPARENT
        if (activity.window.isNavigationBarContrastEnforced) activity.window.isNavigationBarContrastEnforced = false
        CainiaoAdapter.configureNavigationInsets(decor, true)
    }
}
