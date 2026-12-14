package io.github.offlineglass.hook.adapters

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.FrameLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.targets.TargetSpec
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Selectors describe observed host resources, never a host-version allowlist. */
internal data class VirtualNavigationProfile(
    val activityNames: Set<String>,
    val sourceResourceNames: Set<String> = emptySet(),
    val labelResourceNames: Set<String> = emptySet(),
    val requiredLabelResourceNames: Set<String> = emptySet(),
    val labelTexts: Set<String> = emptySet(),
    val requiredLabelTexts: Set<String> = emptySet(),
    val minSlots: Int = 2,
    val maxSlots: Int = 7,
    val resolveDescendantLabels: Boolean = false,
    val hardwareCapture: Boolean = false,
)

/** Bridges a native virtual accessibility row to the ordinary Sketch glass host. */
internal abstract class VirtualNavigationAdapter(
    final override val key: String,
    private val profile: VirtualNavigationProfile,
) : TargetAdapter {
    final override val ownsNavigationFinding = true
    final override val ownsNavigationTap = true
    final override val preserveMeloXNativeSlotContent = true
    final override val preserveNativeParentBackground = true
    final override val preserveNativeSourceMetrics = true
    final override val nativeSelectionReliable = true
    final override val hasPerFrameScene = true
    final override val navigationImmersionOverride = false
    final override val skipNavigationSnapshot: Boolean get() = profile.hardwareCapture
    private val proxies = WeakHashMap<ViewGroup, WeakReference<VirtualNavigationProxy>>()

    /** Some hosts render selected state without exposing it in accessibility semantics. */
    protected open fun selectedLabelFor(owner: View): String? = null
    protected open fun reportNavigationStatus(status: String) = Unit

    final override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val activity = root.navigationActivity() ?: run {
            reportNavigationStatus("activity-unavailable rootContext=${root.context.javaClass.name}")
            return null
        }
        if (activity.javaClass.name !in profile.activityNames) return null
        reportNavigationStatus("scan-started activity=${activity.javaClass.name}")
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val existing = proxies[content]?.get()
        if (existing != null && existing.parent === content && existing.refresh(true) && existing.captureReady()) {
            return NavigationCandidate(existing, existing.tabs.size, 1000)
        }
        existing?.stop()
        val stack = ArrayDeque<View>()
        stack += root
        var visited = 0
        var providers = 0
        while (stack.isNotEmpty() && visited++ < 2000) {
            val view = stack.removeLast()
            if (view is AdapterOwnedOverlay || view is GlassHostLayout) continue
            if (view is ViewGroup && view.isShown && view.width > 0 && view.height > 0) {
                val permitted = profile.sourceResourceNames.isEmpty() || generateSequence(view as View?) {
                    it.parent as? View
                }.take(5).any { AdapterNavigationSearch.resourceEntryName(it) in profile.sourceResourceNames }
                val provider = if (permitted) runCatching { view.accessibilityNodeProvider }.getOrNull() else null
                if (provider != null) {
                    providers++
                    val row = VirtualNavigationProxy(view, provider, content, profile,
                        { selectedLabelFor(view) }, ::reportNavigationStatus)
                    if (row.refresh(true) && row.captureReady() && VirtualNavigationClip.attach(view, row)) {
                        content.addView(row, FrameLayout.LayoutParams(row.width, row.height))
                        row.position()
                        proxies[content] = WeakReference(row)
                        reportNavigationStatus("ready slots=${row.tabs.size}")
                        return NavigationCandidate(row, row.tabs.size, 1000)
                    }
                    row.stop()
                }
                for (i in view.childCount - 1 downTo 0) stack += view.getChildAt(i)
            }
        }
        if (providers == 0) reportNavigationStatus("provider-unavailable")
        return null
    }

    final override fun acceptsNavigationSource(navigation: ViewGroup) =
        navigation is VirtualNavigationProxy && navigation.refresh(true)
    final override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) =
        (group as? VirtualNavigationProxy)?.tabs?.size
    final override fun createNavigationState(context: Context): AppNavigationState = VirtualNavigationState()
}

private fun Context.activity(): Activity? {
    var current: Context = this
    repeat(12) {
        if (current is Activity) return current as Activity
        current = (current as? ContextWrapper)?.baseContext ?: return null
    }
    return null
}

