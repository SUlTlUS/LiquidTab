package io.github.offlineglass.hook
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.TargetAdapterRegistry
import kotlin.math.min
import kotlin.math.roundToInt
private const val COOLAPK_REFERENCE_SCREEN_HEIGHT_PX = 2656f
private const val COOLAPK_REFERENCE_BOTTOM_GAP_PX = 68f

/**
 * WeChat's floating-bar lift above the shared screen-bottom gap (dp). The side
 * insets mirror this exact value so the bar's left/right margins stay equal to
 * its bottom margin.
 */

/** Keeps the glass edge on the same screen-relative line as Coolapk's native bar. */
internal fun globalGlassBottomGapPx(view: View): Int {
    val rootHeight = view.rootView.height.takeIf { it > 0 }
    val displayHeight = view.resources.displayMetrics.heightPixels
    // Bilibili swaps its root between inset and edge-to-edge page containers at
    // runtime.  The shorter transient root used to shrink the floating gap until
    // the process was restarted.  Keep this app on the stable physical-window
    // reference; the other adapters retain their established parent behaviour.
    val screenHeight = TargetAdapterRegistry.forPackage(view.context.packageName)
        ?.screenReferenceHeight(rootHeight, displayHeight) ?: (rootHeight ?: displayHeight)
    return (screenHeight * COOLAPK_REFERENCE_BOTTOM_GAP_PX /
        COOLAPK_REFERENCE_SCREEN_HEIGHT_PX).roundToInt().coerceAtLeast(1)
}

internal fun glassHostWidthPx(view: View, slots: Int, config: GlassConfig, density: Float): Int {
    val legacyAvailableWidth = (view.width - 24f * density).toInt()
        .coerceAtLeast((128f * density).toInt())
    if (slots < 5) {
        return min(legacyAvailableWidth, (slots * config.tabWidth * density).toInt())
    }

    // Five-item bars need the same breathing room on the left and right as the
    // approved bar has below it. Besides looking symmetric, this keeps the
    // damped, enlarged indicator away from the physical screen clip.
    val screenWidth = view.rootView.width.takeIf { it > 0 }
        ?: view.resources.displayMetrics.widthPixels
    val sideGap = globalGlassBottomGapPx(view)
    val symmetricAvailableWidth = (screenWidth - sideGap * 2)
        .coerceAtLeast((128f * density).toInt())
    val availableWidth = min(legacyAvailableWidth, symmetricAvailableWidth)
    return min(availableWidth, (slots * config.tabWidth * density).toInt())
}

internal fun glassHostHeightPx(density: Float, config: GlassConfig, packageName: String = ""): Int {
    return (config.barHeight * density).roundToInt().coerceAtLeast(1)
}

    /**
     * Keep the screen-fixed gap stable while a host parent's bottom still differs
     * from the window during the one-frame transition into immersive navigation.
     * Once immersion settles this naturally reduces to the ordinary global gap.
     */
internal fun glassHostBottomMarginPx(view: View, config: GlassConfig? = null): Int {
    val gap = globalGlassBottomGapPx(view)
    val adapter = TargetAdapterRegistry.forPackage(view.context.packageName)
    val base = adapter?.hostBottomMarginPx(view, gap) ?: gap
    val classic = (config ?: HookConfigReader.read(view.context, view.context.packageName)).classicNavigation
    // Add another screen-relative gap, never double inset compensation inside
    // the adapter margin (WeChat may use a shorter content parent).
    val lift = ((adapter?.hostLiftDp ?: 0f) * view.resources.displayMetrics.density).roundToInt()
    return base + if (classic) gap + lift else 0
}

/**
 * Horizontal geometry must stay screen-relative even when an app keeps a
 * raised navigation-bar content inset. In particular, WeChat's compensated
 * bottom margin is expressed in its shorter content parent's coordinates and
 * must never be reused as a side margin; doing so makes its bar wider than the
 * approved Mi Health layout whenever Xiaomi's gesture area is raised.
 */
internal fun symmetricGlassSideMarginPx(view: View, density: Float): Int =
    globalGlassBottomGapPx(view) + if (TargetAdapterRegistry.forPackage(view.context.packageName)?.hostLiftDp != null) {
        // WeChat's side insets match its bottom margin (gap + lift) so the
        // bar reads with equal gaps on all three sides.
        ((TargetAdapterRegistry.forPackage(view.context.packageName)?.hostLiftDp ?: 0f) * density).toInt()
    } else {
        0
    }

/**
 * Width of the symmetric Mi Health / WeChat floating bar for [slots] visible
 * tabs. Four tabs fill the screen minus the symmetric side insets. Fewer tabs
 * keep the exact per-slot width of that 4-slot design — the slider and every
 * slot keep their 4-tab length, the bar simply shortens and stays centred, and
 * the bottom margin is untouched (side insets are no longer forced equal to
 * the bottom margin).
 */
internal fun symmetricGlassHostWidthPx(
    view: View,
    density: Float,
    config: GlassConfig,
    slots: Int,
): Int {
    val screenWidth = view.width.coerceAtLeast(
        view.resources.displayMetrics.widthPixels,
    )
    val fullWidth = (screenWidth - 2 * symmetricGlassSideMarginPx(view, density))
        .coerceAtLeast((4 * config.tabWidth * density).toInt())
    if (slots >= 4) return fullWidth
    val slotWidth = (fullWidth - 8f * density) / 4f
    return (8f * density + slotWidth * slots)
        .toInt()
        .coerceAtLeast((slots * config.tabWidth * density).toInt())
}

