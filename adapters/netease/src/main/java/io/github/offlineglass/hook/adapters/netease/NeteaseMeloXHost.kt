package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.content.res.Configuration
import android.graphics.RenderNode
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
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
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import io.github.offlineglass.hook.Sketch27TabBar
import com.lladlam.melox.ui.player.MeloXIOSMiniPlayer
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.VerticalScrollGesture
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** A native content sibling feeds MeloX directly through a hardware display list. */
internal class NeteaseMeloXHost(
    activity: Activity,
    private val content: ViewGroup,
    private val navigation: ViewGroup,
    private val navigationBridge: NeteaseNavigationBridge,
) : ViewTreeObserver.OnPreDrawListener {
    private val activityRef = WeakReference(activity)
    private val native = FrameLayout(activity)
    private val owner = CompositionOwner()
    private val compositionScope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    private val recomposer = Recomposer(compositionScope.coroutineContext)
    private val node = RenderNode("LiquidTab-Netease-content")
    private val backdropScene = NeteaseBackdropScene(activity, native)
    private val nativeAlpha = navigation.alpha
    private val nativeBackground = navigation.background
    private val nativeAccessibility = navigation.importantForAccessibility
    private var selected by mutableStateOf(AppTab.Home)
    private var minimized by mutableStateOf(false)
    private var dark by mutableStateOf(false)
    private var frosted by mutableStateOf(false)
    private var barStyle by mutableStateOf(io.github.offlineglass.config.BottomBarStyle.IOS27)
    private var accent by mutableIntStateOf(targetSpec.defaultAccentColor)
    private var automaticTone by mutableStateOf(true)
    private var playback by mutableStateOf<MeloXPlaybackUiState?>(null)
    private var showMedia by mutableStateOf(false)
    private val media = NeteaseMeloXPlayback(activity.javaClass.classLoader!!) { playback = it }
    private val bottomChrome = NeteaseBottomChrome(activity)
    private val infinityPlaceholder = NeteaseInfinityPlaceholder(activity)
    private val topBar = NeteaseTopBar(activity)
    private val pageTopBars = NeteasePageTopBars(activity)
    private var nativePlayer: View? = null
    private var nativePlayerAlpha = 1f
    private var nativePlayerAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private var generation by mutableIntStateOf(0)
    private var tabs by mutableStateOf(emptyList<AppTab>())
    private var labels by mutableStateOf(emptyMap<AppTab, String>())
    private var mappedTabs = emptyList<NeteaseMappedTab>()
    private var showSearch by mutableStateOf(false)
    private val bookIcon: MeloXTabIcon = { modifier, color, _ -> MeloXSymbolIcon(MeloXSymbol.Book, modifier, color) }
    private val searchIcon: MeloXTabIcon = { modifier, color, _ -> MeloXSymbolIcon(MeloXSymbol.Search, modifier, color) }
    private var tabIcons by mutableStateOf(mapOf(AppTab.Podcasts to bookIcon))
    private var config = HookConfigReader.read(activity, activity.packageName)
    private var configSubscription: AutoCloseable? = null
    private var lastConfig = 0L
    private var lastFrame = 0L
    private val scrollGesture = VerticalScrollGesture(ViewConfiguration.get(activity).scaledTouchSlop.toFloat())
    private var scrollTarget: WeakReference<View>? = null
    private var disposed = false
    private var resumed = false
    private var renderingVisible: Boolean? = null
    val sourceAttached: Boolean get() = navigation.isAttachedToWindow
    private val overlay: ComposeView
    private val changedRules = mutableListOf<Pair<View, IntArray>>()
    private val nativeOrigin = IntArray(2)
    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent = true
        override fun DrawScope.drawBackdrop(
            density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            // Read in draw phase so source invalidation redraws the lens without recomposition.
            generation
            if (!node.hasDisplayList() || coordinates == null || !coordinates.isAttached) return
            val position = coordinates.localToWindow(Offset.Zero)
            native.getLocationInWindow(nativeOrigin)
            val canvas = drawContext.canvas.nativeCanvas
            if (!canvas.isHardwareAccelerated) return
            val checkpoint = canvas.save()
            canvas.translate(nativeOrigin[0] - position.x, nativeOrigin[1] - position.y)
            canvas.drawRenderNode(node)
            canvas.restoreToCount(checkpoint)
        }
    }

    init {
        val context = io.github.offlineglass.hook.MeloXModuleContext.create(activity)
        overlay = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            // Nested under DrawerLayout: do not ask the application's window root
            // for a LifecycleOwner from the module's separate AndroidX runtime.
            setParentCompositionContext(recomposer)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    if (tabs.isNotEmpty()) Sketch27TabBar(
                        selectedTab = selected, onTabSelected = ::select, backdrop = backdrop,
                        modifier = Modifier.fillMaxWidth(), tabs = tabs, labels = labels,
                        minimized = minimized, frostedGlass = frosted,
                        barStyle = barStyle,
                        accentColor = androidx.compose.ui.graphics.Color(accent),
                        automaticTone = automaticTone, fontFamily = FontFamily.Default,
                        hasMedia = showMedia,
                        showSearch = showSearch, icons = tabIcons,
                        miniPlayer = { compact ->
                            playback?.let { state ->
                                MeloXIOSMiniPlayer(state = state, onExpand = ::openNativePlayer,
                                    compactProgress = compact,
                                    dynamicGlassEnabled = !frosted,
                                    audioSample = media::audioSample)
                            }
                        },
                    )
                }
            }
        }
        compositionScope.launch { recomposer.runRecomposeAndApplyChanges() }
        // Wrap only the drawer's main-content children. Its panel and scrim remain
        // outside and above this branch. The glass never enters the sampling tree.
        while (content.childCount > 0) {
            val child = content.getChildAt(0)
            val params = child.layoutParams
            content.removeViewAt(0)
            native.addView(child, params)
        }
        content.addView(native, ViewGroup.LayoutParams(-1, -1))
        content.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        content.viewTreeObserver.addOnPreDrawListener(this)
        extendPagerContent(native)
        configSubscription = HookConfigReader.observe(activity, activity.packageName, ::applyConfig)
        sync()
        android.util.Log.i("LiquidTabMeloX", "attached native=${navigation.javaClass.name} tabs=${tabs.size}")
    }

    fun sync() {
        if (disposed) return
        val resuming = !resumed
        resumed = true
        updateRenderingVisibility(config.enabled && content.isShown && content.windowVisibility == View.VISIBLE)
        if (resuming) {
            lastConfig = 0L
            content.postInvalidateOnAnimation()
        }
        overlay.requestApplyInsets()
        updateNativeState()
    }

    private fun applyConfig(value: GlassConfig) {
        if (disposed || config == value) return
        config = value
        // Both native top-bar branches consume config in onPreDraw, even on a still page.
        content.postInvalidateOnAnimation()
        overlay.postInvalidateOnAnimation()
    }

    private fun updateRenderingVisibility(visible: Boolean) {
        val next = resumed && visible
        if (renderingVisible == next) return
        renderingVisible = next
        if (next) {
            recomposer.resumeCompositionFrameClock()
            media.resume()
        } else {
            recomposer.pauseCompositionFrameClock()
            media.stop()
        }
        owner.registry.currentState = if (next) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }

    override fun onPreDraw(): Boolean {
        if (disposed || !resumed) return true
        if (!content.isShown || content.windowVisibility != View.VISIBLE) {
            updateRenderingVisibility(false)
            return true
        }
        val activity = activityRef.get() ?: return true
        val now = SystemClock.uptimeMillis()
        if (now - lastConfig > 2_000L) {
            lastConfig = now
            HookConfigReader.readFreshAsync(activity, activity.packageName) { value ->
                if (value != null) applyConfig(value)
            }
        }
        val count = navigationBridge.count()
        val enabled = config.enabled && count in 2..AppTab.entries.size && navigation.isShown
        overlay.visibility = if (enabled) View.VISIBLE else View.GONE
        updateRenderingVisibility(enabled)
        navigation.alpha = if (enabled) 0f else nativeAlpha
        navigation.background = if (enabled) null else nativeBackground
        navigation.importantForAccessibility = if (enabled) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else nativeAccessibility
        syncNativePlayer(enabled)
        val viewportChanged = bottomChrome.apply(enabled, showMedia)
        val topViewportChanged = topBar.update(enabled, config)
        val pageTopChanged = pageTopBars.update(enabled, config)
        infinityPlaceholder.update(enabled)
        if (!enabled) return true
        // TopHeaderLayout measures MATCH_PARENT children minus its padding.
        // Wait for the requested native layout before recording the backdrop.
        if (viewportChanged || topViewportChanged || pageTopChanged) return false
        updateNativeState()
        if (native.width > 0 && native.height > 0 && now - lastFrame >= 32L) {
            lastFrame = now
            node.setPosition(0, 0, native.width, native.height)
            val recording = node.beginRecording(native.width, native.height)
            try {
                backdropScene.drawBackground(recording)
                native.draw(recording)
            } catch (failure: RuntimeException) {
                android.util.Log.e("LiquidTabMeloX", "Native backdrop recording failed; restoring source", failure)
                overlay.post { dispose() }
            } finally { node.endRecording() }
            generation++
        }
        return true
    }

    private fun updateNativeState() {
        val activity = activityRef.get() ?: return
        val count = navigationBridge.count().coerceIn(0, AppTab.entries.size)
        val nativeTabs = (0 until count).mapNotNull { index ->
            val native = navigationBridge.tab(index) ?: return@mapNotNull null
            val view = native.view
            if (view.visibility != View.VISIBLE) return@mapNotNull null
            NeteaseNativeTab(index, native.code,
                label(view).ifBlank { "标签${index + 1}" })
        }
        mappedTabs = mapNeteaseTabs(nativeTabs, separateSearch = NeteaseAdapter.meloX.showDetachedButton)
        tabIcons = buildMap {
            put(AppTab.Podcasts, bookIcon)
            mappedTabs.filter { it.native.code == "search" }.forEach { put(it.slot, searchIcon) }
        }
        tabs = mappedTabs.map { it.slot }.filter { it != AppTab.Search }
        showSearch = mappedTabs.any { it.slot == AppTab.Search }
        val current = navigationBridge.selected()
        selected = mappedTabs.firstOrNull { it.native.index == current }?.slot ?: tabs.firstOrNull() ?: AppTab.Home
        labels = mappedTabs.associate { it.slot to it.native.title }
        val systemDark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        dark = when (config.themeMode) {
            GlassConfig.THEME_LIGHT -> false
            GlassConfig.THEME_DARK -> true
            else -> systemDark
        }
        frosted = !config.liquidGlassEnabled
        barStyle = config.bottomBarStyle
        accent = if (config.customAccentEnabled) config.customAccentColor
            else NeteaseAdapter.accentColor ?: targetSpec.defaultAccentColor
        automaticTone = config.themeMode == GlassConfig.THEME_SYSTEM
    }

    private fun select(tab: AppTab) {
        minimized = false
        scrollGesture.cancel()
        scrollTarget = null
        val index = mappedTabs.firstOrNull { it.slot == tab }?.native?.index ?: return
        // The tab's outer View is a container, not the native click owner.
        // Use the same model/action entry point as its real inner click handler;
        // NavigationTabLayout keeps interception, reselection and pager listeners.
        runCatching {
            navigationBridge.select(index)
        }.onFailure { XposedBridge.log("[LiquidTab][MeloX] native tab click failed index=$index: $it") }
        updateNativeState()
    }

    private fun syncNativePlayer(enabled: Boolean) {
        if (nativePlayer?.isAttachedToWindow != true) {
            restoreNativePlayer()
            val activity = activityRef.get() ?: return
            nativePlayer = runCatching { XposedHelpers.callMethod(activity, "getMiniPlayerBar") as? View }.getOrNull()
            nativePlayer?.let {
                nativePlayerAlpha = it.alpha
                nativePlayerAccessibility = it.importantForAccessibility
            }
        }
        showMedia = NeteaseAdapter.meloX.showMiniPlayer && enabled &&
            playback?.hasMedia == true && nativePlayer?.isShown == true
        media.setAudioVisible(showMedia)
        nativePlayer?.let {
            it.alpha = if (showMedia) 0f else nativePlayerAlpha
            it.importantForAccessibility = if (showMedia) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else nativePlayerAccessibility
        }
    }

    private fun restoreNativePlayer() {
        nativePlayer?.let {
            it.alpha = nativePlayerAlpha
            it.importantForAccessibility = nativePlayerAccessibility
        }
    }

    private fun openNativePlayer() {
        val player = nativePlayer ?: return
        val id = player.resources.getIdentifier("miniPlayBarReallyRoot", "id", player.context.packageName)
        val target = player.findViewById<View>(id) ?: player
        if (target.performClick()) android.util.Log.i("LiquidTabMeloX", "open native player")
    }

    fun suppressesNativeTouch(view: View): Boolean = overlay.visibility == View.VISIBLE &&
        (view === navigation || showMedia && view === nativePlayer || infinityPlaceholder.suppressesTouch(view))

    fun onWindowTouch(event: MotionEvent) {
        if (disposed || !config.enabled || overlay.visibility != View.VISIBLE || event.pointerCount != 1) {
            scrollGesture.cancel()
            scrollTarget = null
            return
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scrollGesture.cancel()
                scrollTarget = null
                val x = event.rawX.toInt()
                val y = event.rawY.toInt()
                val chrome = Rect()
                if (overlay.getGlobalVisibleRect(chrome) && chrome.contains(x, y)) return
                val target = scrollableAt(native, x, y) ?: return
                scrollTarget = WeakReference(target)
                scrollGesture.begin(event.rawX, event.rawY)
            }
            MotionEvent.ACTION_MOVE -> {
                val target = scrollTarget?.get() ?: return
                if (!target.isAttachedToWindow || !target.isShown) {
                    scrollGesture.cancel()
                    scrollTarget = null
                    return
                }
                scrollGesture.move(event.rawX, event.rawY)?.let { collapse ->
                    if (minimized != collapse) {
                        minimized = collapse
                        XposedBridge.log("[LiquidTab][MeloX] minimized=$collapse via user drag source=${target.javaClass.name}")
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                scrollGesture.cancel()
                scrollTarget = null
            }
        }
    }

    /** Hit-test only on DOWN. Following the touched branch excludes other tabs,
     * toolbars and horizontal carousels without scanning the tree on every MOVE.
     */
    private fun scrollableAt(view: View, x: Int, y: Int): View? {
        if (!view.isShown || view.alpha == 0f) return null
        val rect = Rect()
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(x, y)) return null
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(index)
                if (!child.isShown || child.alpha == 0f) continue
                if (!child.getGlobalVisibleRect(rect) || !rect.contains(x, y)) continue
                // Decorative image/skin siblings do not intercept native input.
                // A clickable foreground control does, unless a scrollable parent owns it.
                scrollableAt(child, x, y)?.let { return it }
                if (child.isClickable || child.hasOnClickListeners()) break
            }
        }
        return view.takeIf { it.canScrollVertically(-1) || it.canScrollVertically(1) }
    }

    private fun label(view: View): String {
        if (view is TextView && view.text.isNotBlank()) return view.text.toString()
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            label(view.getChildAt(i)).takeIf(String::isNotBlank)?.let { return it }
        }
        return view.contentDescription?.toString().orEmpty()
    }

    private fun extendPagerContent(view: View) {
        val name = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
        if (name in setOf("mainActivityViewPager", "mainActivityViewPagerContainer")) {
            (view.layoutParams as? RelativeLayout.LayoutParams)?.let { params ->
                if (params.getRule(RelativeLayout.ABOVE) == navigation.id) {
                    changedRules += view to params.rules.clone()
                    params.removeRule(RelativeLayout.ABOVE)
                    params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                    view.layoutParams = params
                }
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) extendPagerContent(view.getChildAt(i))
    }

    fun stop() {
        resumed = false
        scrollGesture.cancel()
        scrollTarget = null
        media.stop()
        if (!disposed) {
            updateRenderingVisibility(false)
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        configSubscription?.close(); configSubscription = null
        media.dispose()
        bottomChrome.restore()
        infinityPlaceholder.restore()
        topBar.restore()
        pageTopBars.restore()
        restoreNativePlayer()
        if (content.viewTreeObserver.isAlive) content.viewTreeObserver.removeOnPreDrawListener(this)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        overlay.disposeComposition()
        recomposer.cancel()
        compositionScope.cancel()
        content.removeView(overlay)
        node.discardDisplayList()
        navigation.alpha = nativeAlpha
        navigation.background = nativeBackground
        navigation.importantForAccessibility = nativeAccessibility
        changedRules.forEach { (view, rules) ->
            (view.layoutParams as? RelativeLayout.LayoutParams)?.let { params ->
                rules.forEachIndexed { index, value -> params.addRule(index, value) }
                view.layoutParams = params
            }
        }
        content.removeView(native)
        while (native.childCount > 0) {
            val child = native.getChildAt(0)
            val params = child.layoutParams
            native.removeViewAt(0)
            content.addView(child, params)
        }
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
}
