package io.github.offlineglass.hook.adapters.anigamer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec

/** Native phone navigation only. The host owns material; AH owns routes and acceptance. */
internal object AnigamerAdapter : TargetAdapter {
    override val key = "anigamer"
    override val ownsNavigationFinding = true
    override val ownsNavigationTap = true
    override val nativeSelectionReliable = true
    override val hasPerFrameScene = true
    override val preserveMeloXNativeSlotContent = true

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val row = AdapterNavigationSearch.findFirst(root) {
            it.isShown && it.width > 0 && it.height > 0 && AnigamerNativeNavigation.bind(it) != null
        } ?: return null
        return NavigationCandidate(row, AnigamerNativeNavigation.bind(row)?.items?.size ?: return null, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup) = AnigamerNativeNavigation.bind(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) = AnigamerNativeNavigation.bind(group)?.items?.size

    override fun dispatchNavigationTap(source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        val binding = AnigamerNativeNavigation.bind(source) ?: return false
        if (index !in binding.items.indices || !binding.items[index].isEnabled) return false
        // AH calls AnimadActivity.onTabSelected, including login/reselect checks, before committing.
        return runCatching {
            binding.view.javaClass.getMethod("setCurrentItem", Int::class.javaPrimitiveType).invoke(binding.view, index)
            true
        }.getOrDefault(false)
    }

    override fun createNavigationState(context: Context): AppNavigationState = AnigamerNavigationState()
}

internal data class AnigamerNativeNavigation(val view: ViewGroup, val items: List<View>) {
    fun selectedIndex(): Int? = runCatching {
        (view.javaClass.getMethod("getCurrentItem").invoke(view) as? Int)?.takeIf { it in items.indices }
    }.getOrNull()

    companion object {
        private const val CLASS = "com.aurelhubert.ahbottomnavigation.AHBottomNavigation"
        private val itemIds = setOf("bottom_navigation_container", "bottom_navigation_small_container")
        fun bind(view: ViewGroup?): AnigamerNativeNavigation? {
            if (view == null || view.javaClass.name != CLASS ||
                AdapterNavigationSearch.resourceEntryName(view) != "bottom_navigation") return null
            return runCatching {
                val count = view.javaClass.getMethod("getItemsCount").invoke(view) as? Int ?: return null
                if (count !in 2..5) return null
                view.javaClass.getMethod("getCurrentItem")
                view.javaClass.getMethod("setCurrentItem", Int::class.javaPrimitiveType)
                val row = AdapterNavigationSearch.findFirst(view) { group ->
                    group.childCount == count && (0 until count).all {
                        AdapterNavigationSearch.resourceEntryName(group.getChildAt(it)) in itemIds
                    }
                } ?: return null
                AnigamerNativeNavigation(view, (0 until count).map(row::getChildAt))
            }.getOrNull()
        }
    }
}

private class AnigamerNavigationState : AppNavigationState {
    private var source: ViewGroup? = null
    private var chrome: AnigamerBottomChrome? = null

    override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) {
        bind(source)
    }

    private fun bind(source: ViewGroup?) {
        if (this.source === source) return
        chrome?.restore()
        this.source = source
        chrome = source?.takeIf { AnigamerNativeNavigation.bind(it) != null }?.let(::AnigamerBottomChrome)
    }

    override fun meloXLabel(index: Int): String? {
        val item = AnigamerNativeNavigation.bind(source)?.items?.getOrNull(index) as? ViewGroup ?: return null
        return (0 until item.childCount).map(item::getChildAt).filterIsInstance<TextView>().firstOrNull {
            AdapterNavigationSearch.resourceEntryName(it) in setOf("bottom_navigation_item_title", "bottom_navigation_small_item_title")
        }?.text?.toString()
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int) =
        AnigamerNativeNavigation.bind(source)?.selectedIndex()?.takeIf { it in 0 until slotCount }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int) =
        AnigamerAdapter.dispatchNavigationTap(source, index, slotCount)

    override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
        density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
        bind(source)
        chrome?.update(host, enabled && host.isShown && source?.isShown == true, density)
    }

    override fun captureNavigation(source: ViewGroup, target: Bitmap): Boolean {
        val binding = AnigamerNativeNavigation.bind(source) ?: return false
        val row = binding.items.first().parent as? ViewGroup ?: return false
        val bounds = Rect(0, 0, row.width, row.height)
        source.offsetDescendantRectToMyCoords(row, bounds)
        target.eraseColor(Color.TRANSPARENT)
        // AH rewrites its own opaque background during selection; capture only the native item row.
        row.draw(Canvas(target).apply { translate(bounds.left.toFloat(), bounds.top.toFloat()) })
        return true
    }

    override fun onHostDetached() { chrome?.restore() }

    override fun dispose() {
        chrome?.restore()
        chrome = null
        source = null
    }
}
