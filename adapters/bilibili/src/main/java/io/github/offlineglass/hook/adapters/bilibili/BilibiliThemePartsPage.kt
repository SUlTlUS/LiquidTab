package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateMapOf

/** Sketch-style, staged part switches. Closing the page never saves changes. */
internal class BilibiliThemePartsPage(
    private val host: Activity,
    initial: Set<String>,
    initialIconScale: Float,
    private val onApply: (Set<String>, Float) -> Unit,
) : Dialog(host, if (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
    Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_Material_NoActionBar
    else android.R.style.Theme_Material_Light_NoActionBar) {
    private val sketch by lazy { BilibiliThemeSketchHost(host) }
    private val enabled = mutableStateMapOf<String, Boolean>().apply {
        BilibiliSkinParts.ORDER.forEach { this[it] = it in initial }
    }
    private val iconScaleState = androidx.compose.runtime.mutableFloatStateOf(initialIconScale)
    private val dark = host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sketch.setContent {
            BilibiliThemeSketchPartsScreen(dark, enabled, iconScaleState.floatValue,
                onIconScaleChange = { iconScaleState.floatValue = it },
                onToggle = { key, value -> enabled[key] = value },
                onBack = ::dismiss,
                onApply = {
                    val selected = enabled.filterValues { it }.keys.toSet()
                    dismiss()
                    onApply(selected, iconScaleState.floatValue)
                },
                onEnableAll = { BilibiliSkinParts.ORDER.forEach { enabled[it] = true } })
        }
        val root = sketch.view
        setContentView(root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window?.setDecorFitsSystemWindows(false)
        root.requestApplyInsets()
    }

    override fun onStop() {
        sketch.release()
        super.onStop()
    }
}
