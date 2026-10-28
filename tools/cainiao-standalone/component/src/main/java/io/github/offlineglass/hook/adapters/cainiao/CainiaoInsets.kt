package io.github.offlineglass.hook.adapters.cainiao

import android.view.View

/** Directly embedded APK: configure the owned navigation/content views without method hooks. */
internal object CainiaoInsets {
    fun configure(decor: View, enabled: Boolean) {
        if (!enabled) return
        decor.findNamedView("above_tab_container")?.let { if (it.fitsSystemWindows) it.fitsSystemWindows = false }
        decor.findNamedView("navigation_bar_layout")?.let { if (it.background != null) it.background = null }
    }
}
