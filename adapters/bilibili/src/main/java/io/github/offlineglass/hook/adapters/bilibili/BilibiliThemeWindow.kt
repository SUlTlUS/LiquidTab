package io.github.offlineglass.hook.adapters.bilibili

import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Color
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.WindowManager

/** Full-screen skin pages draw their own background beneath the system bars. */
@Suppress("DEPRECATION")
internal fun Dialog.configureThemeWindow() {
    window?.apply {
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setDecorFitsSystemWindows(false)
        attributes = attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION or WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        isStatusBarContrastEnforced = false
        isNavigationBarContrastEnforced = false
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
    }
}
