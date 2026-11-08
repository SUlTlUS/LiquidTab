package io.github.offlineglass.hook.adapters.mxplayer

import android.app.Activity
import android.graphics.PorterDuff
import android.graphics.RenderNode
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AndroidUiDispatcher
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
import io.github.offlineglass.hook.Sketch27TabBar
import com.lladlam.melox.ui.MeloXTabIcon
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Native content and the MeloX reader remain siblings; no playback strip or collapse state. */
internal class MxPlayerMeloXHost(
    activity: Activity,
    private val content: FrameLayout,
    private val scene: ViewGroup,
    private val navigation: ViewGroup,
) : ViewTreeObserver.OnPreDrawListener {
    private val activityRef = WeakReference(activity)
    private val owner = CompositionOwner()
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    private val recomposer = Recomposer(scope.coroutineContext)
    private val node = RenderNode("LiquidTab-MX-content")
    private val theme = MxPlayerTheme(activity)
    private val bottomContent = MxPlayerBottomContent()
    private val nativeAlpha = navigation.alpha
    private val nativeAccessibility = navigation.importantForAccessibility
    private var config = HookConfigReader.read(activity, activity.packageName)
    private var configRequestedAt = 0L
    private var nativeStateAt = 0L
    private var lastFrame = 0L
    private var disposed = false
    private var resumed = false
    private var renderingVisible: Boolean? = null
    private var configSubscription: AutoCloseable? = null
    private var active = false
    private var compositionReady = false
    private var selected by mutableStateOf(AppTab.Home)
    private var tabs by mutableStateOf(emptyList<AppTab>())
    private var labels by mutableStateOf(emptyMap<AppTab, String>())
    private var icons by mutableStateOf(emptyMap<AppTab, MeloXTabIcon>())
    private var dark by mutableStateOf(false)
    private var frosted by mutableStateOf(false)
    private var barStyle by mutableStateOf(io.github.offlineglass.config.BottomBarStyle.IOS27)
    private var accent by mutableIntStateOf(targetSpec.defaultAccentColor)
    private var showPlay by mutableStateOf(false)
    private var generation by mutableIntStateOf(0)
    private var mapped = emptyList<NativeTab>()
    private var play: PlaySource? = null
    private val playGetter = MxPlayerCapabilities.playGetter(activity.javaClass)
    private val overlay: ComposeView
    val sourceAttached: Boolean get() = !disposed && navigation.isAttachedToWindow &&
        scene.isAttachedToWindow && overlay.parent === content

    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent = true
        override fun DrawScope.drawBackdrop(
            density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?,
        ) {
            generation
            if (!node.hasDisplayList() || coordinates?.isAttached != true) return
            val position = coordinates.localToWindow(Offset.Zero)
            val origin = IntArray(2).also(scene::getLocationInWindow)
            val canvas = drawContext.canvas.nativeCanvas
            if (!canvas.isHardwareAccelerated) return
            val save = canvas.save()
            canvas.translate(origin[0] - position.x, origin[1] - position.y)
            canvas.drawRenderNode(node)
            canvas.restoreToCount(save)
        }
    }

    init {
        val context = MxPlayerModuleContext.create(activity)
        overlay = ComposeView(context).apply {
            setForceDarkAllowed(false)
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setParentCompositionContext(recomposer)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    if (tabs.isNotEmpty()) Sketch27TabBar(
                        selectedTab = selected, onTabSelected = ::select, backdrop = backdrop,
                        modifier = Modifier.fillMaxWidth().onGloballyPositioned {
                            if (!compositionReady && it.size.width > 0 && it.size.height > 0) {
                                compositionReady = true
                                XposedBridge.log("[LiquidTab][MXMeloX] composition ready")
                                content.postInvalidateOnAnimation()
                            }
                        }, tabs = tabs, labels = labels, icons = icons,
                        // The existing separate action capsule is Play in MX.
                        // It is never a page selection, mini-player or compact dock.
                        showSearch = showPlay, hasMedia = false, minimized = false,
                        animateSearchVisibility = true,
                        accentColor = Color(accent),
                        frostedGlass = frosted, automaticTone = false, fontFamily = FontFamily.Default,
                        barStyle = barStyle,
                    )
                }
            }
        }
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            content.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            content.viewTreeObserver.addOnPreDrawListener(this)
            overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) { if (!disposed) dispose() }
            })
            configSubscription = HookConfigReader.observe(activity, activity.packageName, ::applyConfig)
            sync()
            XposedBridge.log("[LiquidTab][MXMeloX] attached; miniPlayer=false minimized=false")
        } catch (failure: Throwable) {
            dispose()
            throw failure
        }
    }

    fun sync() {
        if (disposed) return
        resumed = true
        updateNativeState()
        updateRenderingVisibility(config.enabled && content.isShown && content.windowVisibility == View.VISIBLE)
        overlay.requestApplyInsets()
        overlay.postInvalidateOnAnimation()
    }

    private fun applyConfig(value: GlassConfig) {
        if (disposed || config == value) return
        config = value
        content.postInvalidateOnAnimation()
        overlay.postInvalidateOnAnimation()
    }

    private fun updateRenderingVisibility(visible: Boolean) {
        val next = resumed && visible
        if (renderingVisible == next) return
        renderingVisible = next
        if (next) recomposer.resumeCompositionFrameClock() else recomposer.pauseCompositionFrameClock()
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
        if (now - configRequestedAt >= 2_000L) {
            configRequestedAt = now
            HookConfigReader.readFreshAsync(activity, activity.packageName) { value ->
                if (value != null) applyConfig(value)
            }
        }
        if (now - nativeStateAt >= 100L) updateNativeState()
        val eligible = config.enabled && navigation.isShown && tabs.size in 2..7
        overlay.visibility = if (eligible) View.VISIBLE else View.GONE
        updateRenderingVisibility(eligible)
        active = eligible && compositionReady
        navigation.alpha = if (active) 0f else nativeAlpha
        navigation.importantForAccessibility = if (active)
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else nativeAccessibility
        val layoutChanged = bottomContent.update(navigation, active)
        updatePlaySource(active)
        if (layoutChanged) return false
        if (!active || scene.width <= 0 || scene.height <= 0 || now - lastFrame < 32L) return true
        lastFrame = now
        node.setPosition(0, 0, scene.width, scene.height)
        val recording = node.beginRecording(scene.width, scene.height)
        try {
            recording.drawColor(sceneBaseColor())
            // The Compose reader is a sibling of this native subtree.
            scene.draw(recording)
        } catch (failure: RuntimeException) {
            XposedBridge.log("[LiquidTab][MXMeloX] backdrop failed: $failure")
            overlay.post { dispose() }
        } finally { node.endRecording() }
        generation++
        return true
    }

    private fun updateNativeState() {
        nativeStateAt = SystemClock.uptimeMillis()
        val items = MxPlayerNativeViews.tabs(navigation)
        val next = if (items.size in 2..primarySlots.size) items.mapIndexed { index, view ->
            NativeTab(primarySlots[index], view, MxPlayerNativeViews.label(view),
                MxPlayerNativeViews.icon(view), MxPlayerNativeViews.localMonochrome(view))
        } else emptyList()
        if (next != mapped) {
            mapped = next
            tabs = next.map { it.slot }
            labels = next.associate { it.slot to it.label } + (AppTab.Search to "播放")
            icons = next.associate { item ->
                item.slot to nativeIcon(item) { generation }
            } + (AppTab.Search to playIcon)
        }
        selected = next.firstOrNull { MxPlayerNativeViews.selected(it.view) }?.slot
            ?: selected.takeIf { it in tabs } ?: tabs.firstOrNull() ?: AppTab.Home
        dark = theme.glassDark(config)
        frosted = !config.liquidGlassEnabled
        barStyle = config.bottomBarStyle
        accent = if (config.customAccentEnabled) config.customAccentColor
            else MxPlayerAdapter.accentColor ?: targetSpec.defaultAccentColor
    }

    private fun select(tab: AppTab) {
        if (!active) return
        if (tab == AppTab.Search) {
            val source = play?.view ?: return
            if (showPlay && source.isAttachedToWindow && source.isEnabled) {
                runCatching { source.performClick() }
                    .onFailure { XposedBridge.log("[LiquidTab][MXMeloX] native play failed: $it") }
            }
            // Keep the current page and slider even if playback opens another Activity.
            return
        }
        val target = mapped.firstOrNull { it.slot == tab }?.view ?: return
        if (target.isEnabled) runCatching { target.performClick() }
            .onFailure { XposedBridge.log("[LiquidTab][MXMeloX] native tab failed: $it") }
        updateNativeState()
    }

    private fun updatePlaySource(enabled: Boolean) {
        val activity = activityRef.get()
        val getter = playGetter
        // Artifact evidence: ActivityMediaList.e7() returns the current native
        // blue button; its onClick calls MediaListFragment.fb().
        val view = if (getter != null && activity != null) runCatching {
            (getter.invoke(activity) as? View)?.takeIf { it.rootView === activity.window.decorView }
        }.getOrNull() else null
        if (play?.view !== view) {
            play?.restore()
            play = view?.let(::PlaySource)
        }
        val source = play
        showPlay = MxPlayerAdapter.meloX.showDetachedButton && enabled && source != null && source.view.isShown &&
            source.view.isEnabled && source.view.hasOnClickListeners()
        if (showPlay) source?.hide() else source?.restore()
    }

    fun suppressesNativeTouch(view: ViewGroup): Boolean = active &&
        (view === navigation || showPlay && view === play?.view)

    private fun sceneBaseColor(): Int {
        var current: View? = scene
        repeat(12) {
            val view = current ?: return@repeat
            val color = (view.background as? ColorDrawable)?.color
            if (color != null && android.graphics.Color.alpha(color) == 255) return color
            current = view.parent as? View
        }
        return if (theme.nativeDark()) 0xFF181A20.toInt() else android.graphics.Color.WHITE
    }

    fun stop() {
        resumed = false
        if (!disposed) updateRenderingVisibility(false)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        configSubscription?.close(); configSubscription = null
        active = false
        if (content.viewTreeObserver.isAlive) content.viewTreeObserver.removeOnPreDrawListener(this)
        bottomContent.restore()
        play?.restore()
        navigation.alpha = nativeAlpha
        navigation.importantForAccessibility = nativeAccessibility
        owner.registry.currentState = Lifecycle.State.DESTROYED
        overlay.disposeComposition()
        recomposer.cancel()
        scope.cancel()
        content.removeView(overlay)
        node.discardDisplayList()
    }

    private data class NativeTab(
        val slot: AppTab, val view: ViewGroup, val label: String,
        val icon: ImageView?, val monochrome: Boolean,
    )

    private class PlaySource(val view: View) {
        private val alpha = view.alpha
        private val accessible = view.importantForAccessibility
        private val clickable = view.isClickable
        private val longClickable = view.isLongClickable
        fun hide() {
            view.alpha = 0f
            view.isClickable = false
            view.isLongClickable = false
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        fun restore() {
            view.alpha = alpha
            view.isClickable = clickable
            view.isLongClickable = longClickable
            view.importantForAccessibility = accessible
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

    companion object {
        private val primarySlots = AppTab.entries.filter { it != AppTab.Search }
        private val playIcon: MeloXTabIcon = { modifier, color, _ ->
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = modifier,
                tint = color)
        }

        private fun nativeIcon(item: NativeTab, refresh: () -> Int): MeloXTabIcon = { modifier, color, selected ->
            NativeIcon(item.icon, item.monochrome, modifier,
                color, refresh)
        }

        @Composable
        private fun NativeIcon(icon: ImageView?, monochrome: Boolean, modifier: Modifier, tint: Color,
                               refresh: () -> Int) {
            Canvas(modifier) {
                // Observe native drawable changes in draw phase without
                // recomposing the tab bar for every background frame.
                refresh()
                val source = icon ?: return@Canvas
                if (source.width <= 0 || source.height <= 0) return@Canvas
                val canvas = drawContext.canvas.nativeCanvas
                if (!canvas.isHardwareAccelerated) return@Canvas
                val filter = source.colorFilter
                val alpha = source.alpha
                val checkpoint = canvas.save()
                try {
                    source.alpha = 1f
                    if (monochrome) source.setColorFilter(tint.toArgb(), PorterDuff.Mode.SRC_IN)
                    val scale = minOf(size.width / source.width, size.height / source.height)
                    canvas.translate((size.width - source.width * scale) / 2f,
                        (size.height - source.height * scale) / 2f)
                    canvas.scale(scale, scale)
                    source.draw(canvas)
                } finally {
                    canvas.restoreToCount(checkpoint)
                    source.colorFilter = filter
                    source.alpha = alpha
                }
            }
        }
    }
}
