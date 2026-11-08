package io.github.offlineglass.hook.adapters.taptap

import android.content.Context
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import java.util.WeakHashMap

/** Shared glass/optics with TapTap-owned native artwork, route state and clicks. */
internal object TaptapAdapter : TargetAdapter {
    override val key = "taptap"
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val ownsNavigationTap = true
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val managesNativeTabVisibility = true
    override val preserveNativeParentBackground = true
    override val skipNavigationSnapshot = true
    override val navigationBehindIndicator = true
    override val hasPerFrameScene = true
    private val originals = WeakHashMap<ViewGroup, TaptapChrome>()

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val row = AdapterNavigationSearch.findFirst(root) {
            it.javaClass.name == TaptapNativeViews.ROW_CLASS && it.isShown
        } ?: return null
        val binding = TaptapNativeViews.bind(row) ?: return null
        if (!binding.ready()) return null
        originals.getOrPut(row) { TaptapChrome(row) }
        return NavigationCandidate(row, binding.routes.size, 1_000)
    }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean =
        TaptapNativeViews.bind(navigation)?.ready() == true

    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? =
        TaptapNativeViews.bind(group)?.routes?.size

    override fun createNavigationState(context: Context) = TaptapNavigationState()
    fun originalChrome(row: ViewGroup): TaptapChrome = originals.getOrPut(row) { TaptapChrome(row) }
    fun release(row: ViewGroup) { originals.remove(row) }
}
