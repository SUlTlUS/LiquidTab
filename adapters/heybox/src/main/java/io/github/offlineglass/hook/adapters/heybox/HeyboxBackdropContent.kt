package io.github.offlineglass.hook.adapters.heybox

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.RelativeLayout
import android.widget.ScrollView
import java.util.WeakHashMap

/** Extend only the verified native content frame; never walk RecyclerView item subtrees. */
internal class HeyboxBackdropContent(
    private val scene: ViewGroup, private val row: ViewGroup, private val content: ViewGroup,
) {
    private data class LayoutLease(
        val params: RelativeLayout.LayoutParams, val above: Int, val alignBottom: Int,
        val bottomMargin: Int, val height: Int,
    )
    private var layout: LayoutLease? = null
    private val paddings = WeakHashMap<ViewGroup, HeyboxOverlayPadding>()
    private var lastProbe = 0L
    private var lastSelection = -1
    private var lastFooter = -1

    fun update(footer: Int, selectedIndex: Int) {
        if (content.parent !== scene || row.parent !== scene || row.id == View.NO_ID) return
        val params = content.layoutParams as? RelativeLayout.LayoutParams ?: return
        var changed = false
        if (params.getRule(RelativeLayout.ABOVE) == row.id) {
            if (layout?.params !== params) {
                layout = LayoutLease(params, row.id, params.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM),
                    params.bottomMargin, params.height)
            }
            // The APK can size this frame as WRAP_CONTENT or MATCH_PARENT.
            // ABOVE always reserves the old footer, so remove that constraint
            // and let the page occupy the full viewport in either case.
            params.removeRule(RelativeLayout.ABOVE)
            params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            params.bottomMargin = 0
            content.layoutParams = params
            changed = true
            android.util.Log.i("LiquidTabHeybox", "extended fl_container behind glass; native row=${row.height}")
        }
        if (layout?.params !== params) return
        val now = SystemClock.uptimeMillis()
        if (!changed && selectedIndex == lastSelection && footer == lastFooter && now - lastProbe < 500L) return
        lastProbe = now
        lastSelection = selectedIndex
        lastFooter = footer
        // Only outer scrolling containers receive a footer. Stop before their feed items.
        val pending = ArrayDeque<Pair<View, Int>>()
        pending += content to 0
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 192) {
            val (view, depth) = pending.removeFirst()
            if (view !is ViewGroup || !view.isShown) continue
            val scrolling = verticalScroller(view)
            if (scrolling == true) {
                val lease = paddings.getOrPut(view) { HeyboxOverlayPadding(view.paddingBottom, view.clipToPadding) }
                val desired = lease.update(view.paddingBottom, footer)
                if (view.paddingBottom != desired) {
                    view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, desired)
                    changed = true
                }
                if (view.clipToPadding) { view.clipToPadding = false; changed = true }
            } else if (scrolling == null && depth < 8) {
                for (i in 0 until view.childCount) pending += view.getChildAt(i) to depth + 1
            }
        }
        if (changed) scene.postInvalidateOnAnimation()
    }

    fun restore() {
        layout?.let { lease ->
            if (content.layoutParams === lease.params && lease.params.getRule(RelativeLayout.ABOVE) == 0 &&
                lease.params.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM) == RelativeLayout.TRUE) {
                lease.params.addRule(RelativeLayout.ABOVE, lease.above)
                if (lease.alignBottom == 0) lease.params.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                else lease.params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM, lease.alignBottom)
                if (lease.params.bottomMargin == 0) lease.params.bottomMargin = lease.bottomMargin
                if (lease.params.height == ViewGroup.LayoutParams.MATCH_PARENT) lease.params.height = lease.height
                content.layoutParams = lease.params
            }
        }
        layout = null
        paddings.forEach { (view, lease) ->
            if (view.paddingBottom == lease.applied) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, lease.nativePadding)
                view.clipToPadding = lease.originalClip
            }
        }
        paddings.clear()
        lastProbe = 0L
        lastSelection = -1
        lastFooter = -1
    }

    /** null: ordinary container; false: horizontal/unready scroller, whose items must be skipped. */
    private fun verticalScroller(view: ViewGroup): Boolean? {
        if (view is ScrollView || view is AbsListView) return true
        val types = generateSequence(view.javaClass as Class<*>?) { it.superclass }.map { it.name }.toSet()
        if ("androidx.core.widget.NestedScrollView" in types) return true
        if ("androidx.recyclerview.widget.RecyclerView" !in types) return null
        return runCatching {
            val manager = view.javaClass.getMethod("getLayoutManager").invoke(view) ?: return false
            manager.javaClass.getMethod("canScrollVertically").invoke(manager) == true
        }.getOrDefault(false)
    }
}
