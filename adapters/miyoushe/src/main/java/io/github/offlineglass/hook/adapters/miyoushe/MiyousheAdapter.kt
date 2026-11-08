package io.github.offlineglass.hook.adapters.miyoushe

import android.content.Context
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import java.util.WeakHashMap

/** Shared MeloX chrome; each native control retains its original index. */
internal object MiyousheAdapter : TargetAdapter {
    override val key = "miyoushe"
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val managesNativeTabVisibility = true
    override val preserveNativeParentBackground = true
    override val hasPerFrameScene = true
    override val skipNavigationSnapshot = true
    override val navigationBehindIndicator = true
    override val actionOnlyIndices = setOf(MiyousheSlots.PUBLISH)
    private val chrome = WeakHashMap<ViewGroup, MiyousheNativeChrome>()

    override fun normalizeConfig(config: GlassConfig): GlassConfig = config.copy(
        hiddenMask = if (config.showPostButton) config.hiddenMask
            else config.hiddenMask or (1 shl MiyousheSlots.PUBLISH),
    )

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val scene = MiyousheNativeViews.find(root, "mHomeAcRoot") as? ViewGroup ?: return null
        val row = AdapterNavigationSearch.findFirst(scene) {
            it.javaClass.name == MiyousheNativeViews.ROW_CLASS
        } ?: return null
        val binding = MiyousheNativeViews.bind(row)?.takeIf { it.ready() } ?: return null
        if (row.parent !== scene || MiyousheNativeViews.find(scene, "mHomeAcContent")?.parent !== scene) return null
        if (binding.pages.count { it.selected() == true } != 1) return null
        chrome.getOrPut(row) { MiyousheNativeChrome(row) }
        return NavigationCandidate(row, MiyousheSlots.COUNT, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean = MiyousheNativeViews.bind(navigation) != null
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? =
        MiyousheSlots.COUNT.takeIf { MiyousheNativeViews.bind(group) != null }

    override fun createNavigationState(context: Context) = MiyousheNavigationState()
    fun originalChrome(row: ViewGroup): MiyousheNativeChrome = chrome.getOrPut(row) { MiyousheNativeChrome(row) }
    fun release(row: ViewGroup) { chrome.remove(row) }
}
