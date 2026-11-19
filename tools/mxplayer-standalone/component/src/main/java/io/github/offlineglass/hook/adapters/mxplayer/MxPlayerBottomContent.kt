package io.github.offlineglass.hook.adapters.mxplayer

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Release MX's opaque footer space while retaining native tab geometry. */
internal class MxPlayerBottomContent {
    private var source = WeakReference<ViewGroup>(null)
    private var originalTopMargin = 0
    private var appliedTopMargin: Int? = null
    private val dividerAlphas = WeakHashMap<View, Float>()

    fun update(row: ViewGroup?, enabled: Boolean): Boolean {
        val parent = row?.parent as? LinearLayout
        val params = row?.layoutParams as? LinearLayout.LayoutParams
        if (!enabled || row == null || !row.isAttachedToWindow ||
            row.visibility != View.VISIBLE || row.height <= 0 || parent == null || params == null ||
            parent.orientation != LinearLayout.VERTICAL ||
            AdapterNavigationSearch.resourceEntryName(parent) != "toolbar_activity_layout"
        ) {
            return restore()
        }
        if (source.get() !== row) {
            restore()
            source = WeakReference(row)
            originalTopMargin = params.topMargin
        } else if (params.topMargin != appliedTopMargin && params.topMargin != originalTopMargin) {
            // A native layout/theme update replaced the margin while active.
            originalTopMargin = params.topMargin
        }

        // In MX's vertical weighted layout, height + topMargin used to reserve
        // the native footer. Cancel only its height: the page grows underneath
        // the glass, while the source keeps the same measured size and bottom
        // position for snapshots, native selection and controller callbacks.
        val margin = originalTopMargin - row.height
        appliedTopMargin = margin
        val changed = params.topMargin != margin
        if (params.topMargin != margin) {
            params.topMargin = margin
            row.layoutParams = params
        }
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            if (AdapterNavigationSearch.resourceEntryName(child) == "bottomTabDivider") {
                dividerAlphas.putIfAbsent(child, child.alpha)
                if (child.alpha != 0f) child.alpha = 0f
            }
        }
        return changed
    }

    fun restore(): Boolean {
        var changed = false
        source.get()?.let { row ->
            val params = row.layoutParams as? LinearLayout.LayoutParams
            if (params != null && params.topMargin == appliedTopMargin) {
                params.topMargin = originalTopMargin
                row.layoutParams = params
                changed = true
            }
        }
        source.clear()
        appliedTopMargin = null
        dividerAlphas.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
        dividerAlphas.clear()
        return changed
    }
}
