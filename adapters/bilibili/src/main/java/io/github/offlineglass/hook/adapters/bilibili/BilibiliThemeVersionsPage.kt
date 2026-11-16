package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A Sketch-style gallery for the versions returned by one Bilibili suit. */
internal class BilibiliThemeVersionsPage(
    private val host: Activity,
    private val title: String,
    private val rows: List<BilibiliThemeSketchRow>,
    private val cover: suspend (Int) -> Bitmap?,
    private val onChoose: (Int) -> Unit,
) : Dialog(host, if (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
    Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_Material_NoActionBar
    else android.R.style.Theme_Material_Light_NoActionBar) {
    private val sketch by lazy { BilibiliThemeSketchHost(host) }
    private val images = mutableStateMapOf<String, ImageBitmap>()
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dark = host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sketch.setContent {
            BilibiliThemeSketchChooserScreen(dark, title, rows, images,
                onBack = ::dismiss,
                onChoose = { index -> dismiss(); onChoose(index) },
                onLoadCover = ::loadCover)
        }
        val root = sketch.view
        setContentView(root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window?.setDecorFitsSystemWindows(false)
        root.requestApplyInsets()
    }

    private fun loadCover(index: Int) {
        val key = rows.getOrNull(index)?.coverKey ?: return
        if (key in images || key in loading || key in failed) return
        loading += key
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { cover(index) }.getOrNull()
                }
                if (bitmap == null) failed += key else images[key] = bitmap.asImageBitmap()
            } finally {
                loading.remove(key)
            }
        }
    }

    override fun onStop() {
        scope.cancel()
        sketch.release()
        super.onStop()
    }
}
