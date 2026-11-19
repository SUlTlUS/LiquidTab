package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Single-layer adaptive glass capsule for the playback detail TabLayout.
 * Keeps TabLayout in scrollable mode, strips host minimum widths and wide tab
 * padding, and sizes the capsule from the sum of visible tabs instead of
 * TabLayout's stretched strip measurement.
 */
internal class BilibiliPlaybackTabs(private val tabs: ViewGroup) {
    private val initialParams = tabs.layoutParams as ViewGroup.MarginLayoutParams
    private val originalWidth = initialParams.width
    private val originalStart = initialParams.marginStart
    private val bias = initialParams.javaClass.getField("horizontalBias")
    private val originalBias = bias.getFloat(initialParams)
    private val originalBackground = tabs.background
    private val originalMode = XposedHelpers.callMethod(tabs, "getTabMode") as Int
    private val originalGravity = XposedHelpers.callMethod(tabs, "getTabGravity") as Int
    private val originalIndicator = XposedHelpers.callMethod(tabs, "getTabSelectedIndicator") as? Drawable
    private val setIndicatorMethod = runCatching {
        tabs.javaClass.getMethod("setSelectedTabIndicator", Drawable::class.java)
    }.getOrNull()
    private val liftedIndicator = originalIndicator?.let { LiftedIndicatorDrawable(tabs, it, INDICATOR_LIFT_DP) }
    private val tabSnapshots = WeakHashMap<View, TabSnapshot>()
    private val base = BilibiliTopBarGlass(tabs).apply {
        outerShadowEnabled = false
        cornerRadiusDp = 20f
        inputSurface = true
        verticalInsetDp = CAPSULE_VERTICAL_INSET_DP
    }
    private var appliedWidth = -1
    private val shadow = BilibiliPlaybackShadow(tabs)

    init {
        if (originalMode != MODE_SCROLLABLE) {
            XposedHelpers.callMethod(tabs, "setTabMode", MODE_SCROLLABLE)
        }
        if (originalGravity == GRAVITY_CENTER) {
            XposedHelpers.callMethod(tabs, "setTabGravity", GRAVITY_START)
        }
        liftedIndicator?.let { setIndicatorMethod?.invoke(tabs, it) }
        bias.setFloat(initialParams, 0f)
    }

    fun update(config: GlassConfig, dark: Boolean, source: View) {
        val strip = tabs.getChildAt(0) as? ViewGroup ?: return
        val count = strip.childCount
        if (count == 0) return
        val density = tabs.resources.displayMetrics.density
        val innerPadPx = (TAB_INNER_HORIZONTAL_PADDING_DP * density).roundToInt()
        val outerPadPx = (EDGE_TAB_OUTER_PADDING_DP * density).roundToInt()
        val heightSpec = View.MeasureSpec.makeMeasureSpec(
            (tabs.height - tabs.paddingTop - tabs.paddingBottom).coerceAtLeast(0),
            if (tabs.height > 0) View.MeasureSpec.EXACTLY else View.MeasureSpec.UNSPECIFIED,
        )

        val visibleIndices = (0 until count).filter { strip.getChildAt(it).visibility != View.GONE }
        if (visibleIndices.isEmpty()) return
        val firstVisibleIndex = visibleIndices.first()
        val lastVisibleIndex = visibleIndices.last()

        var contentTabsWidth = 0
        for (i in visibleIndices) {
            val tabView = strip.getChildAt(i)
            tabSnapshots.getOrPut(tabView) {
                TabSnapshot(
                    minimumWidth = tabView.minimumWidth,
                    paddingLeft = tabView.paddingLeft,
                    paddingTop = tabView.paddingTop,
                    paddingRight = tabView.paddingRight,
                    paddingBottom = tabView.paddingBottom,
                )
            }
            val desiredLeft = if (i == firstVisibleIndex) outerPadPx else innerPadPx
            val desiredRight = if (i == lastVisibleIndex) outerPadPx else innerPadPx
            var remeasure = false
            if (tabView.minimumWidth != 0) {
                tabView.minimumWidth = 0
                remeasure = true
            }
            if (tabView.paddingLeft != desiredLeft || tabView.paddingRight != desiredRight) {
                tabView.setPadding(desiredLeft, tabView.paddingTop, desiredRight, tabView.paddingBottom)
                remeasure = true
            }
            val lp = tabView.layoutParams as? LinearLayout.LayoutParams
            if (lp != null && (lp.width != ViewGroup.LayoutParams.WRAP_CONTENT || lp.weight != 0f)) {
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.weight = 0f
                tabView.layoutParams = lp
                remeasure = true
            }
            if (remeasure || tabView.measuredWidth <= 0 || tabView.isLayoutRequested) {
                tabView.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    heightSpec,
                )
            }
            if (tabView.measuredWidth <= 0) return
            contentTabsWidth += tabView.measuredWidth + (lp?.leftMargin ?: 0) + (lp?.rightMargin ?: 0)
        }
        // Do not read strip.measuredWidth: TabLayout.onMeasure stretches strip to tabs.measuredWidth.
        // Keeping outer padding on the edge TabViews instead of tabs leaves tabs with zero horizontal
        // padding so TabLayout.onMeasure never creates phantom scroll range on tab switch.
        val intrinsicStripWidth = contentTabsWidth + strip.paddingLeft + strip.paddingRight

