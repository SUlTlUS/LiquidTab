package io.github.liquidtab.cainiao

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ImageView
import android.graphics.drawable.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.zeaze.tianyinwallpaper.catalog.components.LiquidBottomTab
import com.zeaze.tianyinwallpaper.catalog.components.LiquidBottomTabs
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.WeakHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** APK entry point. This bridge calls the unmodified LiquidBottomTabs library. */
object BottomGlass {
    private val hosts = WeakHashMap<Activity, WeakReference<TabsHost>>()
    private val pending = WeakHashMap<Activity, Boolean>()
    private var callbacksInstalled = false
    @JvmStatic fun attach(activity: Activity) {
        if (Build.VERSION.SDK_INT < 35) return
        hosts[activity]?.get()?.takeIf { it.isAttached }?.let { it.resume(); return }
        if (pending[activity] == true) return
        if (!callbacksInstalled) {
            activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) { hosts[activity]?.get()?.resume() }
                override fun onActivityPaused(activity: Activity) { hosts[activity]?.get()?.pause() }
                override fun onActivityDestroyed(activity: Activity) { hosts.remove(activity)?.get()?.dispose(); pending.remove(activity) }
                override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            })
            callbacksInstalled = true
        }
        pending[activity] = true
        val reference = WeakReference(activity)
        val root = activity.window.decorView
        fun attempt(remaining: Int) {
            val owner = reference.get() ?: return
            if (owner.isDestroyed || owner.isFinishing) { pending.remove(owner); return }
            try {
                val navigation = root.findNamedView("ll_navigation_tab_layout") as? ViewGroup
                val scene = root.findNamedView("above_tab_container") as? ViewGroup
                val content = owner.findViewById<View>(android.R.id.content) as? FrameLayout
                if (navigation != null && scene != null && content != null && content.width > 0 && navigation.height > 0) {
                    check(!isAncestor(scene, navigation)) { "Backdrop must not contain the navigation" }
                    val host = TabsHost(owner, content, scene, navigation)
                    hosts[owner] = WeakReference(host)
                    pending.remove(owner)
                    android.util.Log.i("CainiaoBottomGlass", "Mounted original LiquidBottomTabs")
                } else if (remaining > 0) root.postDelayed({ attempt(remaining - 1) }, 250)
                else pending.remove(owner)
            } catch (error: Throwable) {
                pending.remove(owner)
                android.util.Log.e("CainiaoBottomGlass", "LiquidBottomTabs attach failed", error)
            }
        }
        root.post { attempt(40) }
    }
}

