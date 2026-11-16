package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** Skin detail follows Sketch's example page: recorded content + floating glass controls. */
internal class BilibiliThemeDetailPage(
    private val host: Activity,
    private val name: String,
    private val group: String,
    private val description: List<String>,
    private val actionText: String,
    private val onApply: () -> Unit,
    private val onExport: (() -> Unit)? = null,
    private val onRemove: (() -> Unit)? = null,
) : Dialog(host, if (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
    Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_Material_NoActionBar
    else android.R.style.Theme_Material_Light_NoActionBar) {
    private val sketch by lazy { BilibiliThemeSketchHost(host) }
    private val poster = mutableStateOf<ImageBitmap?>(null)
    private val effectPreview = mutableStateOf<ImageBitmap?>(null)
    private val materials = mutableStateOf<List<BilibiliThemeSketchMaterial>>(emptyList())
    private val previewLoading = mutableStateOf(true)
    private val dark = host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sketch.setContent {
            BilibiliThemeSketchDetailScreen(
                dark, name, group, description, poster.value, effectPreview.value,
                materials.value, previewLoading.value, actionText,
                onClose = ::dismiss,
                onApply = { dismiss(); onApply() },
                onExport = onExport?.let { action -> { dismiss(); action() } },
                onRemove = onRemove?.let { action -> { dismiss(); action() } },
            )
        }
        val root = sketch.view
        setContentView(root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window?.setDecorFitsSystemWindows(false)
        root.requestApplyInsets()
    }

    fun setCover(image: Bitmap?) {
        if (image != null) poster.value = image.asImageBitmap()
    }

    fun setEffectPreview(image: Bitmap?) {
        if (image != null) effectPreview.value = image.asImageBitmap()
    }

    fun setMaterials(value: List<BilibiliThemeSketchMaterial>) {
        materials.value = value
    }

    fun finishPreviewLoading() {
        previewLoading.value = false
    }

    override fun onStop() {
        sketch.release()
        super.onStop()
    }
}
