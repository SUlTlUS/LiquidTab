package io.github.offlineglass.hook.adapters.taptap

import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.ImageView
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import java.lang.reflect.Method

internal object TaptapNativeViews {
    const val ROW_CLASS = "com.taptap.other.basic.impl.ui.HomeBottomBar"
    const val SCENE_CLASS = "com.taptap.other.basic.impl.ui.home.main.HomeContentWidget"
    private const val ITEM_CLASS = "com.taptap.other.basic.impl.ui.home.bottombar.HomeBottomItemView"
    private const val ANIMATED_CLASS = "com.taptap.other.basic.impl.ui.home.HomeBottomAnimationItemView"

    fun bind(row: ViewGroup): Binding? = runCatching {
        if (row.javaClass.name != ROW_CLASS ||
            AdapterNavigationSearch.resourceEntryName(row) != "tb_layout_home_bottom_bar") return null
        val scene = row.parent as? RelativeLayout ?: return null
        if (scene.javaClass.name != SCENE_CLASS) return null
        val pager = (0 until scene.childCount).map(scene::getChildAt).singleOrNull {
            AdapterNavigationSearch.resourceEntryName(it) == "tb_layout_home_fragments"
        } as? ViewGroup ?: return null
        val routesGetter = row.javaClass.getMethod("getTabUris")
            .takeIf { it.parameterCount == 0 && List::class.java.isAssignableFrom(it.returnType) } ?: return null
        val currentGetter = row.javaClass.getMethod("getCurrentTab")
            .takeIf { it.parameterCount == 0 && it.returnType == String::class.java } ?: return null
        val routes = (routesGetter.invoke(row) as? List<*>)?.map { it as? String ?: return null } ?: return null
        val items = (0 until row.childCount).map(row::getChildAt)
        if (!TaptapTabs.valid(routes, items.map { it.tag as? String })) return null
        if (items.any { it.javaClass.name !in setOf(ITEM_CLASS, ANIMATED_CLASS) }) return null
        val labels = items.map { label(it) ?: return null }
        Binding(row, scene, pager, routes, items, labels, currentGetter)
    }.getOrNull()

    private fun label(item: View): TextView? {
        val labels = ArrayList<TextView>()
        fun visit(view: View, depth: Int) {
            if (view is TextView && view.text.isNotBlank()) labels += view
            if (view is ViewGroup && depth < 3) for (i in 0 until view.childCount) visit(view.getChildAt(i), depth + 1)
        }
        visit(item, 0)
        // Badge text is above the title. Both shipped item types put the title at the bottom.
        return labels.maxByOrNull { it.bottom }
    }

    /** Fit the painted image/Lottie, not the full-width native touch target. */
    fun artworkBounds(item: View, labelTop: Int): RectF? {
        if (item.width <= 0 || labelTop <= 0) return null
        var largest: RectF? = null
        fun visit(view: View, depth: Int) {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f) return
            if (view is ImageView && view.drawable != null) {
                val bounds = RectF(view.drawable.bounds)
                if (!bounds.isEmpty) {
                    view.imageMatrix.mapRect(bounds)
                    bounds.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
                    val matrix = Matrix()
                    view.transformMatrixToGlobal(matrix)
                    item.transformMatrixToLocal(matrix)
                    matrix.mapRect(bounds)
                    if (bounds.intersect(0f, 0f, item.width.toFloat(), labelTop.toFloat()) &&
                        bounds.width() * bounds.height() > (largest?.let { it.width() * it.height() } ?: 0f)) {
                        largest = bounds
                    }
                }
            }
            if (view is ViewGroup && depth < 5) for (i in 0 until view.childCount) visit(view.getChildAt(i), depth + 1)
        }
        visit(item, 0)
        return largest ?: run {
            // Custom-drawn artwork occupies the centered band above the native label.
            val width = minOf(item.width, labelTop).toFloat()
            RectF((item.width - width) / 2f, 0f, (item.width + width) / 2f, labelTop.toFloat())
        }
    }

    class Binding(
        val row: ViewGroup, val scene: RelativeLayout, val pager: ViewGroup,
        val routes: List<String>, val items: List<View>, val labels: List<TextView>,
        private val currentGetter: Method,
    ) {
        fun selected(): Int? = TaptapTabs.selected(routes,
            runCatching { currentGetter.invoke(row) as? String }.getOrNull())
        fun ready(): Boolean = row.width > 0 && row.height > 0 && selected() != null &&
            items.all { it.width > 0 && it.height > 0 && it.isShown && it.isClickable } &&
            labels.all { it.height > 0 }
        fun matches(): Boolean = row.childCount == items.size && items.indices.all {
            row.getChildAt(it) === items[it] && items[it].tag == routes[it]
        }
    }
}
