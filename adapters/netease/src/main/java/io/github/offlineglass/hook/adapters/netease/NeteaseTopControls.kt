package io.github.offlineglass.hook.adapters.netease

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.LinkedHashMap

/** Reversible native layout changes; labels and click handlers stay native. */
internal class NeteaseTopControls(private val title: View) {
    private class Saved(val view: View) {
        val params = copyParams(view.layoutParams)
        val padding = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val minimumWidth = view.minimumWidth
        val x = view.translationX
        val y = view.translationY
        val scaleX = view.scaleX
        val scaleY = view.scaleY
        val visibility = view.visibility
        val fillViewport = (view as? HorizontalScrollView)?.isFillViewport
        val gravity = (view as? LinearLayout)?.gravity
    }
    private val saved = LinkedHashMap<View, Saved>()
    private val centered = HashMap<ImageView, Drawable>()
    private val centeredGeometry = HashMap<ImageView, List<Int>>()
    private var tabs: HorizontalScrollView? = null
    private var insetApplied = false
    private val nativeState = ArrayList<Pair<Field, Any?>>()
    private var applyNativeMode: Method? = null
    private val positionScratch = IntArray(2)
    private val scrollOriginScratch = IntArray(2)

    private fun find(name: String): View? = title.findViewById(
        title.resources.getIdentifier(name, "id", title.context.packageName))
    private fun remember(view: View) = saved.getOrPut(view) { Saved(view) }

    fun alignMenuIcon() = centerInk(find("menu_icon") as? ImageView, true)

