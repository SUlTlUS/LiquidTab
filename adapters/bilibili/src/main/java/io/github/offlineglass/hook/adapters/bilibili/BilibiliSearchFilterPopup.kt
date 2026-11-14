package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zeaze.tianyinwallpaper.backdrop.backdrops.layerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberLayerBackdrop
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import dev.liquidglass.GlassBackdropProvider
import dev.liquidglass.GlassMenuAction
import dev.liquidglass.GlassMenuHighlight
import dev.liquidglass.GlassMenuPlacement
import dev.liquidglass.GlassMorphMenu
import dev.liquidglass.GlassPane
import dev.liquidglass.GlassSourceContentSnapshot
import dev.liquidglass.GlassStandard
import dev.liquidglass.GlassStyle
import dev.liquidglass.GlassTheme
import io.github.offlineglass.hook.MeloXModuleContext
import java.util.WeakHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The host owns filter data and actions. Only its attached panel is replaced. */
internal class BilibiliSearchFilterPopup private constructor(
    private val activity: Activity,
    private val nativePanel: ViewGroup,
    private val dismissControl: View,
    private val anchor: View,
    private val actions: List<GlassMenuAction>,
    private val dark: Boolean,
) : View.OnAttachStateChangeListener {
    companion object {
        fun install(open: (Activity?, ViewGroup) -> Unit) {
            val registered = WeakHashMap<ViewGroup, Unit>()
            val observer = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val layout = param.args.firstOrNull() as? Int ?: return
                    val panel = param.getResult() as? ViewGroup ?: return
                    if (!BilibiliApkContract.isTarget(panel.context) ||
                        layout != BilibiliApkContract.resource(panel.context, "bili_search_filter_popup", "layout") ||
                        registered.put(panel, Unit) != null) return
                    fun onAttached() {
                        val activity = generateSequence(panel.context) { (it as? ContextWrapper)?.baseContext }
                            .filterIsInstance<Activity>().firstOrNull()
                        open(activity, panel)
                    }
                    panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            onAttached()
                        }
                        override fun onViewDetachedFromWindow(v: View) = Unit
                    })
                    if (panel.isAttachedToWindow) onAttached()
                }
            }
            XposedBridge.hookAllMethods(LayoutInflater::class.java, "inflate", observer)
        }

        fun open(activity: Activity, panel: ViewGroup, anchor: View, dark: Boolean): BilibiliSearchFilterPopup? {
            if (!anchor.isShown) return null
            val flow = panel.findViewById<View>(panel.biliId("filter_flow_layout")) as? ViewGroup ?: return null
            val scroll = flow.parent as? ViewGroup ?: return null
            val container = scroll.parent as? ViewGroup ?: return null
            if (container.parent !== panel || scroll.id != scroll.biliId("filter_scroll_view") ||
                container.id != container.biliId("container_list")) return null
            val mask = panel.findViewById<View>(panel.biliId("mask"))
                ?.takeIf { it.parent === panel } ?: return null
            // The host's view binding exposes the FrameLayout root as the
            // dismissal target. Its mask child can be purely decorative.
            val dismissControl = sequenceOf(panel, mask).firstOrNull { it.hasOnClickListeners() } ?: run {
                XposedBridge.log("[LiquidTab][SearchFilter] native dismissal listener unavailable")
                return null
            }
            val actions = readActions(flow) ?: run {
                XposedBridge.log("[LiquidTab][SearchFilter] native options unavailable, children=${flow.childCount}")
                return null
            }
            return runCatching { BilibiliSearchFilterPopup(activity, panel, dismissControl, anchor, actions, dark) }
                .onFailure { XposedBridge.log("[LiquidTab][SearchFilter] $it") }.getOrNull()
        }

        private fun readActions(flow: ViewGroup): List<GlassMenuAction>? {
            val tagId = flow.biliId("tag_search_filter_view_type")
            if (tagId == View.NO_ID) return null
            val groups = ArrayList<GlassMenuAction>()
            var title: String? = null
            var subtitle: String? = null
            val options = ArrayList<GlassMenuAction>()
            fun flush() {
                val heading = title ?: return
                if (options.isNotEmpty()) groups += GlassMenuAction(heading, subtitle = subtitle, subActions = options.toList())
                options.clear()
                subtitle = null
            }
            for (index in 0 until flow.childCount) {
                val row = flow.getChildAt(index)
                if (row.visibility == View.GONE) continue
                when (row.getTag(tagId)) {
                    0 -> {
                        flush()
                        title = (row as? TextView)?.text?.toString()?.takeIf(String::isNotBlank) ?: return null
                    }
                    1 -> {
                        val label = row.findViewById<View>(row.biliId("content_tv")) as? TextView ?: return null
                        options += option(label, row)
                    }
                    2, 4 -> {
                        val dates = listOf("pub_time_start" to "开始日期", "pub_time_end" to "结束日期").map { (id, name) ->
                            val label = (row.findViewById<View>(row.biliId(id)) as? TextView)
                                ?: (row.findViewById<View>(row.biliId("${id}_v2")) as? TextView) ?: return null
                            option(label, label, name)
                        }
                        options += GlassMenuAction("自定义日期", subActions = dates)
                    }
                    3 -> subtitle = (row as? TextView)?.text?.toString()
                    else -> return null
                }
            }
            flush()
            return groups.takeIf { it.isNotEmpty() }
        }

        private fun option(label: TextView, owner: View, title: String? = null): GlassMenuAction {
            val text = label.text.toString()
            return GlassMenuAction(title ?: text, selected = label.isSelected || owner.isSelected,
                subtitle = text.takeIf { title != null && it.isNotBlank() },
                onClick = if (owner.isEnabled && owner.hasOnClickListeners()) ({ owner.performClick() }) else null)
        }
    }

    private class Owner : SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
        val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry
        override val onBackPressedDispatcher = OnBackPressedDispatcher()

        init {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    private val root = activity.window.decorView
    private val owner = Owner()
    private val originalTransitionAlpha = nativePanel.transitionAlpha
    private val anchorTransitionAlpha = anchor.transitionAlpha
    private val sourceIcon = snapshotSourceIcon()
    private val morphStarted = mutableStateOf(false)
    private val returningToNative = mutableStateOf(false)
    private val expanded = mutableStateOf(true)
    private val bounds = mutableStateOf(Rect.Zero)
    private val backdropImage = mutableStateOf<ImageBitmap?>(null)
    private val backdropOffset = mutableStateOf(Offset.Zero)
    private val captureOrigin = IntArray(2)
    private val host = ComposeView(MeloXModuleContext.create(activity))
    private val popupExceptionHandler = CoroutineExceptionHandler { _, failure ->
        restoreNativeAfterFailure(failure)
    }
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob() + popupExceptionHandler)
    private val recomposer = Recomposer(scope.coroutineContext)
    private val window = PopupWindow(host, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, true)
    private var closed = false
    private var anchorHidden = false
    private var returnHandoffStarted = false
    val isOpen: Boolean get() = !closed

    init {
        host.setViewTreeLifecycleOwner(owner)
        host.setViewTreeSavedStateRegistryOwner(owner)
        // The PopupWindow decor has no module lifecycle owner of its own.
        host.setParentCompositionContext(recomposer)
        host.doOnAttach {
            runCatching { mountContent() }.onFailure(::restoreNativeAfterFailure)
        }
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        window.setOnDismissListener { close() }
        nativePanel.addOnAttachStateChangeListener(this)
        // Suppress the native panel in the same attachment pass, before either
        // window can draw it. Keep its regular alpha available to the host.
        nativePanel.transitionAlpha = 0f
        root.post { captureBackdrop(::showWindow) }
    }

    private fun mountContent() {
        if (closed) return
        host.findOnBackInvokedDispatcher()?.let(owner.onBackPressedDispatcher::setOnBackInvokedDispatcher)
        host.setContent {
            val base = if (dark) Color(0xFF17181A) else Color.White
            val backdrop = rememberLayerBackdrop {
                drawRect(base)
                backdropImage.value?.let { drawImage(it, topLeft = backdropOffset.value) }
            }
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                GlassTheme(darkTheme = dark, standard = GlassStandard.Ios27, backgroundColor = base) {
                    GlassBackdropProvider(backdrop) {
                        Box(Modifier.fillMaxSize().onGloballyPositioned { locate() }) {
                            // The sampled layer has popup-wide coordinates and
                            // records only the activity image, outside the menu.
                            Box(Modifier.matchParentSize().layerBackdrop(backdrop))
                            if (returningToNative.value) {
                                val rect = bounds.value
                                val density = LocalDensity.current
                                SourceSurface(
                                    Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                                        .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
                                        .onGloballyPositioned { completeReturn() },
                                )
                            } else if (morphStarted.value) {
                                val rect = bounds.value
                                val clearance = with(LocalDensity.current) { 8.dp.toPx() }
                                // BelowPoint adds 8 dp below the avoided region.
                                // Keep the morph anchor at the real button.
                                val aboveButton = Rect(0f, 0f, rect.right, rect.top - clearance)
                                GlassMorphMenu(expanded.value, rect, actions, dark,
                                    onDismiss = { expanded.value = false },
                                    highlightStyle = GlassMenuHighlight.Ios27,
                                    placement = GlassMenuPlacement.BelowPoint,
                                    avoid = aboveButton,
                                    returnIntoSource = true,
                                    sourceContentSnapshot = sourceIcon,
                                    sourceSurface = { SourceSurface(Modifier.fillMaxSize()) },
                                    onReturnComplete = { returningToNative.value = true })
                            } else if (!bounds.value.isEmpty) {
                                // Hold the original appearance in place until a
                                // clean frame without the native button is sampled.
                                Canvas(Modifier.matchParentSize().onGloballyPositioned { prepareMorph() }) {
                                    val rect = bounds.value
                                    // The released glass still extends outside its layout bounds.
                                    val padding = 16.dp.toPx()
                                    clipRect(rect.left - padding, rect.top - padding,
                                        rect.right + padding, rect.bottom + padding) {
                                        backdropImage.value?.let { drawImage(it, topLeft = backdropOffset.value) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
    }

    @Composable
    private fun SourceSurface(modifier: Modifier) {
        Box(modifier) {
            GlassPane(Modifier.fillMaxSize(), GlassStyle.regular(dark))
            sourceIcon?.let {
                Image(it.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
        }
    }

    private fun restoreNativeAfterFailure(failure: Throwable) {
        XposedBridge.log("[LiquidTab][SearchFilter] glass popup failed: ${failure.stackTraceToString()}")
        // Popup attachment and composition can be inside the window traversal.
        root.post { close(dismissNative = false) }
    }

    private fun locate() {
        if (closed || !anchor.isAttachedToWindow || anchor.width <= 0 || anchor.height <= 0) return
        val hostPosition = IntArray(2).also(host::getLocationOnScreen)
        val anchorPosition = IntArray(2).also(anchor::getLocationOnScreen)
        val x = (anchorPosition[0] - hostPosition[0]).toFloat()
        val y = (anchorPosition[1] - hostPosition[1]).toFloat()
        bounds.value = Rect(x, y, x + anchor.width, y + anchor.height)
        backdropOffset.value = Offset(
            (captureOrigin[0] - hostPosition[0]).toFloat(),
            (captureOrigin[1] - hostPosition[1]).toFloat(),
        )
    }

    private fun snapshotSourceIcon(): GlassSourceContentSnapshot? {
        val icon = anchor.findViewById<View>(anchor.biliId("filter_icon")) as? ImageView ?: return null
        val drawable = icon.drawable ?: return null
        if (anchor.width <= 0 || anchor.height <= 0) return null
        val image = Bitmap.createBitmap(anchor.width, anchor.height, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(image)
        canvas.translate((icon.left + icon.paddingLeft).toFloat(), (icon.top + icon.paddingTop).toFloat())
        canvas.concat(icon.imageMatrix)
        drawable.draw(canvas)
        return GlassSourceContentSnapshot(image.asImageBitmap(), anchor.width, anchor.height, System.nanoTime())
    }

    private fun prepareMorph() {
        if (closed || anchorHidden) return
        anchorHidden = true
        setAnchorAlpha(0f)
        afterActivityFrame {
            captureBackdrop {
                locate()
                morphStarted.value = true
            }
        }
    }

    private fun completeReturn() {
        if (closed || returnHandoffStarted) return
        returnHandoffStarted = true
        root.post {
            if (closed) return@post
            if (nativePanel.isAttachedToWindow) dismissControl.performClick()
            setAnchorAlpha(anchorTransitionAlpha)
            anchorHidden = false
            // Keep the final pane visible until the Activity has drawn the
            // restored button, then remove the popup window in one handoff.
            afterActivityFrame { close(dismissNative = false) }
        }
    }

    private fun setAnchorAlpha(alpha: Float) {
        anchor.transitionAlpha = alpha
        // Its glass is painted by the category row's shared material.
        (anchor.parent as? View)?.invalidate()
    }

    private fun afterActivityFrame(action: () -> Unit) {
        var completed = false
        val callback = Runnable {
            if (closed || completed) return@Runnable
            completed = true
            action()
        }
        if (root.isHardwareAccelerated && root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.registerFrameCommitCallback { root.post(callback) }
            root.invalidate()
            root.postDelayed(callback, 150L)
        } else {
            root.postOnAnimation(callback)
        }
    }

    private fun captureBackdrop(onReady: () -> Unit) {
        if (closed) return
        val width = root.width
        val height = root.height
        if (width <= 0 || height <= 0) {
            backdropImage.value = null
            onReady()
            return
        }
        root.getLocationOnScreen(captureOrigin)
        val origin = IntArray(2).also(root::getLocationInWindow)
        val region = AndroidRect(origin[0], origin[1], origin[0] + width, origin[1] + height)
        val image = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
        if (image == null) {
            backdropImage.value = null
            onReady()
            return
        }
        runCatching {
            PixelCopy.request(activity.window, region, image, { result ->
                if (closed) {
                    image.recycle()
                    return@request
                }
                backdropImage.value = if (result == PixelCopy.SUCCESS) image.asImageBitmap() else {
                    image.recycle()
                    null
                }
                onReady()
            }, Handler(Looper.getMainLooper()))
        }.onFailure {
            image.recycle()
            backdropImage.value = null
            onReady()
        }
    }

    private fun showWindow() {
        if (closed) return
        runCatching { window.showAtLocation(root, Gravity.TOP or Gravity.START, 0, 0) }
            .onFailure(::restoreNativeAfterFailure)
    }

    fun close(dismissNative: Boolean = true) {
        if (closed) return
        closed = true
        nativePanel.removeOnAttachStateChangeListener(this)
        try {
            window.dismiss()
            host.disposeComposition()
            owner.registry.currentState = Lifecycle.State.DESTROYED
            recomposer.cancel()
            scope.cancel()
            backdropImage.value = null
            if (dismissNative && nativePanel.isAttachedToWindow) dismissControl.performClick()
        } finally {
            if (anchorHidden) setAnchorAlpha(anchorTransitionAlpha)
            nativePanel.transitionAlpha = originalTransitionAlpha
        }
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) {
        if (!returningToNative.value) close(dismissNative = false)
    }
}
