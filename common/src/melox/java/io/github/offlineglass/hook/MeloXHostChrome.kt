package io.github.offlineglass.hook

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zeaze.tianyinwallpaper.backdrop.Backdrop
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.MeloXTabIcon
import com.lladlam.melox.ui.MeloXPanelDecoration
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.meloXAccent
import io.github.offlineglass.hook.adapters.meloXNavigationSlots
import io.github.offlineglass.targets.AppCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Reuses the native host's discovery, backdrop, selection and page visibility policies. */
internal class MeloXHostChrome(private val host: GlassHostLayout, private val adapter: TargetAdapter?) {
    private val owner = CompositionOwner()
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    private val recomposer = Recomposer(scope.coroutineContext)
    private val spec = AppCatalog.forPackage(host.context.packageName)
    private val parameters = adapter?.meloX ?: io.github.offlineglass.hook.adapters.MeloXAdapterParameters()
    private var nativeIndices = emptyMap<AppTab, Int>()
    private var tabs by mutableStateOf(emptyList<AppTab>())
    private var labels by mutableStateOf(emptyMap<AppTab, String>())
    private var icons by mutableStateOf(emptyMap<AppTab, MeloXTabIcon>())
    private var tabContents by mutableStateOf(emptyMap<AppTab, MeloXTabIcon>())
    private var actionTabs by mutableStateOf(emptySet<AppTab>())
    private var selected by mutableStateOf(AppTab.Home)
    private var dark by mutableStateOf(false)
    private var frosted by mutableStateOf(false)
    private var barStyle by mutableStateOf(io.github.offlineglass.config.BottomBarStyle.IOS27)
    private var accent by mutableIntStateOf(0)
    private var showAction by mutableStateOf(false)
    private var hasMedia by mutableStateOf(false)
    private var minimized by mutableStateOf(false)
    private var showLabels by mutableStateOf(true)
    private var generation by mutableIntStateOf(0)
    private var disposed = false
    private var renderingVisible: Boolean? = null
    private var panelAllowed = true
    private val iconCache = mutableMapOf<Int, MeloXTabIcon>()
    private val contentCache = mutableMapOf<Int, MeloXTabIcon>()
    private val panelDecoration: MeloXPanelDecoration? = if (adapter?.preserveMeloXNativeSlotContent == true) {
        {
            generation
            host.drawMeloXPanelDecoration(drawContext.canvas.nativeCanvas, size.width, size.height)
        }
    } else null
    private val hostOrigin = IntArray(2)
    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent = true
        override fun DrawScope.drawBackdrop(
            density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            generation
            if (coordinates?.isAttached != true) return
            val reader = coordinates.localToWindow(Offset.Zero)
            host.getLocationInWindow(hostOrigin)
            val canvas = drawContext.canvas.nativeCanvas
            val save = canvas.save()
            try {
                canvas.translate(hostOrigin[0] - reader.x, hostOrigin[1] - reader.y)
                host.drawMeloXBackdrop(canvas)
            } finally { canvas.restoreToCount(save) }
        }
    }
    private val overlay = ComposeView(MeloXModuleContext.create(host.context)).apply {
        setForceDarkAllowed(false)
        clipChildren = false
        clipToPadding = false
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setParentCompositionContext(recomposer)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                if (tabs.isNotEmpty()) Sketch27TabBar(
                    selectedTab = selected, onTabSelected = ::select, backdrop = backdrop,
                    modifier = Modifier.fillMaxWidth(), tabs = tabs, labels = labels, icons = icons,
                    showSearch = showAction, hasMedia = hasMedia,
                    minimized = minimized,
                    frostedGlass = frosted, automaticTone = false, fontFamily = FontFamily.Default,
                    barStyle = barStyle,
                    accentColor = Color(accent), showLabels = showLabels,
                    tabContents = tabContents, panelDecoration = panelDecoration, actionTabs = actionTabs,
                    miniPlayer = { compact -> adapter?.MeloXMiniPlayer(host, compact) },
                )
            }
        }
    }

    init {
        sync()
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        host.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        updateVisibility()
    }

    fun updateVisibility() {
        if (disposed) return
        val visible = host.isAttachedToWindow && host.windowVisibility == View.VISIBLE &&
            host.isShown && host.alpha > 0f && overlay.visibility == View.VISIBLE && overlay.alpha > 0f
        if (renderingVisible == visible) return
        renderingVisible = visible
        host.appNavigationState?.onMeloXChromeVisibilityChanged(visible)
        // This custom recomposer does not inherit the window recomposer's
        // lifecycle-aware frame clock. Stop animation frames when hidden.
        if (visible) recomposer.resumeCompositionFrameClock()
        else recomposer.pauseCompositionFrameClock()
        owner.registry.currentState = if (visible) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }

    fun setPanelAllowed(allowed: Boolean) {
        panelAllowed = allowed
    }

    fun sync() {
        if (disposed) return
        if (!panelAllowed) {
            overlay.visibility = View.INVISIBLE
            updateVisibility()
            return
        }
        val config = host.meloXConfig
        showLabels = !config.iconOnly
        val slots = meloXNavigationSlots(host.meloXVisibleIndices, parameters, adapter?.reverseVisualSlotOrder == true)
        val primary = slots.primary.take(primarySlots.size)
        val mapping = primarySlots.zip(primary).toMap() +
            (slots.detached?.let { mapOf(AppTab.Search to it) } ?: emptyMap())
        if (mapping != nativeIndices) {
            nativeIndices = mapping
            tabs = primarySlots.take(primary.size)
            icons = mapping.mapValues { (_, index) -> iconCache.getOrPut(index) {
                { modifier, _, _ -> Canvas(modifier) {
                    generation
                    host.drawMeloXIcon(drawContext.canvas.nativeCanvas, index, size.width, size.height)
                } }
            } }
            tabContents = if (adapter?.preserveMeloXNativeSlotContent == true) mapping.mapValues { (_, index) ->
                contentCache.getOrPut(index) {
                    { modifier, _, _ -> Canvas(modifier) {
                        generation
                        host.drawMeloXNativeSlot(drawContext.canvas.nativeCanvas, index, size.width, size.height)
                    } }
                }
            } else emptyMap()
        }
        actionTabs = mapping.filterValues { it in host.meloXActionIndices }.keys
        labels = mapping.mapValues { (_, index) ->
            host.appNavigationState?.meloXLabel(index) ?: nativeLabel(host.navigationSlotForAdapter(index))
                ?: spec?.entryLabels?.getOrNull(index) ?: "标签${index + 1}"
        }
        val resolved = host.meloXSelectedIndex
        // A detached publish/play action never becomes the selected page.
        selected = mapping.entries.firstOrNull { it.key != AppTab.Search && it.value == resolved }?.key
            ?: selected.takeIf { it in tabs } ?: tabs.firstOrNull() ?: AppTab.Home
        showAction = slots.detached != null
        hasMedia = parameters.showMiniPlayer && adapter?.hasMeloXMedia(host) == true
        minimized = hasMedia && host.appNavigationState?.meloXMinimized == true
        dark = host.isDarkGlass()
        frosted = !config.liquidGlassEnabled
        barStyle = config.bottomBarStyle
        accent = meloXAccent(config.customAccentColor.takeIf { config.customAccentEnabled },
            adapter?.accentColor, host.appNavigationState?.meloXAccentColor(resolved)
                ?: nativeLabelColor(host.navigationSlotForAdapter(resolved)),
            spec?.defaultAccentColor ?: config.customAccentColor)
        overlay.visibility = if (tabs.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        overlay.alpha = host.appNavigationState?.hostChromeAlpha(host, resolved) ?: 1f
        updateVisibility()
    }

    fun refreshBackdrop() { if (!disposed && renderingVisible == true) generation++ }

    private fun select(tab: AppTab) {
        if (host.appNavigationState?.expandMeloXIfMinimized() == true) return
        val index = nativeIndices[tab] ?: return
        host.selectMeloXNavigation(index)
        host.postInvalidateOnAnimation()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        if (renderingVisible == true) host.appNavigationState?.onMeloXChromeVisibilityChanged(false)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        overlay.disposeComposition()
        recomposer.cancel()
        scope.cancel()
        host.removeView(overlay)
    }

    private class CompositionOwner : LifecycleOwner, SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performAttach()
            controller.performRestore(null)
            registry.currentState = Lifecycle.State.CREATED
        }
    }

    companion object {
        private val primarySlots = AppTab.entries.filter { it != AppTab.Search }
        private fun firstNonBlankTextView(root: View?): TextView? {
            if (root is TextView && root.text.isNotBlank()) return root
            if (root is ViewGroup) {
                for (i in 0 until root.childCount) {
                    firstNonBlankTextView(root.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        private fun nativeLabel(root: View?): String? = firstNonBlankTextView(root)?.text?.toString()
        private fun nativeLabelColor(root: View?): Int? = firstNonBlankTextView(root)?.currentTextColor
    }
}
