package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.offlineglass.hook.HookConfigReader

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
    private val materials = mutableStateOf<List<BilibiliThemeSketchMaterial>>(emptyList())
    private val navigationPreview = mutableStateOf<BilibiliThemeSketchNavigationPreview?>(null)
    private val previewLoading = mutableStateOf(true)
    private var created = false
    private var headerTopDark: Boolean? = null
    private val dark = host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        created = true
        val barConfig = HookConfigReader.read(host, host.packageName)
        val accentColor = Color(
            if (barConfig.customAccentEnabled) barConfig.customAccentColor else 0xFFFB7299.toInt(),
        )
        val iconScale = BilibiliLocalSkin.iconScale()
        val hostStatusTopPx = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                host.window.decorView.rootWindowInsets
                    ?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            } else {
                @Suppress("DEPRECATION")
                host.window.decorView.rootWindowInsets?.systemWindowInsetTop ?: 0
            }
        }.getOrDefault(0)
        sketch.setContent {
            BilibiliThemeSketchDetailScreen(
                dark = dark,
                name = name,
                group = group,
                detail = description,
                poster = poster.value,
                materials = materials.value,
                previewLoading = previewLoading.value,
                navigationPreview = navigationPreview.value,
                hostClassLoader = host.classLoader,
                hostStatusTopPx = hostStatusTopPx,
                barStyle = barConfig.bottomBarStyle,
                frosted = !barConfig.liquidGlassEnabled,
                accentColor = accentColor,
                iconScale = iconScale,
                actionText = actionText,
                onClose = ::dismiss,
                onApply = { dismiss(); onApply() },
                onExport = onExport?.let { action -> { dismiss(); action() } },
                onRemove = onRemove?.let { action -> { dismiss(); action() } },
            )
        }
        val root = sketch.view
        setContentView(root)
        runCatching {
            window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setDecorFitsSystemWindows(false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    attributes = attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                @Suppress("DEPRECATION")
                clearFlags(
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                        WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
                )
                @Suppress("DEPRECATION")
                addFlags(
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                )
                @Suppress("DEPRECATION")
                statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                navigationBarColor = AndroidColor.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    isStatusBarContrastEnforced = false
                    isNavigationBarContrastEnforced = false
                }
            }
        }
        root.post { updateSystemBarsAppearance(headerTopDark ?: dark) }
        root.requestApplyInsets()
    }

    fun setCover(image: Bitmap?) {
        if (image != null) poster.value = image.asImageBitmap()
    }

    fun setMaterials(value: List<BilibiliThemeSketchMaterial>) {
        materials.value = value
    }

    fun setNavigationPreview(value: BilibiliThemeSketchNavigationPreview) {
        navigationPreview.value = value
        headerTopDark = runCatching {
            value.headerBackground?.asAndroidBitmap()?.let(::isHeaderTopDark)
        }.getOrNull()
        if (created && isShowing) {
            sketch.view.post { updateSystemBarsAppearance(headerTopDark ?: dark) }
        }
    }

    private fun isHeaderTopDark(bitmap: Bitmap): Boolean {
        if (bitmap.config == Bitmap.Config.HARDWARE) return dark
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return dark
        val pageRgb = if (dark) 0x1C else 0xF2
        val sampleY = (h * 0.15f).toInt().coerceIn(0, h - 1)
        var lumSum = 0f
        val samples = 12
        for (i in 0 until samples) {
            val x = ((i + 0.5f) / samples * w).toInt().coerceIn(0, w - 1)
            val pixel = bitmap.getPixel(x, sampleY)
            val alpha = AndroidColor.alpha(pixel) / 255f
            val r = AndroidColor.red(pixel) * alpha + pageRgb * (1f - alpha)
            val g = AndroidColor.green(pixel) * alpha + pageRgb * (1f - alpha)
            val b = AndroidColor.blue(pixel) * alpha + pageRgb * (1f - alpha)
            lumSum += (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
        }
        return (lumSum / samples) < 0.55f
    }

    private fun updateSystemBarsAppearance(darkBackground: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window?.insetsController?.setSystemBarsAppearance(
                    if (darkBackground) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                )
            }
        }
    }

    fun finishPreviewLoading() {
        previewLoading.value = false
    }

    override fun onStop() {
        sketch.release()
        super.onStop()
    }
}
