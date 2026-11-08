package io.github.offlineglass.hook.adapters.miyoushe

import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import java.util.WeakHashMap

/** Extend the fragment behind the glass; retain room to scroll its last item above it. */
internal class MiyousheBottomContent(private val body: ViewGroup) {
    private var margin: Margin? = null
    private val paddings = WeakHashMap<View, Padding>()

    fun update(enabled: Boolean, footer: Int): Boolean {
        if (!enabled) return restore()
        var changed = false
        val params = body.layoutParams as? ViewGroup.MarginLayoutParams
        if (params != null && params.bottomMargin != 0) {
            margin = Margin(params, params.bottomMargin)
            params.bottomMargin = 0
            body.layoutParams = params
            changed = true
        }
        val stack = ArrayDeque<View>()
        stack += body
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 2_500) {
            val view = stack.removeLast()
            if (!view.isShown) continue
            if (verticalScroller(view)) {
                var lease = paddings[view]
                if (lease == null || view.paddingBottom != lease.applied) {
                    lease = Padding(view.paddingBottom, view.clipToPaddingCompat())
                    paddings[view] = lease
                }
                val desired = lease.original + footer
                if (view.paddingBottom != desired) {
                    lease.applied = desired
                    view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, desired)
                    (view as? ViewGroup)?.clipToPadding = false
                    changed = true
                }
                // An outer vertical scroller owns the footer for its contents;
                // nested lists must not receive the same space a second time.
                continue
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) stack += view.getChildAt(i)
        }
        return changed
    }

    fun restore(): Boolean {
        var changed = false
        margin?.let {
            if (body.layoutParams === it.params && it.params.bottomMargin == 0) {
                it.params.bottomMargin = it.original
                body.layoutParams = it.params
                changed = true
            }
        }
        margin = null
        paddings.forEach { (view, lease) ->
            if (view.paddingBottom == lease.applied) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, lease.original)
                (view as? ViewGroup)?.clipToPadding = lease.clip
                changed = true
            }
        }
        paddings.clear()
        return changed
    }

    private fun verticalScroller(view: View): Boolean {
        if (view is ScrollView) return true
        val classes = generateSequence(view.javaClass as Class<*>?) { it.superclass }.map { it.name }.toSet()
        if ("androidx.core.widget.NestedScrollView" in classes) return true
        if ("androidx.recyclerview.widget.RecyclerView" !in classes) return false
        return runCatching {
            val manager = view.javaClass.getMethod("getLayoutManager").invoke(view) ?: return false
            manager.javaClass.getMethod("canScrollVertically").invoke(manager) == true
        }.getOrDefault(false)
    }

    private fun View.clipToPaddingCompat(): Boolean = (this as? ViewGroup)?.clipToPadding ?: true
    private data class Margin(val params: ViewGroup.MarginLayoutParams, val original: Int)
    private data class Padding(val original: Int, val clip: Boolean, var applied: Int = original)
}
