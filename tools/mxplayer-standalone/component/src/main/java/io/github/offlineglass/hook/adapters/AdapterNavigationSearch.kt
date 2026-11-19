package io.github.offlineglass.hook.adapters

import android.view.View
import android.view.ViewGroup

internal object AdapterNavigationSearch {
    fun findFirst(root: View, predicate: (ViewGroup) -> Boolean): ViewGroup? {
        val stack = ArrayDeque<Pair<View, Int>>()
        stack += root to 0
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 4_000) {
            val (view, depth) = stack.removeLast()
            if (view is ViewGroup && depth <= 14 && predicate(view)) return view
            if (view is ViewGroup && depth < 16) {
                for (index in view.childCount - 1 downTo 0) {
                    stack += view.getChildAt(index) to (depth + 1)
                }
            }
        }
        return null
    }

    fun resourceEntryName(view: View): String? = runCatching {
        if (view.id == View.NO_ID) null else view.resources.getResourceEntryName(view.id)
    }.getOrNull()
}
