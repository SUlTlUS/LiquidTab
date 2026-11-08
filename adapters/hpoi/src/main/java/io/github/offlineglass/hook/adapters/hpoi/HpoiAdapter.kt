package io.github.offlineglass.hook.adapters.hpoi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec

/** Keep Hpoi's menu listeners, reselect behavior, login gates, labels and badge artwork. */
internal object HpoiAdapter : TargetAdapter {
    override val key = "hpoi"
    override val ownsNavigationFinding = true
    override val ownsNavigationTap = true
    override val nativeSelectionReliable = true
    override val preserveMeloXNativeSlotContent = true

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val row = AdapterNavigationSearch.findFirst(root) {
            it.isShown && it.width > 0 && it.height > 0 && HpoiNativeMenu.items(it) != null
        } ?: return null
        return NavigationCandidate(row, HpoiNativeMenu.items(row)?.size ?: return null, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup) = HpoiNativeMenu.items(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) = HpoiNativeMenu.items(group)?.size

    override fun dispatchNavigationTap(source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        val item = HpoiNativeMenu.items(source)?.getOrNull(index) ?: return false
        if (!item.isEnabled) return false
        return source?.findViewById<View>(item.itemId)?.performClick() == true
    }

    override fun createNavigationState(context: Context): AppNavigationState = object : AppNavigationState {
        private var source: ViewGroup? = null
        override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { this.source = source }
        override fun meloXLabel(index: Int) = HpoiNativeMenu.items(source)?.getOrNull(index)?.title?.toString()
        override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int) =
            HpoiAdapter.dispatchNavigationTap(source, index, slotCount)
        override fun captureNavigation(source: ViewGroup, target: Bitmap): Boolean {
            val items = HpoiNativeMenu.items(source) ?: return false
            val row = source.findViewById<View>(items.first().itemId)?.parent as? ViewGroup ?: return false
            val bounds = Rect(0, 0, row.width, row.height)
            source.offsetDescendantRectToMyCoords(row, bounds)
            target.eraseColor(Color.TRANSPARENT)
            row.draw(Canvas(target).apply { translate(bounds.left.toFloat(), bounds.top.toFloat()) })
            return true
        }
        override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? =
            HpoiNativeMenu.items(source)?.indexOfFirst { it.isChecked }?.takeIf { it in 0 until slotCount }
        override fun dispose() { source = null }
    }
}

internal object HpoiNativeMenu {
    private const val CLASS = "com.google.android.material.bottomnavigation.BottomNavigationView"
    private val routes = setOf("navigation_home", "navigation_item", "navigation_album", "navigation_discovery", "navigation_user")

    fun items(source: ViewGroup?): List<MenuItem>? {
        if (source == null || source.javaClass.name != CLASS ||
            AdapterNavigationSearch.resourceEntryName(source) != "nav_view") return null
        return runCatching {
            val menu = source.javaClass.getMethod("getMenu").invoke(source) as? Menu ?: return null
            val items = (0 until menu.size()).map(menu::getItem).filter { it.isVisible }
            if (items.size !in 2..5 || items.any {
                source.resources.getResourceEntryName(it.itemId) !in routes || source.findViewById<View>(it.itemId) == null
            }) null else items
        }.getOrNull()
    }
}