private class TabsHost(activity: Activity, private val content: FrameLayout,
    private val scene: ViewGroup, private val navigation: ViewGroup) : ViewTreeObserver.OnPreDrawListener {
    private val activityRef = WeakReference(activity)
    private val owner = CompositionOwner()
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    private val recomposer = Recomposer(scope.coroutineContext)
    private val resources = EmbeddedResources(activity)
    private val node = RenderNode("CainiaoIndependentPage")
    private val originalAlpha = navigation.alpha
    private val originalAccessibility = navigation.importantForAccessibility
    private val chrome = listOfNotNull(content.rootView.findNamedView("navigation_tab_view"),
        content.rootView.findNamedView("navigation_bar_layout"), content.rootView.findNamedView("navigation_tab_view_divider"))
    private val chromeAlpha = chrome.associateWith { it.alpha }
    private val padding = WeakHashMap<View, Int>()
    private val tabs = ArrayList<View>()
    private var selected by mutableIntStateOf(0)
    private var tabCount by mutableIntStateOf(0)
    private var barWidthDp by mutableFloatStateOf(184f)
    private var dark by mutableStateOf(false)
    private var generation by mutableIntStateOf(0)
    private var labels by mutableStateOf(listOf("首页", "发现", "购物券", "消息", "我的"))
    private var artwork: Bitmap? = null
    private var lastFrame = 0L
    private var lastArtworkSignature = Long.MIN_VALUE
    private var disposed = false
    private var ready = false
    private val sourcePosition = IntArray(2)
    private val inverseLayer = InverseLayerScope()
    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent = true
        override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?) {
            generation
            if (!node.hasDisplayList() || coordinates == null || !coordinates.isAttached) return
            val canvas = drawContext.canvas.nativeCanvas
            if (!canvas.isHardwareAccelerated) return
            val position = coordinates.positionInWindow()
            scene.getLocationInWindow(sourcePosition)
            withTransform({
                if (layerBlock != null) with(inverseLayer.apply { reset() }) { inverseTransform(density, layerBlock) }
                translate(sourcePosition[0] - position.x, sourcePosition[1] - position.y)
            }) { drawContext.canvas.nativeCanvas.drawRenderNode(node) }
        }
    }
    private val overlay = ComposeView(resources.context).apply {
        visibility = View.INVISIBLE
        clipChildren = false
        clipToPadding = false
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setParentCompositionContext(recomposer)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            Box(Modifier.fillMaxSize()) {
            if (tabCount in 2..7) LiquidBottomTabs(selectedTabIndex = { selected }, onTabSelected = ::select,
                backdrop = backdrop, tabsCount = tabCount, isLightTheme = !dark,
                modifier = Modifier.width(barWidthDp.dp).align(Alignment.Center)) {
                repeat(tabCount) { index ->
                    LiquidBottomTab(onClick = { select(index) }, modifier = Modifier.semantics {
                        contentDescription = labels[index]; this.selected = this@TabsHost.selected == index
                    }) {
                        Canvas(Modifier.fillMaxSize()) {
                            generation
                            artwork?.let { bitmap ->
                                val slot = bitmap.width / tabCount
                                drawContext.canvas.nativeCanvas.drawBitmap(bitmap,
                                    Rect(index * slot, 0, (index + 1) * slot, bitmap.height),
                                    RectF(0f, 0f, size.width, size.height), null)
                            }
                        }
                    }
                }
            }
            }
        }
    }
    val isAttached get() = !disposed && overlay.isAttachedToWindow
    init {
        check(!isAncestor(scene, overlay))
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        content.addView(overlay, FrameLayout.LayoutParams(1, 1, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        content.viewTreeObserver.addOnPreDrawListener(this)
        resume()
    }
    fun resume() { if (!disposed) { owner.registry.currentState = Lifecycle.State.RESUMED; overlay.requestLayout() } }
    fun pause() { if (!disposed) owner.registry.currentState = Lifecycle.State.CREATED }
    private fun collect(view: View) {
        if (view.visibility != View.VISIBLE) return
        if (view.javaClass.name.endsWith("NavigationTabView")) { tabs += view; return }
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
    }
    private fun select(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        fun click(view: View): Boolean {
            if (view.performClick()) return true
            if (view is ViewGroup) for (i in 0 until view.childCount) if (click(view.getChildAt(i))) return true
            return false
        }
        if (click(tab)) overlay.postInvalidateOnAnimation()
    }
    override fun onPreDraw(): Boolean {
        if (disposed || owner.registry.currentState != Lifecycle.State.RESUMED) return true
        try {
            val activity = activityRef.get() ?: return true
            if (!navigation.isAttachedToWindow || !scene.isAttachedToWindow) { dispose(); return true }
            if (!navigation.isShown) { overlay.visibility = View.GONE; restoreChrome(); return true }
            tabs.clear(); collect(navigation)
            if (tabs.size !in 2..7 || navigation.width <= 0 || scene.width <= 0 || scene.height <= 0) return true
            if (tabCount != tabs.size) {
                tabCount = tabs.size
                ready = false
                android.util.Log.i("CainiaoBottomGlass", "Visible native tabs=$tabCount")
            }
            val density = content.resources.displayMetrics.density
            val width = minOf(content.width - (32 * density).toInt(),
                ((tabCount * 88 + 8) * density).toInt()).coerceAtLeast(1)
            barWidthDp = width / density
            // Component defaults: 64dp track and 56dp indicator. Extra room keeps the pressed lens/shadow unclipped.
            val height = (112 * density).toInt()
            val params = overlay.layoutParams as FrameLayout.LayoutParams
            val bottom = (content.rootView.height * 68f / 2656f - 24 * density).toInt().coerceAtLeast(0)
            if (params.width != content.width || params.height != height || params.bottomMargin != bottom) {
                params.width = content.width; params.height = height; params.bottomMargin = bottom
                overlay.layoutParams = params
            }
            val index = tabs.indexOfFirst { view ->
                view.isSelected || runCatching { view.javaClass.getField("isSelected").getBoolean(view) }.getOrDefault(false)
            }.takeIf { it >= 0 } ?: selected.coerceIn(0, tabCount - 1)
            val changed = selected != index
            selected = index
            dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            labels = tabs.mapIndexed { i, tab -> label(tab).ifBlank { labels.getOrNull(i).orEmpty() } }
            val now = SystemClock.uptimeMillis()
            val nativeSignature = artworkSignature(navigation)
            val needsFrame = !ready || changed || scene.isDirty || nativeSignature != lastArtworkSignature || runningArtwork(navigation)
            if (needsFrame && (changed || now - lastFrame >= 16)) {
                lastFrame = now
                val w = ((width - 8 * density).toInt() / tabCount).coerceAtLeast(1) * tabCount
                val h = (56 * density).toInt().coerceAtLeast(1)
                if (artwork?.width != w || artwork?.height != h) artwork = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                if (!CainiaoArtworkCapture.capture(navigation, artwork!!)) return true
                lastArtworkSignature = nativeSignature
                node.setPosition(0, 0, scene.width, scene.height)
                val recording = node.beginRecording(scene.width, scene.height)
                try { scene.draw(recording) } finally { node.endRecording() }
                ready = true
                generation++
            }
            if (ready) {
                overlay.visibility = View.VISIBLE
                navigation.alpha = 0f
                navigation.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                chrome.forEach { if (it.alpha != 0f) it.alpha = 0f }
                val heights = listOf("navigation_bar_height", "navigation_bar_height_v81012").mapNotNull { name ->
                    val id = scene.resources.getIdentifier(name, "dimen", "com.cainiao.wireless")
                    if (id == 0) null else scene.resources.getDimensionPixelSize(id)
                }
                for (i in 0 until scene.childCount) {
                    val page = scene.getChildAt(i)
                    if (page.paddingBottom > 0 && page.paddingBottom in heights) {
                        padding[page] = page.paddingBottom
                        page.setPadding(page.paddingLeft, page.paddingTop, page.paddingRight, 0)
                    }
                }
            }
        } catch (error: Throwable) {
            android.util.Log.e("CainiaoBottomGlass", "Restoring native bar after component error", error)
            dispose()
        }
        return true
    }
    private fun restoreChrome() {
        navigation.alpha = originalAlpha
        navigation.importantForAccessibility = originalAccessibility
        chromeAlpha.forEach { (view, alpha) -> view.alpha = alpha }
    }
    fun dispose() {
        if (disposed) return
        disposed = true
        if (content.viewTreeObserver.isAlive) content.viewTreeObserver.removeOnPreDrawListener(this)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        overlay.disposeComposition()
        recomposer.cancel(); scope.cancel()
        content.removeView(overlay)
        restoreChrome()
        padding.forEach { (view, original) -> if (view.paddingBottom == 0) view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, original) }
        node.discardDisplayList()
        artwork = null
        resources.close()
    }
}