/** DecorView is backed by Application context; content views retain the Activity. */
private fun View.navigationActivity(): Activity? {
    fun matching(context: Context): Activity? = context.activity()?.takeIf {
        !it.isDestroyed && it.window?.decorView === rootView
    }
    matching(context)?.let { return it }
    findViewById<View>(android.R.id.content)?.let { matching(it.context)?.let { a -> return a } }
    val stack = ArrayDeque<View>()
    stack += this
    var visited = 0
    while (stack.isNotEmpty() && visited++ < 2000) {
        val view = stack.removeLast()
        if (view is AdapterOwnedOverlay || view is GlassHostLayout) continue
        matching(view.context)?.let { return it }
        if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) stack += view.getChildAt(i)
    }
    return null
}

internal data class VirtualTab(val id: Int, val label: String, val bounds: Rect, val selected: Boolean)

private fun Rect.geometry() = VirtualNavigationBounds(left, top, right, bottom)

private class VirtualNavigationProxy(
    val owner: ViewGroup,
    private val provider: AccessibilityNodeProvider,
    private val content: ViewGroup,
    private val profile: VirtualNavigationProfile,
    private val selectedLabel: () -> String?,
    private val reportStatus: (String) -> Unit,
) : FrameLayout(owner.context), AdapterOwnedOverlay {
    init {
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
    var tabs: List<VirtualTab> = emptyList(); private set
    var nativeBounds = Rect(); private set
    var suppress = false
        set(value) {
            if (field != value) { field = value; owner.invalidate() }
        }
    var capturing = false
    private var lastRead = 0L
    private var valid = false
    private var snapshot: Bitmap? = null
    private var lastCapture = 0L
    private var captureValid = false
    private var lastTapAt = 0L
    private var lastArtworkHash = 0
    private var lastArtworkWidth = 0
    private var lastArtworkHeight = 0
    private var lastPositionedOriginX = Int.MIN_VALUE
    private var lastPositionedOriginY = Int.MIN_VALUE
    private val lastPositionedBounds = Rect()
    private var lastPositionedCount = -1
    private val scratchOrigin = IntArray(2)
    var artworkRevision = 0L; private set
    var nativePanelDark: Boolean? = null; private set
    private val captureNode by lazy { RenderNode("LiquidTabVirtualNavigationCapture") }
    private var captureRenderer: HardwareRenderer? = null
    private var captureReader: ImageReader? = null
    private val allowed = resolveLabels(profile.labelResourceNames) + profile.labelTexts
    private val required = resolveLabels(profile.requiredLabelResourceNames) + profile.requiredLabelTexts
    private fun resolveLabels(names: Set<String>) = names.mapNotNull { name ->
        val id = resources.getIdentifier(name, "string", context.packageName)
        if (id != 0) runCatching { resources.getString(id) }.getOrNull() else null
    }.toSet()
    private val requiredResolvedCount = resolveLabels(profile.requiredLabelResourceNames).size
    private val childIdMethod by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityNodeInfo::class.java.getDeclaredMethod("getChildId", Int::class.javaPrimitiveType).apply { isAccessible = true }
    }

    fun markInteraction() {
        lastTapAt = SystemClock.uptimeMillis()
    }

    fun refresh(force: Boolean = false): Boolean {
        val now = SystemClock.uptimeMillis()
        val interval = if (valid && now - lastTapAt >= 1_200L) 480L else 160L
        if (!force && now - lastRead < interval) return valid
        lastRead = now
        valid = false
        if (!owner.isShown || !owner.isAttachedToWindow) { suppress = false; return false }
        val all = runCatching { readTabs() }.getOrElse {
            reportStatus("node-read-failed ${it.javaClass.simpleName}")
            emptyList()
        }
        val nativeSelectedLabel = selectedLabel()
        val rootBounds = Rect().also { content.getGlobalVisibleRect(it) }
        val candidates = all.filter { tab ->
            tab.bounds.centerY() > rootBounds.top + rootBounds.height() * .6f &&
                (profile.labelResourceNames.isEmpty() && profile.labelTexts.isEmpty() ||
                    allowed.any { tab.label == it || tab.label.startsWith("$it,") })
        }.map { tab ->
            if (nativeSelectedLabel == null) tab else tab.copy(selected =
                tab.label == nativeSelectedLabel || tab.label.startsWith("$nativeSelectedLabel,"))
        }
        val rows = candidates.map { pivot -> candidates.filter {
            kotlin.math.abs(it.bounds.centerY() - pivot.bounds.centerY()) <= 18f * resources.displayMetrics.density
        }.sortedBy { it.bounds.left } }.distinctBy { it.map(VirtualTab::id) }
        val found = rows.filter { row ->
            VirtualNavigationRowPolicy.valid(row.map { it.bounds.geometry() }, row.count { it.selected }, rootBounds.geometry(),
                resources.displayMetrics.density, profile.minSlots, profile.maxSlots) &&
                (required.isEmpty() && profile.requiredLabelResourceNames.isEmpty() ||
                    requiredResolvedCount == profile.requiredLabelResourceNames.size &&
                    required.all { text -> row.any { it.label == text || it.label.startsWith("$text,") } })
        }.singleOrNull()
        if (found == null) {
            reportStatus("row-unavailable actions=${all.size} candidates=${candidates.size} nativeSelection=${nativeSelectedLabel != null}")
            suppress = false; return false
        }
        if (tabs.isNotEmpty() && tabs.size != found.size) { suppress = false; return false }
        tabs = found
        nativeBounds = Rect(found.minOf { it.bounds.left }, found.minOf { it.bounds.top },
            found.maxOf { it.bounds.right }, found.maxOf { it.bounds.bottom })
        if (childCount != found.size) {
            removeAllViews()
            found.indices.forEach { index -> addView(object : View(context) {
                override fun onDraw(canvas: Canvas) {
                    val tab = tabs.getOrNull(index) ?: return
                    val image = snapshot ?: return
                    if (image.isRecycled) return
                    val rect = Rect(tab.bounds).apply { offset(-nativeBounds.left, -nativeBounds.top) }
                    canvas.drawBitmap(image, rect, Rect(0, 0, width, height), null)
                }
            }) }
        }
        found.forEachIndexed { i, tab ->
            getChildAt(i).apply { contentDescription = tab.label; isSelected = tab.selected; isClickable = true }
        }
        position()
        valid = true
        return true
    }

    fun position() {
        content.getLocationOnScreen(scratchOrigin)
        val w = nativeBounds.width(); val h = nativeBounds.height()
        if (w <= 0 || h <= 0) return
        val ox = scratchOrigin[0]; val oy = scratchOrigin[1]
        if (ox == lastPositionedOriginX && oy == lastPositionedOriginY &&
            lastPositionedBounds == nativeBounds && lastPositionedCount == childCount) return
        lastPositionedOriginX = ox; lastPositionedOriginY = oy
        lastPositionedBounds.set(nativeBounds); lastPositionedCount = childCount
        layoutParams?.let { p ->
            p.width = w; p.height = h
            if (p is FrameLayout.LayoutParams) { p.leftMargin = nativeBounds.left - ox; p.topMargin = nativeBounds.top - oy }
        }
        measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        layout(nativeBounds.left - ox, nativeBounds.top - oy, nativeBounds.right - ox, nativeBounds.bottom - oy)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        tabs.forEachIndexed { i, tab -> getChildAt(i)?.layout(tab.bounds.left - nativeBounds.left, 0,
            tab.bounds.right - nativeBounds.left, nativeBounds.height()) }
    }

    private fun readTabs(): List<VirtualTab> {
        val result = ArrayList<VirtualTab>()
        val nodes = ArrayList<VirtualNavigationNode>()
        val parents = HashMap<Int, Int>()
        val queue = ArrayDeque<Int>(); queue += View.NO_ID
        val visited = HashSet<Int>()
        val childId = childIdMethod
        while (queue.isNotEmpty() && visited.size < 384) {
            val id = queue.removeFirst()
            if (!visited.add(id)) continue
            val node = provider.createAccessibilityNodeInfo(id) ?: continue
            try {
                if (profile.resolveDescendantLabels) {
                    val visible = node.isVisibleToUser && node.isEnabled
                    val bounds = Rect().also(node::getBoundsInScreen)
                    nodes += VirtualNavigationNode(id, parents[id],
                        if (visible) listOfNotNull(node.contentDescription, node.text)
                            .map { it.toString().trim() }.filter { it.isNotEmpty() } else emptyList(),
                        bounds.geometry(), visible && node.isClickable && !bounds.isEmpty,
                        node.isSelected || node.isChecked)
                }
                if (node.isVisibleToUser && node.isEnabled && node.isClickable) {
                    val label = (node.contentDescription ?: node.text)?.toString()?.trim().orEmpty()
                    val bounds = Rect().also(node::getBoundsInScreen)
                    if (label.isNotEmpty() && !bounds.isEmpty) result += VirtualTab(id, label, bounds, node.isSelected || node.isChecked)
                }
                for (index in 0 until node.childCount) {
                    val packed = childId.invoke(node, index) as Long
                    val child = (packed ushr 32).toInt()
                    if (child != View.NO_ID) {
                        parents.putIfAbsent(child, id)
                        queue += child
                    }
                }
            } finally { @Suppress("DEPRECATION") node.recycle() }
        }
        if (!profile.resolveDescendantLabels) return result
        return VirtualNavigationLabels.resolve(nodes, allowed).map {
            VirtualTab(it.id, it.labels.single(), Rect(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom), it.selected)
        }
    }

    fun click(index: Int): Boolean {
        val before = tabs.getOrNull(index) ?: return false
        if (!refresh(true)) return false
        val current = tabs.getOrNull(index) ?: return false
        if (!VirtualNavigationRowPolicy.sameAction(before.id, before.label, current.id, current.label)) return false
        return runCatching { provider.performAction(current.id, AccessibilityNodeInfo.ACTION_CLICK, null) }.getOrDefault(false)
    }

    fun captureReady(): Boolean {
        if (!valid || nativeBounds.width() <= 0 || nativeBounds.height() <= 0) return false
        val now = SystemClock.uptimeMillis()
        val interval = if (captureValid && now - lastTapAt >= 1_200L) 480L else 160L
        if (now - lastCapture < interval) return captureValid
        lastCapture = now
        captureValid = false
        val location = IntArray(2); owner.getLocationOnScreen(location)
        capturing = true
        val bitmap = try {
            runCatching {
                if (profile.hardwareCapture) {
                    val w = nativeBounds.width(); val h = nativeBounds.height()
                    if (captureReader?.width != w || captureReader?.height != h) {
                        releaseHardwareCapture()
                        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2,
                            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
                        val renderer = HardwareRenderer()
                        try {
                            renderer.apply {
                                isOpaque = false
                                setSurface(reader.surface)
                                setContentRoot(captureNode)
                            }
                            captureRenderer = renderer
                            captureReader = reader
                        } catch (error: Throwable) { renderer.destroy(); reader.close(); throw error }
                    }
                    captureNode.setPosition(0, 0, nativeBounds.width(), nativeBounds.height())
                    val recording = captureNode.beginRecording(nativeBounds.width(), nativeBounds.height())
                    try {
                        recording.translate((location[0] - nativeBounds.left).toFloat(), (location[1] - nativeBounds.top).toFloat())
                        owner.draw(recording)
                    } finally { captureNode.endRecording() }
                    captureRenderer!!.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                    val image = captureReader!!.acquireLatestImage() ?: error("Hardware capture frame unavailable")
                    try {
                        val buffer = image.hardwareBuffer ?: error("Hardware capture buffer unavailable")
                        try {
                            val hardware = Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB))
                                ?: error("Hardware capture bitmap unavailable")
                            try { hardware.copy(Bitmap.Config.ARGB_8888, true) } finally { hardware.recycle() }
                        } finally { buffer.close() }
                    } finally { image.close() }
                } else {
                    val software = Bitmap.createBitmap(nativeBounds.width(), nativeBounds.height(), Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(software)
                        canvas.translate((location[0] - nativeBounds.left).toFloat(), (location[1] - nativeBounds.top).toFloat())
                        owner.draw(canvas)
                        software
                    } catch (error: Throwable) { software.recycle(); throw error }
                }
            }.onFailure {
                val cause = it.cause ?: it
                reportStatus("capture-failed ${cause.javaClass.simpleName}: ${cause.message?.take(160)}")
            }.getOrNull()
        } finally { capturing = false }
        if (bitmap == null) { suppress = false; return false }
        val status = stripFlatBackground(bitmap)
        if (status == 0) {
            reportStatus("capture-rejected flat-panel-or-artwork-unavailable")
            bitmap.recycle(); suppress = false; return false
        }
        if (status == 2) {
            bitmap.recycle()
            captureValid = true
            return true
        }
        // Hardware display lists may still hold the previous bitmap until their next frame.
        snapshot = bitmap
        captureValid = true
        artworkRevision++
        for (i in 0 until childCount) getChildAt(i).invalidate()
        reportStatus(if (profile.hardwareCapture) "capture-ready hardware" else "capture-ready software")
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (captureReady()) snapshot?.let { canvas.drawBitmap(it, null, Rect(0, 0, width, height), null) }
    }

    /**
     * A flat native panel is not artwork. Preserve icon/text alpha, reject textured panels.
     * Returns 0 if rejected, 1 if updated, 2 if identical to the retained snapshot.
     */
    private fun stripFlatBackground(bitmap: Bitmap): Int {
        val w = bitmap.width; val h = bitmap.height
        val pixels = IntArray(w * h); bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val panelColor = pixels[0]
        if (!VirtualNavigationPixels.removeFlatPanel(w, h, pixels, unmatte = profile.hardwareCapture)) return 0
        var hash = 17 * 31 + panelColor
        for (pixel in pixels) hash = 31 * hash + pixel
        if (snapshot?.isRecycled == false && w == lastArtworkWidth && h == lastArtworkHeight && hash == lastArtworkHash) {
            if (profile.hardwareCapture) nativePanelDark = VirtualNavigationPixels.isDarkPanel(panelColor)
            return 2
        }
        lastArtworkWidth = w
        lastArtworkHeight = h
        lastArtworkHash = hash
        if (profile.hardwareCapture) nativePanelDark = VirtualNavigationPixels.isDarkPanel(panelColor)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        return 1
    }

    fun stop() {
        suppress = false
        owner.invalidate()
        (parent as? ViewGroup)?.removeView(this)
        snapshot = null
        releaseHardwareCapture()
    }

    private fun releaseHardwareCapture() {
        captureRenderer?.destroy()
        if (captureReader != null) captureNode.discardDisplayList()
        captureReader?.close()
        captureRenderer = null
        captureReader = null
    }
}