        val page = tabs.parent as? ViewGroup ?: return
        val input = page.findViewById<View>(page.biliId("danmaku_input_parent")) ?: return
        val start = (ROW_EDGE_GAP_DP * density).roundToInt()
        val available = (input.left - start - ROW_EDGE_GAP_DP * density).roundToInt()
        if (available <= 0) return

        val layout = computeAdaptiveLayout(
            stripWidth = intrinsicStripWidth,
            tabsPaddingHorizontal = tabs.paddingLeft + tabs.paddingRight,
            availableWidth = available,
        ) ?: return

        if (!layout.overflows && tabs.scrollX != 0) {
            tabs.scrollTo(0, 0)
        }
        val params = tabs.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val biasChanged = runCatching { bias.getFloat(params) != 0f }.getOrDefault(false)
        if (biasChanged) runCatching { bias.setFloat(params, 0f) }
        if (params.width != layout.width || params.marginStart != start || biasChanged) {
            params.width = layout.width
            params.marginStart = start
            appliedWidth = layout.width
            tabs.layoutParams = params
        }
        if (tabs.background !== base) tabs.background = base
        shadow.update(config, dark)
        base.backdropBaseColor = if (dark) 0xff17181a.toInt() else Color.WHITE
        base.update(config, dark, source)
        if (source.isDirty) base.refreshBackdrop()
    }

    fun restore() {
        shadow.restore()
        if (tabs.background === base) tabs.background = originalBackground
        if (liftedIndicator != null) {
            setIndicatorMethod?.invoke(tabs, originalIndicator)
        }
        XposedHelpers.callMethod(tabs, "setTabMode", originalMode)
        XposedHelpers.callMethod(tabs, "setTabGravity", originalGravity)
        tabSnapshots.forEach { (tabView, saved) ->
            tabView.minimumWidth = saved.minimumWidth
            tabView.setPadding(saved.paddingLeft, saved.paddingTop, saved.paddingRight, saved.paddingBottom)
        }
        tabSnapshots.clear()
        val params = tabs.layoutParams as? ViewGroup.MarginLayoutParams
        if (params != null) {
            if (params.width == appliedWidth) params.width = originalWidth
            params.marginStart = originalStart
            if (runCatching { bias.getFloat(params) == 0f }.getOrDefault(false)) {
                runCatching { bias.setFloat(params, originalBias) }
            }
            tabs.layoutParams = params
        }
        base.release()
    }

    private data class TabSnapshot(
        val minimumWidth: Int,
        val paddingLeft: Int,
        val paddingTop: Int,
        val paddingRight: Int,
        val paddingBottom: Int,
    )

    /** Lifts TabLayout's native underline indicator into the inset glass capsule. */
    private class LiftedIndicatorDrawable(
        private val tabs: View,
        private val delegate: Drawable,
        private val liftDp: Float,
    ) : Drawable() {
        override fun onBoundsChange(bounds: Rect) {
            delegate.bounds = bounds
        }

        override fun draw(canvas: Canvas) {
            val current = bounds
            if (current.isEmpty) return
            val lift = liftDp * tabs.resources.displayMetrics.density
            val save = canvas.save()
            canvas.translate(0f, -lift)
            delegate.bounds = current
            delegate.draw(canvas)
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) {
            delegate.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            delegate.colorFilter = colorFilter
        }

        override fun setTint(tintColor: Int) {
            delegate.setTint(tintColor)
        }

        override fun setTintList(tint: ColorStateList?) {
            delegate.setTintList(tint)
        }

        override fun setTintMode(tintMode: PorterDuff.Mode?) {
            delegate.setTintMode(tintMode)
        }

        override fun isStateful(): Boolean = delegate.isStateful

        override fun setState(stateSet: IntArray): Boolean = delegate.setState(stateSet)

        override fun getIntrinsicWidth(): Int = delegate.intrinsicWidth

        override fun getIntrinsicHeight(): Int = delegate.intrinsicHeight

        override fun getPadding(padding: Rect): Boolean = delegate.getPadding(padding)

        override fun mutate(): Drawable {
            delegate.mutate()
            return this
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    internal data class AdaptiveLayout(
        val width: Int,
        val overflows: Boolean,
    )

    companion object {
        private const val MODE_SCROLLABLE = 0
        private const val GRAVITY_CENTER = 1
        private const val GRAVITY_START = 2
        private const val ROW_EDGE_GAP_DP = 8f
        private const val TAB_INNER_HORIZONTAL_PADDING_DP = 10f
        private const val EDGE_TAB_OUTER_PADDING_DP = 14f
        private const val CAPSULE_VERTICAL_INSET_DP = 4f
        private const val INDICATOR_LIFT_DP = 6f

        internal fun computeAdaptiveLayout(
            stripWidth: Int,
            tabsPaddingHorizontal: Int,
            availableWidth: Int,
        ): AdaptiveLayout? {
            if (stripWidth <= 0 || availableWidth <= 0) return null
            val desiredWidth = stripWidth + tabsPaddingHorizontal.coerceAtLeast(0)
            val width = desiredWidth.coerceAtMost(availableWidth)
            return AdaptiveLayout(
                width = width,
                overflows = desiredWidth > availableWidth,
            )
        }
    }
}
