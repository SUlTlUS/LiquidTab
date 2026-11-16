package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.rendering.NativeViewportGlass
import io.github.offlineglass.rendering.ViewportGlassTouches

/** Consistent native glass styling inside the host-owned skin dialogs. */
internal class BilibiliThemeGlassUi(private val activity: Activity) {
    val dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val foreground = if (dark) Color.WHITE else 0xff20212b.toInt()
    val secondary = if (dark) 0xffb6b8c3.toInt() else 0xff666b78.toInt()
    val background = if (dark) 0xff15171c.toInt() else 0xfff2f4fa.toInt()
    val accent = 0xfffb7299.toInt()
    private val config = HookConfigReader.read(activity, "tv.danmaku.bili")
    private val glasses = mutableListOf<NativeViewportGlass>()

    fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + .5f).toInt()
    fun label(text: String, sp: Float = 14f, dim: Boolean = false): TextView =
        TextView(activity).apply {
            this.text = text
            textSize = sp
            setTextColor(if (dim) secondary else this@BilibiliThemeGlassUi.foreground)
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

    fun surface(view: View, radius: Float = 20f, interactive: Boolean = false): View {
        val padding = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val glass = BilibiliTopBarGlass(view).apply {
            cornerRadiusDp = radius
            inputSurface = true
            outerShadowEnabled = !interactive
            useOriginalSketchMotion = interactive
            requireVisibleBoundsForTouch = true
            if (interactive) setMotionContent(listOf(view))
            update(config, dark, activity.window.decorView)
        }
        view.background = glass
        view.setPadding(padding[0], padding[1], padding[2], padding[3])
        glasses += glass
        return view
    }

    fun button(text: String, click: () -> Unit): TextView =
        label(text, 14f).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
            surface(this, 20f, interactive = true)
        }

    /** The poster is fully visible; only both dimensions shrink if a size cap is reached. */
    fun originalCover(image: ImageView, bitmap: Bitmap?, width: Int, maxHeight: Int) {
        val (w, h) = BilibiliPosterGeometry.fit(bitmap?.width ?: 10, bitmap?.height ?: 14,
            dp(width), dp(maxHeight))
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        image.adjustViewBounds = false
        image.setImageBitmap(bitmap)
        val params = (image.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(w, h)
        if (params.width != w || params.height != h) {
            params.width = w
            params.height = h
            image.layoutParams = params
        }
    }

    fun observe(dialogRoot: View?, event: MotionEvent) {
        if (dialogRoot != null) ViewportGlassTouches.observe(dialogRoot, event)
    }

    fun release() {
        glasses.forEach { it.release() }
        glasses.clear()
    }
}
