package io.github.offlineglass.rendering

import android.content.Context
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** View bridge adapted from liquidglass_sketch's ColorOs17ProgressiveBlur.
 * Preserves its ROM/SDK/settings gates and Settings' 30 -> 0 / speed 3 API.
 * The sibling pager supplies the fallback and the sampleable optical backdrop. */
internal class ProgressiveBackdropBlur(
    context: Context, private val sceneName: String = "dynamic", nativeEffectHost: View? = null,
) : View(context) {
    private val effectView = nativeEffectHost ?: this
    private var blurTop = 0
    private var blurHeight = 0
    private var properties: Map<String, String>? = null
    private var propertyProbePending = false
    private var settingsDirty = true
    private var settingsEnabled = false
    private var setBackgroundEffect: Method? = null
    private var createEffect: Method? = null
    private var failed = false
    private var observing = false
    private var native = false
    private var strength = 1f
    private var dark = false
    private var effectKey: Boolean? = null
    private var source: View? = null
    private var decision = ""
    private val main = Handler(Looper.getMainLooper())
    private val node = RenderNode("LiquidTabProgressiveFallback")
    private val renderNodeField = runCatching {
        View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
    }.getOrNull()
    private var sampledNode: RenderNode? = null
    private var sampleKey: SampleKey? = null
    private var backdropKey: RetainedBackdropKey? = null
    private var maskStart = Float.NaN
    private var maskEnd = Float.NaN
    private var maskGradient: Shader? = null
    private var fallbackMask: Shader? = null
    private var fallbackMaskTop = Float.NaN
    private var fallbackMaskHeight = Float.NaN
    private var fallbackBlurRadius = Float.NaN
    private val sourcePosition = IntArray(2)
    private val position = IntArray(2)
    private val childPosition = IntArray(2)
    private val sampleRootPosition = IntArray(2)
    private val visibleRect = Rect()
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    var skin: View? = null
        set(value) { if (field !== value || value?.isDirty == true) { field = value; invalidate() } }
    var skinArtwork: android.graphics.Bitmap? = null
        set(value) { if (field !== value) { field = value; invalidate() } }
    private val skinArtworkPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val skinArtworkBounds = android.graphics.RectF()
    var skinWindowOrigin: Point? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    private var displayedSkinAlpha = 96f
    private val skinAnimator = android.animation.ValueAnimator().apply {
        duration = 220L
        interpolator = android.view.animation.DecelerateInterpolator()
        addUpdateListener { displayedSkinAlpha = it.animatedValue as Float; invalidate() }
    }
    var skinAlpha = 96
        set(value) {
            val next = value.coerceIn(0, 255)
            if (field == next) return
            field = next
            skinAnimator.cancel()
            if ((skin == null && skinArtwork == null) || !isAttachedToWindow) displayedSkinAlpha = next.toFloat()
            else { skinAnimator.setFloatValues(displayedSkinAlpha, next.toFloat()); skinAnimator.start() }
            invalidate()
        }
    /**
     * Confine the themed skin to the progressive band. Without this the skin is
     * painted across the whole view, which on a header-mounted blur covers the
     * native controls and glass sitting above the fade band.
     */
    var clipSkinToViewport = false
    /**
     * Search pages draw full-viewport container backgrounds behind their tabs.
     * Replaying those parent nodes together with every child creates an opaque
     * second background layer over the page. Sample the leaf ink instead and
     * leave the native page background in its original layer.
     */
    var sampleVisibleContentOnly = false
        set(value) {
            if (field == value) return
            field = value
            backdropKey = null
            sampleKey = null
            invalidate()
        }
    /** Never re-record native chrome as a blurred ghost when a source pager
     * temporarily includes its toolbar or tab strip during a page transition. */
    var excludedSampleRoots: Set<View> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            backdropKey = null
            sampleKey = null
            invalidate()
        }
    /** Shift the sampled content, not the app's actual layout or touch targets. */
    var sampleContentOffsetY = 0
        set(value) {
            if (field == value) return
            field = value
            backdropKey = null
            sampleKey = null
            invalidate()
        }
    /**
     * The ROM-native gradient effect composites outside the display list and
     * installs an opaque gradient background on this view. On a page whose
     * band is mostly a flat colour that reads as a solid plate, so a caller
     * can opt out and use drawFallback()'s own content composite instead.
     * Home and Netease keep the native path untouched.
     */
    var allowNative = true
        set(value) {
            if (field == value) return
            field = value
            settingsDirty = true
            refresh()
        }
    /** Opacity of the blurred content layer; < 255 lets crisp native content
     *  show through instead of a flat colour plate. */
    var fallbackOpacity = 255
        set(value) { field = value.coerceIn(0, 255); invalidate() }
    /** Fraction of the band that stays at full strength before the fade. */
    var flatFadeStart = 0f
        set(value) {
            val next = value.coerceIn(0f, .9f)
            if (field == next) return
            field = next
            fallbackMask = null
            sampleKey = null
            invalidate()
        }
    /** A 16dp radius turns small text into a flat wash; pages with sparse
     *  content can dial it down so the entries stay recognisable. */
    var fallbackBlurDp = 16f
        set(value) { field = value.coerceAtLeast(1f); fallbackBlurRadius = Float.NaN; invalidate() }
    var fallbackBackdropColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            sampleKey = null
            invalidate()
        }
    var smoothFallbackFade = false
        set(value) {
            if (field == value) return
            field = value
            fallbackMask = null
            sampleKey = null
            invalidate()
        }

    fun setStrength(value: Float) {
        val next = value.coerceIn(0f, 1f)
        if (strength == next) return
        strength = next
        effectKey = null
        sampleKey = null
        refresh()
        invalidate()
    }
    private val layerPaint = Paint()
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { settingsDirty = true; refresh() }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

    fun setBlurViewport(top: Int, height: Int) {
        if (blurTop == top && blurHeight == height) return
        blurTop = top
        blurHeight = height
        invalidate()
    }

    fun update(dark: Boolean, source: View?) {
        val safeSource = source?.takeUnless { candidate ->
            generateSequence(this as View?) { it.parent as? View }.any { it === candidate }
        }
        val changed = this.dark != dark || this.source !== safeSource
        this.dark = dark
        this.source = safeSource
        // App pre-draw updates are frequent; system settings are observer-owned.
        if (changed) refresh()
        if (changed || !native && safeSource?.isDirty == true) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        settingsDirty = true
        try {
            observing = true
            context.contentResolver.registerContentObserver(Settings.System.getUriFor("system_material_blur_enable"), false, observer)
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor("disable_window_blurs"), false, observer)
        } catch (error: Exception) { report("fallback: observer ${error.javaClass.simpleName}") }
        if (properties == null && !propertyProbePending) {
            propertyProbePending = true
            Thread({
                val values = listOf("ro.build.version.oplusrom", "ro.build.version.opporom", "persist.sys.oplus.anim_level")
                    .associateWith { key -> readProperty(key) }
                main.post {
                    propertyProbePending = false
                    properties = values
                    if (isAttachedToWindow) refresh()
                }
            }, "LiquidTab-ColorOs17Probe").apply { isDaemon = true }.start()
        }
        refresh()
    }

    private fun refresh() {
        if (!isAttachedToWindow) return
        val props = properties
        val rom = props?.get("ro.build.version.oplusrom").orEmpty().ifEmpty { props?.get("ro.build.version.opporom").orEmpty() }
        val supported = Regex("^(?:ColorOS\\s*)?[vV]?17(?:\\.|$)", RegexOption.IGNORE_CASE).containsMatchIn(rom)
        if (settingsDirty && props != null) {
            settingsEnabled = runCatching {
                Settings.System.getInt(context.contentResolver, "system_material_blur_enable", 0) == 1 &&
                    Settings.Global.getInt(context.contentResolver, "disable_window_blurs", 0) == 0
            }.getOrDefault(false)
            settingsDirty = false
        }
        val enabled = strength > 0f && allowNative && settingsEnabled &&
            props?.get("persist.sys.oplus.anim_level")?.trim()?.toIntOrNull() in 1..2
        if (props == null || !supported || !enabled || failed) {
            clearNative()
            if (effectView.background != null) effectView.background = null
            if (props != null) report("fallback: rom=$rom enabled=$enabled failed=$failed")
            return
        }
        try {
            check(isHardwareAccelerated) { "Hardware acceleration unavailable" }
            if (createEffect == null) {
                val version = Class.forName("com.oplus.os.OplusBuild\$VERSION")
                val major = version.getField("SDK_VERSION").getInt(null)
                val minor = version.getField("SDK_SUB_VERSION").getInt(null)
                check(major > 33 || major == 33 && minor >= 34) { "Unsupported Oplus SDK $major.$minor" }
                createEffect = Class.forName("com.oplus.graphics.OplusRenderEffect").getMethod("createGradientBlurEffect",
                    Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                setBackgroundEffect = Class.forName("com.oplus.view.OplusViewBackgroundRenderEffect").getMethod(
                    "setBackgroundRenderEffect", RenderEffect::class.java, View::class.java)
            }
            if (effectKey != dark || !native) {
                val surface = if (dark) 0x18191B else 0xFFFFFF
                val colors = if (dark) intArrayOf(0x66000000 or surface, surface)
                    else intArrayOf(0xFF000000.toInt() or surface, 0xB2000000.toInt() or surface, surface)
                effectView.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
                    setColors(colors, if (dark) floatArrayOf(0f, 1f) else floatArrayOf(0f, .6f, 1f))
                    alpha = (strength * 255).roundToInt()
                }
                val effect = createEffect!!.invoke(null, 30f * strength, 0f, true, 3f, 0, 0, 0) as? RenderEffect
                    ?: error("Oplus gradient effect returned null")
                setBackgroundEffect!!.invoke(null, effect, effectView)
                native = true
                effectKey = dark
                report("coloros17-system radius=${30f * strength}->0 speed=3")
                invalidate()
            }
        } catch (error: Throwable) {
            failed = true
            clearNative()
            effectView.background = null
            report("fallback: ${error.javaClass.simpleName}: ${error.cause?.message ?: error.message}")
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!native) drawFallback(canvas)
        // On screen the skin must stay inside the fade band (an overlay above
        // the header would otherwise paint over the native ink and glass).
        // The optical recording is a different story: glasses sample the full
        // backdrop, so it keeps the whole themed band.
        drawSkin(canvas, clipSkinToViewport)
    }

    private data class SampleKey(
        val width: Int, val height: Int, val sceneNode: RenderNode?, val source: View?,
        val sceneX: Float, val sceneY: Float,
        val sourceWidth: Int, val sourceHeight: Int, val sourceScrollX: Int, val sourceScrollY: Int,
        val sourceDirty: Boolean, val blurTop: Int, val blurHeight: Int,
        val sampleOffsetY: Int, val skin: View?, val skinX: Int, val skinY: Int,
        val skinWidth: Int, val skinHeight: Int, val skinAlpha: Int, val skinArtwork: android.graphics.Bitmap?,
    )

    /**
     * Keep the original root-RenderNode sampling for shared/home callers.
     * The more expensive visible-subtree composite is opt-in and is enabled
     * only by the Bilibili search-page bridge.
     */
    fun sampleBackdrop(refresh: Boolean = false, minimumHeight: Int = 0): RenderNode? {
        if (!isHardwareAccelerated || width <= 0 || height <= 0) return null
        val sampleHeight = maxOf(height, minimumHeight)
        val scene = source
        val visibleContentMode = sampleVisibleContentOnly
        val sceneNode = if (visibleContentMode) null else scene?.let(::displayList)
        val decoration = visibleSkin()
        if ((if (visibleContentMode) scene == null else sceneNode == null) && decoration == null && skinArtwork == null) return null
        getLocationInWindow(position)
        var sceneX = 0f
        var sceneY = 0f
        if (scene != null && (visibleContentMode || sceneNode != null)) {
            scene.getLocationInWindow(sourcePosition)
            if (visibleContentMode) {
                sceneX = (sourcePosition[0] - position[0]).toFloat()
                sceneY = (sourcePosition[1] - position[1]).toFloat()
            } else {
                sceneX = sourcePosition[0] - scene.x - position[0]
                sceneY = sourcePosition[1] - scene.y - position[1]
            }
        }
        decoration?.let(::resolveSkinPosition)
        val key = SampleKey(width, sampleHeight, sceneNode, if (visibleContentMode) scene else null, sceneX, sceneY,
            if (visibleContentMode) scene?.width ?: 0 else 0,
            if (visibleContentMode) scene?.height ?: 0 else 0,
            if (visibleContentMode) scene?.scrollX ?: 0 else 0,
            if (visibleContentMode) scene?.scrollY ?: 0 else 0,
            visibleContentMode && scene?.isDirty == true,
            blurTop, blurHeight, if (visibleContentMode) sampleContentOffsetY else 0, decoration,
            if (decoration == null) 0 else sourcePosition[0] - position[0],
            if (decoration == null) 0 else sourcePosition[1] - position[1],
            decoration?.width ?: 0, decoration?.height ?: 0, displayedSkinAlpha.toInt(), skinArtwork)
        val composite = sampledNode ?: RenderNode("LiquidTabProgressiveSample").also { sampledNode = it }
        val geometryChanged = key != sampleKey
        if (!refresh && !geometryChanged && composite.hasDisplayList() && decoration?.isDirty != true) return composite
        return runCatching {
            composite.setPosition(0, 0, width, sampleHeight)
            val canvas = composite.beginRecording()
            try {
                if (visibleContentMode) {
                    if (scene != null) {
                        // Keep the original content beneath the blur at every
                        // strength, including zero, in the same sample coordinates.
                        recordVisibleSubtree(canvas, scene, position[0], position[1], 0, 0)
                        drawFallback(canvas)
                    }
                } else if (sceneNode != null) {
                    val save = canvas.save()
                    canvas.translate(sceneX, sceneY)
                    try { canvas.drawRenderNode(sceneNode) } finally { canvas.restoreToCount(save) }
                    drawFallback(canvas)
                }
                drawSkin(canvas, false)
            } finally { composite.endRecording() }
            sampleKey = key
            if (geometryChanged) invalidate()
            composite
        }.onFailure {
            sampleKey = null
            composite.discardDisplayList()
        }.getOrNull()
    }

    private fun visibleSkin(): View? = skin?.takeIf { decoration ->
        decoration.isShown && decoration.width > 0 && decoration.height > 0 &&
            generateSequence(this as View?) { it.parent as? View }.none { it === decoration }
    }

    private fun displayList(view: View): RenderNode? =
        runCatching { (renderNodeField?.get(view) as? RenderNode)?.takeIf(RenderNode::hasDisplayList) }.getOrNull()

    /** Include child geometry in the retained key; scrolling lists move child nodes independently. */
    private fun subtreeLayoutHash(root: View): Int {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        var hash = 17
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 3_000) {
            val view = stack.removeLast()
            if (view === this || view === effectView || view in excludedSampleRoots ||
                !view.isShown || view.alpha <= 0.01f) continue
            hash = 31 * hash + System.identityHashCode(view)
            hash = 31 * hash + view.left
            hash = 31 * hash + view.top
            hash = 31 * hash + view.width
            hash = 31 * hash + view.height
            hash = 31 * hash + view.translationX.hashCode()
            hash = 31 * hash + view.translationY.hashCode()
            hash = 31 * hash + view.alpha.hashCode()
            hash = 31 * hash + view.scrollX
            hash = 31 * hash + view.scrollY
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) stack.addLast(view.getChildAt(index))
            }
        }
        return hash
    }

    /**
     * On this ROM a ViewGroup's mRenderNode contains its own background/ink but
     * not the independently recorded child nodes. Composite every visible node
     * in drawing order so the fallback samples real text, rows and cards too.
     */
    private fun recordVisibleSubtree(
        canvas: Canvas, root: View, originX: Int, originY: Int, pad: Int, offsetY: Int,
    ) {
        root.rootView.getLocationInWindow(sampleRootPosition)
        val clipOffsetX = sampleRootPosition[0] - originX + pad
        val clipOffsetY = sampleRootPosition[1] - originY + pad + offsetY
        val stack = ArrayDeque<Pair<View, Float>>()
        stack.addLast(root to 1f)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 3_000) {
            val (view, parentAlpha) = stack.removeLast()
            if (view === this || view === effectView || view in excludedSampleRoots ||
                !view.isShown) continue
            val alpha = parentAlpha * view.alpha
            if (alpha <= 0.01f) continue
            if (view.width > 0 && view.height > 0 && view.getGlobalVisibleRect(visibleRect)) {
                // Parent containers may contain their children's draw calls
                // and an opaque page fill. Do not composite those backgrounds
                // a second time over the real search content. Full-size empty
                // containers and generic fill Views are backdrop-only as well.
                val largeBackdrop = view.width >= width * 0.8f &&
                    view.height >= blurHeight.coerceAtLeast(1) * 1.5f
                val isBackdropContainer = (view is ViewGroup &&
                    (view.childCount > 0 || largeBackdrop)) ||
                    (view.javaClass == View::class.java && largeBackdrop)
                val includeNode = !sampleVisibleContentOnly || !isBackdropContainer
                val node = if (includeNode) displayList(view) else null
                if (node != null) {
                    view.getLocationInWindow(childPosition)
                    val save = canvas.save()
                    try {
                        canvas.clipRect(
                            (visibleRect.left + clipOffsetX).toFloat(),
                            (visibleRect.top + clipOffsetY).toFloat(),
                            (visibleRect.right + clipOffsetX).toFloat(),
                            (visibleRect.bottom + clipOffsetY).toFloat(),
                        )
                        if (parentAlpha < 0.999f) {
                            canvas.saveLayerAlpha(null, (parentAlpha * 255f).roundToInt())
                        }
                        // drawRenderNode applies the child's own position, translation and alpha.
                        canvas.translate(
                            childPosition[0] - originX + pad - node.left - node.translationX,
                            childPosition[1] - originY + pad + offsetY - node.top - node.translationY,
                        )
                        canvas.drawRenderNode(node)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                }
            }
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) {
                    stack.addLast(view.getChildAt(index) to alpha)
                }
            }
        }
    }

    private fun resolveSkinPosition(decoration: View) {
        val pinned = skinWindowOrigin
        if (pinned == null) decoration.getLocationInWindow(sourcePosition)
        else {
            sourcePosition[0] = pinned.x
            sourcePosition[1] = pinned.y
        }
    }

    private fun drawSkin(canvas: Canvas, clipToBand: Boolean) {
        if (width <= 0 || height <= 0) return
        if (skinArtwork != null) {
            val viewportBottom = if (blurHeight > 0) (blurTop + blurHeight).coerceIn(0, height) else height
            drawRecordedSkin(canvas, width, viewportBottom)
            return
        }
        val decoration = visibleSkin() ?: return
        resolveSkinPosition(decoration)
        getLocationInWindow(position)
        val skinY = sourcePosition[1] - position[1]
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), displayedSkinAlpha.toInt())
        try {
            if (clipSkinToViewport && blurHeight > 0) {
                // On-screen draws start at the band so an overlay above the
                // header cannot repaint the themed fill over the capsules.
                // Optical sampling starts at the view top and still stops at
                // the band's bottom edge where the page content takes over.
                val skinTop = if (clipToBand) blurTop.toFloat() else 0f
                canvas.clipRect(0f, skinTop, width.toFloat(),
                    (blurTop + blurHeight).toFloat().coerceAtMost(height.toFloat()))
            }
            val translated = canvas.save()
            canvas.translate((sourcePosition[0] - position[0]).toFloat(), skinY.toFloat())
            try { decoration.draw(canvas) } finally { canvas.restoreToCount(translated) }
            // In viewport-clipped mode the theme fades out with the blur band,
            // not at the decoration's own (usually much higher) bottom edge.
            val bottom = if (clipSkinToViewport && blurHeight > 0)
                (blurTop + blurHeight).toFloat().coerceAtMost(height.toFloat())
            else (skinY + decoration.height).toFloat().coerceIn(1f, height.toFloat())
            val fade = if (clipSkinToViewport && blurHeight > 0)
                (blurHeight * (1f - flatFadeStart)).coerceIn(1f, bottom)
            else (24f * resources.displayMetrics.density).coerceAtMost(bottom)
            setMask(bottom - fade, bottom)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        } finally { canvas.restoreToCount(save) }
    }

    /** Draw the imported artwork in the same viewport coordinates as the blur. */
    fun drawRecordedSkin(canvas: Canvas, width: Int, height: Int) {
        val artwork = skinArtwork ?: return
        val artworkHeight = width.toFloat() / artwork.width * artwork.height
        val bottom = minOf(height.toFloat(), artworkHeight)
        if (bottom <= 0f) return
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), bottom, displayedSkinAlpha.toInt())
        try {
            // The window width fixes the scale. The moving blur band only clips the bitmap.
            canvas.clipRect(0f, 0f, width.toFloat(), bottom)
            skinArtworkBounds.set(0f, 0f, width.toFloat(), artworkHeight)
            canvas.drawBitmap(artwork, null, skinArtworkBounds, skinArtworkPaint)
            val fade = (24f * resources.displayMetrics.density).coerceAtMost(bottom)
            setMask(bottom - fade, bottom)
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, mask)
        } finally { canvas.restoreToCount(save) }
    }

    private fun drawFallback(canvas: Canvas) {
        if (strength <= 0f) return
        if (sampleVisibleContentOnly) drawVisibleContentFallback(canvas) else drawLegacyFallback(canvas)
    }

    /** Original shared/home fallback: sample the source View's own RenderNode unchanged. */
    private fun drawLegacyFallback(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0) return
        val top = blurTop.toFloat()
        val viewportHeight = (if (blurHeight > 0) blurHeight else height).toFloat()
        val bottom = top + viewportHeight
        val clipTop = maxOf(0f, top)
        val clipBottom = minOf(height.toFloat(), bottom)
        if (clipBottom <= clipTop) return
        val scene = source ?: return
        val sourceNode = displayList(scene) ?: return
        runCatching {
            scene.getLocationInWindow(sourcePosition)
            getLocationInWindow(position)
            val pad = (48f * resources.displayMetrics.density).toInt()
            val key = RetainedBackdropKey(sourceNode, width + 2 * pad, height + 2 * pad,
                sourcePosition[0] - scene.x - position[0] + pad,
                sourcePosition[1] - scene.y - position[1] + pad,
                baseColor = fallbackBackdropColor, originX = -pad, originY = -pad)
            recordRootBackdrop(sourceNode, key)
            drawBlurredLayer(canvas, width.toFloat(), top, viewportHeight, clipTop, clipBottom)
        }.onFailure { report("fallback-draw: ${it.javaClass.simpleName}") }
    }

    /** Compose chrome already has a content-only recording in its own coordinates. */
    fun drawRecordedBlur(canvas: Canvas, source: RenderNode, width: Int, height: Int) {
        if (strength <= 0f || !canvas.isHardwareAccelerated || !source.hasDisplayList() ||
            width <= 0 || height <= 0) return
        val pad = (48f * resources.displayMetrics.density).toInt()
        val key = RetainedBackdropKey(source, width + 2 * pad, height + 2 * pad,
            pad.toFloat(), pad.toFloat(), baseColor = fallbackBackdropColor, originX = -pad, originY = -pad)
        recordRootBackdrop(source, key)
        drawBlurredLayer(canvas, width.toFloat(), 0f, height.toFloat(), 0f, height.toFloat())
    }

    private fun recordRootBackdrop(source: RenderNode, key: RetainedBackdropKey) {
        if (backdropKey == key && node.hasDisplayList()) return
        node.setPosition(key.originX, key.originY, key.originX + key.width, key.originY + key.height)
        val recording = node.beginRecording()
        try {
            key.baseColor?.let { recording.drawColor(it) }
            recording.translate(key.translationX, key.translationY)
            recording.drawRenderNode(source)
        } finally { node.endRecording() }
        backdropKey = key
    }

    /** Search-only fallback: record visible leaf nodes while omitting opaque page containers. */
    private fun drawVisibleContentFallback(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0) {
            report("fallback-skip: hardware=" + canvas.isHardwareAccelerated + " size=" + width + "x" + height)
            return
        }
        val top = blurTop.toFloat()
        val viewportHeight = (if (blurHeight > 0) blurHeight else height).toFloat()
        val bottom = top + viewportHeight
        val clipTop = maxOf(0f, top)
        val clipBottom = minOf(height.toFloat(), bottom)
        if (clipBottom <= clipTop) {
            report("fallback-skip: empty-clip top=" + top + " bottom=" + bottom + " viewHeight=" + height)
            return
        }
        val scene = source ?: run {
            report("fallback-skip: source=null")
            return
        }
        scene.getLocationInWindow(sourcePosition)
        getLocationInWindow(position)
        report("fallback-draw: source=" + scene.javaClass.name + " size=" + scene.width + "x" + scene.height +
            " alpha=" + scene.alpha + " sourceY=" + sourcePosition[1] + " viewY=" + position[1] +
            " blurTop=" + top + " blurHeight=" + viewportHeight + " opacity=" + fallbackOpacity +
            " radiusDp=" + fallbackBlurDp)
        runCatching {
            scene.getLocationInWindow(sourcePosition)
            getLocationInWindow(position)
            val pad = (48f * resources.displayMetrics.density).toInt()
            val translateX = sourcePosition[0] - position[0] + pad
            val layoutHash = subtreeLayoutHash(scene)
            val key = RetainedBackdropKey(scene, width + 2 * pad, height + 2 * pad,
                translateX.toFloat(), (sourcePosition[1] - position[1] + pad).toFloat(),
                baseColor = fallbackBackdropColor,
                originX = -pad, originY = -pad, sourceWidth = scene.width, sourceHeight = scene.height,
                sourceScrollX = scene.scrollX, sourceScrollY = scene.scrollY,
                sourceLayoutHash = layoutHash, sourceSampleOffsetY = sampleContentOffsetY)
            if (backdropKey != key || !node.hasDisplayList() || scene.isDirty) {
                node.setPosition(-pad, -pad, width + pad, height + pad)
                val recording = node.beginRecording(width + 2 * pad, height + 2 * pad)
                try {
                    // Blur the ink and the page together. Blurring transparent
                    // ink alone leaves the sharp original visible underneath.
                    key.baseColor?.let { recording.drawColor(it) }
                    recordVisibleSubtree(recording, scene, position[0], position[1], pad, sampleContentOffsetY)
                } finally { node.endRecording() }
                backdropKey = key
            }
            drawBlurredLayer(canvas, width.toFloat(), top, viewportHeight, clipTop, clipBottom)
        }.onFailure { report("fallback-draw: ${it.javaClass.simpleName}") }
    }

    private fun drawBlurredLayer(canvas: Canvas, width: Float, top: Float, height: Float,
                                 clipTop: Float, clipBottom: Float) {
        val blur = fallbackBlurDp * strength * resources.displayMetrics.density
        if (fallbackBlurRadius != blur) {
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
            fallbackBlurRadius = blur
        }
        val bottom = top + height
        if (fallbackMask == null || fallbackMaskTop != top || fallbackMaskHeight != height) {
            fallbackMaskTop = top
            fallbackMaskHeight = height
            fallbackMask = if (smoothFallbackFade) {
                RuntimeShader("""
                    uniform float2 fade;
                    half4 main(float2 coord) {
                        return half4(1.0, 1.0, 1.0, 1.0 - smoothstep(fade.x, fade.y, coord.y));
                    }
                """.trimIndent()).apply { setFloatUniform("fade", top + height * flatFadeStart, bottom) }
            } else if (flatFadeStart <= 0f) {
                LinearGradient(0f, top, 0f, bottom, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            } else {
                LinearGradient(0f, top, 0f, bottom, intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                    floatArrayOf(0f, flatFadeStart, 1f), Shader.TileMode.CLAMP)
            }
        }
        val opacity = (fallbackOpacity * strength).roundToInt()
        val layer = if (opacity >= 255) null else layerPaint.apply { alpha = opacity }
        val save = canvas.saveLayer(0f, clipTop, width, clipBottom, layer)
        try {
            canvas.clipRect(0f, clipTop, width, clipBottom)
            canvas.drawRenderNode(node)
            mask.shader = fallbackMask
            canvas.drawRect(0f, clipTop, width, clipBottom, mask)
        } finally { canvas.restoreToCount(save) }
    }

    private fun report(value: String) {
        if (decision == value) return
        decision = value
        XposedBridge.log("[LiquidTab][TopBlur] scene=$sceneName backend=$value")
    }

    private fun setMask(start: Float, end: Float) {
        if (maskGradient == null || maskStart != start || maskEnd != end) {
            maskGradient = LinearGradient(0f, start, 0f, end, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            maskStart = start; maskEnd = end
        }
        mask.shader = maskGradient
    }

    private fun clearNative() {
        if (native) runCatching { setBackgroundEffect?.invoke(null, null, effectView) }
        native = false
        effectKey = null
    }

    fun release() {
        skinAnimator.cancel()
        skin = null
        skinWindowOrigin = null
        clearNative()
        if (observing) runCatching { context.contentResolver.unregisterContentObserver(observer) }
        observing = false
        node.discardDisplayList()
        sampledNode?.discardDisplayList()
        sampledNode = null
        sampleKey = null
        backdropKey = null
        fallbackBlurRadius = Float.NaN
        maskGradient = null
        fallbackMask = null
        mask.shader = null
        source = null
    }

    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    private fun readProperty(key: String): String {
        runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, key) as? String }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        val process = runCatching { ProcessBuilder("/system/bin/getprop", key).start() }.getOrNull() ?: return ""
        return try {
            if (process.waitFor(200, TimeUnit.MILLISECONDS)) process.inputStream.bufferedReader().use { it.readText().trim() } else ""
        } catch (_: Exception) { "" } finally { process.destroy() }
    }
}
