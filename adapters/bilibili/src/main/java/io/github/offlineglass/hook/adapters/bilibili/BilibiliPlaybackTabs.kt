package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import kotlin.math.roundToInt

/** Reuse TabLayout's indicator animation for both taps and native pager drags. */
internal class BilibiliPlaybackTabs(private val tabs: ViewGroup) {
    private val params = tabs.layoutParams as ViewGroup.MarginLayoutParams
    private val originalWidth = params.width
    private val originalStart = params.marginStart
    private val bias = params.javaClass.getField("horizontalBias")
    private val originalBias = bias.getFloat(params)
    private val originalBackground = tabs.background
    private val originalMode = XposedHelpers.callMethod(tabs, "getTabMode") as Int
    private val originalGravity = XposedHelpers.callMethod(tabs, "getTabGravity") as Int
    private val originalIndicator = XposedHelpers.callMethod(tabs, "getTabSelectedIndicator") as Drawable
    private val originalIndicatorGravity = XposedHelpers.callMethod(tabs, "getTabIndicatorGravity") as Int
    private val originalIndicatorHeight = tabs.javaClass.superclass!!.getDeclaredField("tabIndicatorHeight")
        .apply { isAccessible = true }.getInt(tabs)
    private val originalFullWidth = XposedHelpers.callMethod(tabs, "isTabIndicatorFullWidth") as Boolean
    private val base = BilibiliTopBarGlass(tabs).apply {
        outerShadowEnabled = false
        cornerRadiusDp = 20f
        inputSurface = true
        verticalInsetDp = 4f
    }
    private val selected = BilibiliTopBarGlass(tabs).apply {
        outerShadowEnabled = false
        cornerRadiusDp = 20f
        inputSurface = true
        horizontalInsetDp = 3f
        verticalInsetDp = 6f
    }
    private var appliedWidth = -1
    private val shadow = BilibiliPlaybackShadow(tabs)

    init {
        XposedHelpers.callMethod(tabs, "setTabMode", 1) // MODE_FIXED
        XposedHelpers.callMethod(tabs, "setTabGravity", 0) // GRAVITY_FILL
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicator", selected)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorGravity", 3) // STRETCH
        XposedHelpers.callMethod(tabs, "setTabIndicatorFullWidth", true)
        bias.setFloat(params, 0f)
    }

    fun update(config: GlassConfig, dark: Boolean, source: View) {
        val strip = tabs.getChildAt(0) as? ViewGroup ?: return
        val count = strip.childCount
        if (count == 0) return
        val density = tabs.resources.displayMetrics.density
        var segmentWidth = 68f * density
        for (i in 0 until count) {
            // Use actual native title/count metrics, including font scaling.
            val pending = ArrayDeque<View>(); pending.add(strip.getChildAt(i))
            var textWidth = 0f
            while (pending.isNotEmpty()) {
                val view = pending.removeFirst()
                if (view is TextView && view.visibility == View.VISIBLE &&
                    view.id in setOf(tabs.biliId("tab_title"), tabs.biliId("tab_bar"))) {
                    textWidth += view.paint.measureText(view.text.toString()) + 2f * density
                }
                if (view is ViewGroup) for (j in 0 until view.childCount) pending.add(view.getChildAt(j))
            }
            segmentWidth = maxOf(segmentWidth, textWidth + 24f * density)
        }
        val page = tabs.parent as? ViewGroup ?: return
        val input = page.findViewById<View>(page.biliId("danmaku_input_parent")) ?: return
        val start = (8f * density).roundToInt()
        val available = (input.left - start - 8f * density).roundToInt()
        if (available <= 0) return
        val width = (segmentWidth * count).roundToInt().coerceAtMost(available)
        if (params.width != width || params.marginStart != start) {
            params.width = width
            params.marginStart = start
            appliedWidth = width
            tabs.layoutParams = params
        }
        if (tabs.background !== base) tabs.background = base
        shadow.update(config, dark)
        selected.surfaceColor = if (dark) 0xff777781.toInt() else Color.WHITE
        val background = if (dark) 0xff17181a.toInt() else Color.WHITE
        for (glass in listOf(base, selected)) {
            glass.backdropBaseColor = background
            glass.update(config, dark, source)
            if (source.isDirty) glass.refreshBackdrop()
        }
    }

    fun restore() {
        shadow.restore()
        if (tabs.background === base) tabs.background = originalBackground
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicator", originalIndicator)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorGravity", originalIndicatorGravity)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorHeight", originalIndicatorHeight)
        XposedHelpers.callMethod(tabs, "setTabIndicatorFullWidth", originalFullWidth)
        XposedHelpers.callMethod(tabs, "setTabMode", originalMode)
        XposedHelpers.callMethod(tabs, "setTabGravity", originalGravity)
        if (params.width == appliedWidth) params.width = originalWidth
        params.marginStart = originalStart
        if (bias.getFloat(params) == 0f) bias.setFloat(params, originalBias)
        tabs.layoutParams = params
        base.release(); selected.release()
    }
}