private class CompositionOwner : LifecycleOwner, SavedStateRegistryOwner {
    val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
    init { controller.performAttach(); controller.performRestore(null); registry.currentState = Lifecycle.State.CREATED }
}

/** Isolated package 0x7e keeps Compose resources/tags separate from Cainiao's 0x7f resources. */
private class EmbeddedResources(activity: Activity) {
    private val loader = ResourcesLoader()
    private val provider: ResourcesProvider
    private val res: Resources
    val context: Context
    init {
        val data = activity.assets.open("liquidtab/liquidbottomtabs-res.apk").use { it.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val archive = File(activity.codeCacheDir, "liquidtabs-$hash.apk")
        if (!archive.exists()) archive.writeBytes(data)
        provider = ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use { ResourcesProvider.loadFromApk(it) }
        loader.addProvider(provider)
        // Use ResourcesManager-owned resources so public loader callbacks work on Android 15 too.
        res = activity.createConfigurationContext(Configuration(activity.resources.configuration)).resources
        res.addLoaders(loader)
        val theme = res.newTheme().apply { setTo(activity.theme) }
        context = object : ContextWrapper(activity) {
            override fun getResources() = res
            override fun getAssets() = res.assets
            override fun getTheme() = theme
            override fun getClassLoader(): ClassLoader = BottomGlass::class.java.classLoader!!
        }
    }
    fun close() { res.removeLoaders(loader); loader.removeProvider(provider); provider.close() }
}

internal fun View.resourceName(): String? = runCatching { resources.getResourceEntryName(id) }.getOrNull()
internal fun View.findNamedView(name: String): View? {
    val id = resources.getIdentifier(name, "id", "com.cainiao.wireless")
    return if (id == 0) null else findViewById(id)
}
private fun isAncestor(parent: View, child: View): Boolean {
    var node: View? = child
    while (node != null) { if (node === parent) return true; node = node.parent as? View }
    return false
}
private fun label(view: View): String {
    if (view is TextView && view.resourceName() in setOf("home_page_nav_tv_name", "tv_name")) return view.text.toString()
    if (view is ViewGroup) for (i in 0 until view.childCount) label(view.getChildAt(i)).takeIf { it.isNotBlank() }?.let { return it }
    return ""
}
private fun artworkSignature(view: View): Long {
    var signature = view.visibility.toLong() * 31 + view.translationY.toBits() + view.alpha.toBits()
    if (view is TextView) signature = signature * 31 + view.text.hashCode() + view.currentTextColor
    if (view is ImageView) view.drawable?.let { signature = signature * 31 + System.identityHashCode(it) + it.level + it.state.contentHashCode() }
    if (view is ViewGroup) for (i in 0 until view.childCount) signature = signature * 31 + artworkSignature(view.getChildAt(i))
    return signature
}
private fun runningArtwork(view: View): Boolean {
    if (view is ImageView && (view.drawable as? Animatable)?.isRunning == true) return true
    if (view is ViewGroup) for (i in 0 until view.childCount) if (runningArtwork(view.getChildAt(i))) return true
    return false
}
