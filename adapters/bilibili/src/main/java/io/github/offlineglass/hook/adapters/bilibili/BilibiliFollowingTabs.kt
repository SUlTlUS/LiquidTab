package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import kotlin.math.roundToInt

/** Compact the real two-tab MediatorTabLayout; its own indicator owns motion. */
internal class BilibiliFollowingTabs(private val bar: ViewGroup, private val tabs: ViewGroup) {
    private val params = bar.layoutParams
    private val originalWidth = params.width
    private val originalHeight = params.height
    private val tabParams = tabs.layoutParams
    private val originalTabHeight = tabParams.height
    private val originalMinHeight = tabs.minimumHeight
    private val originalPadding = intArrayOf(tabs.paddingLeft, tabs.paddingTop, tabs.paddingRight, tabs.paddingBottom)
    private var appliedWidth = -1
    private val originalMode = XposedHelpers.callMethod(tabs, "getTabMode") as Int
    private val originalGravity = XposedHelpers.callMethod(tabs, "getTabGravity") as Int
    private val originalIndicator = XposedHelpers.callMethod(tabs, "getTabSelectedIndicator") as? Drawable
    private val originalIndicatorGravity = XposedHelpers.callMethod(tabs, "getTabIndicatorGravity") as Int
    private val originalFullWidth = XposedHelpers.callMethod(tabs, "isTabIndicatorFullWidth") as Boolean
    private val heightField = generateSequence(tabs.javaClass as Class<*>?) { it.superclass }
        .mapNotNull { runCatching { it.getDeclaredField("tabIndicatorHeight").apply { isAccessible = true } }.getOrNull() }
        .first()
    private val originalIndicatorHeight = heightField.getInt(tabs)
    private val selected = BilibiliTopBarGlass(tabs).apply {
        cornerRadiusDp = 20f
        inputSurface = true
        horizontalInsetDp = 3f
    }

    init {
        XposedHelpers.callMethod(tabs, "setTabMode", 1)
        XposedHelpers.callMethod(tabs, "setTabGravity", 0)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicator", selected)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorGravity", 3)
        XposedHelpers.callMethod(tabs, "setTabIndicatorFullWidth", true)
    }

    fun update(config: GlassConfig, dark: Boolean, source: View?, recording: android.graphics.RenderNode?) {
        val strip = tabs.getChildAt(0) as? ViewGroup ?: return
        if (strip.childCount != 2) return
        val density = tabs.resources.displayMetrics.density
        val height = (36f * density).roundToInt()
        val inset = (3f * density).roundToInt()
        if (params.height != height) { params.height = height; bar.layoutParams = params }
        if (tabParams.height != height) { tabParams.height = height; tabs.layoutParams = tabParams }
        if (tabs.minimumHeight != 0) tabs.minimumHeight = 0
        if (tabs.paddingTop != inset || tabs.paddingBottom != inset) {
            tabs.setPadding(originalPadding[0], inset, originalPadding[2], inset)
        }
        // Native "video" expands to its sort label on selection. Reserve its
        // five-glyph/icon space up front so the base does not resize mid-slide.
        var segmentWidth = 100f * density
        for (i in 0 until strip.childCount) {
            val pending = ArrayDeque<View>()
            pending.add(strip.getChildAt(i))
            var textWidth = 0f
            var iconWidth = 0f
            while (pending.isNotEmpty()) {
                val view = pending.removeFirst()
                if (view is TextView && view.id == bar.biliId("dy_tv_title")) {
                    textWidth = view.paint.measureText(view.text.toString())
                }
                if (view.id == bar.biliId("dy_iv_sort") && view.visibility == View.VISIBLE) iconWidth = maxOf(view.width.toFloat(), 12f * density)
                if (view is ViewGroup) for (j in 0 until view.childCount) pending.add(view.getChildAt(j))
            }
            segmentWidth = maxOf(segmentWidth, textWidth + iconWidth + 28f * density)
        }
        val parent = bar.parent as? ViewGroup ?: return
        val margins = params as? ViewGroup.MarginLayoutParams
        val available = parent.width - (margins?.leftMargin ?: 0) - (margins?.rightMargin ?: 0)
        if (available > 0) {
            val width = (segmentWidth * 2).roundToInt().coerceAtMost(available)
            if (params.width != width) { params.width = width; appliedWidth = width; bar.layoutParams = params }
        }
        selected.surfaceColor = if (dark) 0xff777781.toInt() else Color.WHITE
        selected.backdropBaseColor = if (dark) 0xff17181a.toInt() else Color.WHITE
        selected.update(config, dark, source, recording)
        if (source?.isDirty == true) selected.refreshBackdrop()
    }

    fun restore() {
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicator", originalIndicator)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorGravity", originalIndicatorGravity)
        XposedHelpers.callMethod(tabs, "setSelectedTabIndicatorHeight", originalIndicatorHeight)
        XposedHelpers.callMethod(tabs, "setTabIndicatorFullWidth", originalFullWidth)
        XposedHelpers.callMethod(tabs, "setTabMode", originalMode)
        XposedHelpers.callMethod(tabs, "setTabGravity", originalGravity)
        if (params.width == appliedWidth) { params.width = originalWidth; bar.layoutParams = params }
        params.height = originalHeight
        bar.layoutParams = params
        tabParams.height = originalTabHeight
        tabs.layoutParams = tabParams
        tabs.minimumHeight = originalMinHeight
        tabs.setPadding(originalPadding[0], originalPadding[1], originalPadding[2], originalPadding[3])
        selected.release()
    }
}