private class VirtualNavigationState : AppNavigationState {
    private var source: VirtualNavigationProxy? = null
    private var lastArtworkRevision = -1L
    private var lastSelection = -1
    override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { this.source = source as? VirtualNavigationProxy }
    override fun meloXLabel(index: Int) = source?.tabs?.getOrNull(index)?.label
    override fun resolveAutoDarkMode(host: View): Boolean? = source?.nativePanelDark
    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        val row = source as? VirtualNavigationProxy ?: return null
        this.source = row
        if (!row.refresh()) return null
        return row.tabs.indexOfFirst { it.selected }.takeIf { it >= 0 }
    }
    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int) =
        (source as? VirtualNavigationProxy)?.click(index) == true
    override fun onTapSucceeded(requestRefresh: (Long) -> Unit) {
        source?.markInteraction()
        longArrayOf(0L, 80L, 240L, 500L, 1_000L).forEach(requestRefresh)
    }
    override fun pageAllowsNavigation(root: View?) = source?.let { it.refresh() && it.captureReady() } == true
    override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
        density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
        val row = source as? VirtualNavigationProxy ?: return
        this.source = row
        val hide = enabled && host.isShown && row.refresh() && row.captureReady()
        val selection = row.tabs.indexOfFirst { it.selected }
        if (hide && (lastArtworkRevision != row.artworkRevision || lastSelection != selection)) {
            lastArtworkRevision = row.artworkRevision
            lastSelection = selection
            host.postInvalidateOnAnimation()
        }
        if (row.suppress != hide) { row.suppress = hide; row.owner.invalidate() }
    }
    override fun dispose() { source?.stop(); source = null }
}