    fun update() {
        alignMenuIcon()
        centerInk(find("iv_custom_theme_icon") as? ImageView, false)
        val scroll = find("tl_custom_theme") as? HorizontalScrollView ?: return
        val strip = scroll.getChildAt(0) as? LinearLayout ?: return
        filterCategories(strip)
        val density = title.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density + .5f).toInt()
        if (tabs !== scroll) { tabs = scroll; insetApplied = false }
        if (!insetApplied) {
            val original = remember(scroll)
            remember(strip)
            for (index in 0 until strip.childCount) remember(strip.getChildAt(index))
            configureFixedTabs(scroll)
            val params = copyParams(original.params) as? LinearLayout.LayoutParams ?: return
            // 7dp aligns with the capsule; another 12dp is real inner space.
            // Keep that space outside MusicTabLayout's custom width calculation.
            params.leftMargin += px(19)
            params.rightMargin += px(19)
            params.height = px(NeteaseTopBarMetrics.HEIGHT_DP)
            params.gravity = Gravity.CENTER_VERTICAL
            scroll.layoutParams = params
            // MusicTabLayout forces its strip to viewport width in onMeasure;
            // padding belongs on the strip, or the right end is clipped twice.
            scroll.setPadding(0, original.padding[1], 0, original.padding[3])
            scroll.isFillViewport = true
            remember(strip)
            strip.layoutParams = copyParams(strip.layoutParams).apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
            strip.setPadding(0, strip.paddingTop, 0, strip.paddingBottom)
            strip.gravity = Gravity.CENTER
            insetApplied = true
        }
        for (index in 0 until strip.childCount) {
            val child = strip.getChildAt(index)
            if (!child.javaClass.name.endsWith("MusicTabLayout\$TabView")) continue
            val params = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            val padding = px(NeteaseTopBarMetrics.TAB_PADDING_DP)
            if (params.width == ViewGroup.LayoutParams.WRAP_CONTENT && params.weight == 0f &&
                params.leftMargin == 0 && params.rightMargin == 0 &&
                child.paddingLeft == padding && child.paddingRight == padding) continue
            remember(child)
            child.minimumWidth = 0
            child.setPadding(padding, child.paddingTop, padding, child.paddingBottom)
            child.layoutParams = LinearLayout.LayoutParams(params).apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
                leftMargin = 0
                rightMargin = 0
            }
        }
        fitTextBounds(scroll, strip, density)
    }

    private fun fitTextBounds(scroll: HorizontalScrollView, strip: LinearLayout, density: Float) {
        fun label(view: View): TextView? {
            if (view is TextView && view.text.isNotEmpty()) return view
            if (view is ViewGroup) for (index in 0 until view.childCount)
                label(view.getChildAt(index))?.let { return it }
            return null
        }
        val labels = (0 until strip.childCount).map { strip.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE }.mapNotNull(::label)
        if (labels.isEmpty() || strip.width == 0) return
        fun localLeft(view: View): Float {
            var current = view
            var x = 0f
            while (current !== strip) {
                val parent = current.parent as? View ?: break
                x += current.left - parent.scrollX
                current = parent
            }
            return x
        }
        val inkLeft = labels.minOf { localLeft(it) }
        val inkRight = labels.maxOf { localLeft(it) + it.width }
        if (inkRight <= inkLeft) return
        fun center(view: View?): Float? {
            view ?: return null
            view.getLocationInWindow(positionScratch)
            return positionScratch[0] + view.width / 2f
        }
        val left = center(find("menu_icon_container")) ?: return
        val right = center(find("iv_custom_theme_icon")) ?: return
        val diameter = minOf(title.height - 6f * density, NeteaseTopBarMetrics.HEIGHT_DP * density)
        val inset = (NeteaseTopBarMetrics.GAP_DP + NeteaseTopBarMetrics.CONTENT_INSET_DP) * density
        val start = left + diameter / 2f + inset
        val end = right - diameter / 2f - inset
        val scale = ((end - start) / (inkRight - inkLeft)).coerceIn(.7f, 1f)
        scroll.getLocationInWindow(scrollOriginScratch)
        val nativeLeft = scrollOriginScratch[0] + strip.left - scroll.scrollX
        val projectedCenter = nativeLeft + strip.pivotX + ((inkLeft + inkRight) / 2f - strip.pivotX) * scale
        val original = remember(strip)
        strip.scaleX = original.scaleX * scale
        strip.scaleY = original.scaleY * scale
        strip.translationX = (start + end) / 2f - projectedCenter
    }

    private fun filterCategories(strip: LinearLayout) {
        // Native campaign slots may wrap TabView or render only an image.
        // Filter the strip's slots, without depending on a concrete child class.
        val slots = (0 until strip.childCount).map(strip::getChildAt)
        val visible = NeteaseHomeCategories.visibleSlots(slots.map(::categoryLabel)) ?: return
        slots.forEachIndexed { index, child ->
            val original = remember(child)
            val visibility = if (visible[index]) original.visibility else View.GONE
            if (child.visibility != visibility) child.visibility = visibility
        }
    }

    private fun categoryLabel(view: View): String? {
        if (view is TextView) return view.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (view is ViewGroup) for (index in 0 until view.childCount)
            categoryLabel(view.getChildAt(index))?.let { return it }
        return null
    }

    private fun centerInk(view: ImageView?, alignParent: Boolean) {
        view ?: return
        val drawable = view.drawable ?: return
        val parent = view.parent as? View
        val geometry = listOf(view.width, view.height, view.left, view.top, parent?.width ?: 0, parent?.height ?: 0)
        if (view.width <= 0 || view.height <= 0 || drawable.bounds.isEmpty ||
            centered[view] === drawable && centeredGeometry[view] == geometry) return
        val old = remember(view)
        runCatching {
            val bounds = drawable.copyBounds()
            val width = bounds.width().coerceAtMost(256)
            val height = bounds.height().coerceAtMost(256)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.scale(width.toFloat() / bounds.width(), height.toFloat() / bounds.height())
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                drawable.draw(canvas)
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                var left = width; var right = -1; var top = height; var bottom = -1
                for (y in 0 until height) for (x in 0 until width) {
                    if (pixels[y * width + x] ushr 24 > 24) {
                        left = minOf(left, x); right = maxOf(right, x)
                        top = minOf(top, y); bottom = maxOf(bottom, y)
                    }
                }
                if (right >= left && bottom >= top) {
                    val point = floatArrayOf(bounds.left + (left + right + 1f) * bounds.width() / (2f * width),
                        bounds.top + (top + bottom + 1f) * bounds.height() / (2f * height))
                    view.imageMatrix.mapPoints(point)
                    val centerX = if (alignParent && parent != null) parent.width / 2f - view.left else view.width / 2f
                    val centerY = if (alignParent && parent != null) parent.height / 2f - view.top else view.height / 2f
                    view.translationX = old.x + centerX - view.paddingLeft - point[0]
                    view.translationY = old.y + centerY - view.paddingTop - point[1]
                }
                centered[view] = drawable
                centeredGeometry[view] = geometry
            } finally { bitmap.recycle() }
        }.onFailure { Log.w("LiquidTabTopBar", "Native icon alignment unavailable", it) }
    }

    fun restore() {
        val scroll = tabs
        if (scroll != null) runCatching { nativeState.forEach { (field, value) -> field.set(scroll, value) } }
        saved.values.toList().asReversed().forEach { state ->
            state.view.apply {
                layoutParams = copyParams(state.params)
                setPadding(state.padding[0], state.padding[1], state.padding[2], state.padding[3])
                minimumWidth = state.minimumWidth
                translationX = state.x; translationY = state.y
                scaleX = state.scaleX; scaleY = state.scaleY
                visibility = state.visibility
                if (this is HorizontalScrollView && state.fillViewport != null) isFillViewport = state.fillViewport
                if (this is LinearLayout && state.gravity != null) gravity = state.gravity
            }
        }
        if (scroll != null) runCatching { applyNativeMode?.invoke(scroll) }
        nativeState.clear(); applyNativeMode = null
        saved.clear(); centered.clear(); centeredGeometry.clear(); tabs = null; insetApplied = false
    }

    private fun configureFixedTabs(scroll: HorizontalScrollView) {
        runCatching {
            val type = generateSequence(scroll.javaClass as Class<*>?) { it.superclass }
                .first { it.name == "com.netease.cloudmusic.theme.ui.tab.MusicTabLayout" }
            val fields = listOf("mode", "tabGravity", "requestedTabMinWidth",
                "isUseNewMarginBetweenTab", "isUseNoteMarginBetweenTab")
                .map { type.getDeclaredField(it).apply { isAccessible = true } }
            val restore = type.getDeclaredMethod("applyModeAndGravity").apply { isAccessible = true }
            nativeState += fields.map { it to it.get(scroll) }
            applyNativeMode = restore
            // Its scrollable mode reasserts the old minimum width during measure.
            XposedHelpers.callMethod(scroll, "setIsUseNewMarginBetweenTab", false, 0)
            XposedHelpers.callMethod(scroll, "setIsUseNoteMarginBetweenTab", false)
            XposedHelpers.callMethod(scroll, "setTabMinWidth", 0)
            XposedHelpers.callMethod(scroll, "setTabMode", 1)
            XposedHelpers.callMethod(scroll, "setTabGravity", 1)
        }.onFailure { Log.w("LiquidTabTopBar", "Native fixed tab mode unavailable", it) }
    }

    companion object {
        private fun copyParams(params: ViewGroup.LayoutParams): ViewGroup.LayoutParams = when (params) {
            is LinearLayout.LayoutParams -> LinearLayout.LayoutParams(params)
            is FrameLayout.LayoutParams -> FrameLayout.LayoutParams(params)
            is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(params)
            else -> ViewGroup.LayoutParams(params)
        }
    }
}