/** Only the observed row is clipped; capturing its artwork bypasses this hook. */
private object VirtualNavigationClip {
    private val rows = WeakHashMap<ViewGroup, WeakReference<VirtualNavigationProxy>>()
    private val hooked = HashSet<Class<*>>()
    fun attach(owner: ViewGroup, proxy: VirtualNavigationProxy): Boolean = runCatching {
        val type = generateSequence(owner.javaClass as Class<*>?) { it.superclass }.first {
            it.declaredMethods.any { m -> m.name == "dispatchDraw" && m.parameterTypes.contentEquals(arrayOf(Canvas::class.java)) }
        }
        if (type !in hooked) {
            val states = WeakHashMap<XC_MethodHook.MethodHookParam, Pair<Canvas, Int>>()
            val hooks = XposedBridge.hookAllMethods(type, "dispatchDraw", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? ViewGroup ?: return
                    val row = rows[view]?.get() ?: return
                    if (!row.suppress || row.capturing || !row.isAttachedToWindow) return
                    val canvas = param.args.firstOrNull() as? Canvas ?: return
                    val loc = IntArray(2); view.getLocationOnScreen(loc)
                    val rect = Rect(row.nativeBounds).apply { offset(-loc[0], -loc[1]) }
                    states[param] = canvas to canvas.save()
                    canvas.clipOutRect(rect)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    states.remove(param)?.let { (canvas, count) -> canvas.restoreToCount(count) }
                }
            })
            check(hooks.isNotEmpty())
            hooked += type
        }
        rows[owner] = WeakReference(proxy)
        true
    }.getOrDefault(false)
}
