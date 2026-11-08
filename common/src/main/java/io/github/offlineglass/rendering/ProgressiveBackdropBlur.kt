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
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit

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
    private var dark = false
    private var effectKey: Boolean? = null
    private var source: View? = null
    private var decision = ""
    private val main = Handler(Looper.getMainLooper())
    private val node = RenderNode("LiquidTabProgressiveFallback")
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
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    var skin: View? = null
        set(value) { if (field !== value || value?.isDirty == true) { field = value; invalidate() } }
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
            if (skin == null || !isAttachedToWindow) displayedSkinAlpha = next.toFloat()
            else { skinAnimator.setFloatValues(displayedSkinAlpha, next.toFloat()); skinAnimator.start() }
            invalidate()
        }
    private val renderNodeField = runCatching {
        View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
    }.getOrNull()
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
        val enabled = settingsEnabled && props?.get("persist.sys.oplus.anim_level")?.trim()?.toIntOrNull() in 1..2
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
                }
                val effect = createEffect!!.invoke(null, 30f, 0f, true, 3f, 0, 0, 0) as? RenderEffect
                    ?: error("Oplus gradient effect returned null")
                setBackgroundEffect!!.invoke(null, effect, effectView)
                native = true
                effectKey = dark
                report("coloros17-system radius=30->0 speed=3")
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
        drawSkin(canvas)
    }

    private data class SampleKey(
        val width: Int, val height: Int, val scene: RenderNode?, val sceneX: Float, val sceneY: Float,
        val blurTop: Int, val blurHeight: Int,
        val skin: View?, val skinX: Int, val skinY: Int, val skinWidth: Int, val skinHeight: Int, val skinAlpha: Int,
    )

    /** Oplus composites its native effect outside the View display list. Record the same
     * progressive fallback and skin as a local-coordinate texture for optical consumers. */
    fun sampleBackdrop(): RenderNode? {
        if (!isHardwareAccelerated || width <= 0 || height <= 0) return null
        val scene = source
        val sceneNode = scene?.let(::displayList)
        val decoration = visibleSkin()
        if (sceneNode == null && decoration == null) return null
        getLocationInWindow(position)
        var sceneX = 0f
        var sceneY = 0f
        if (scene != null && sceneNode != null) {
            scene.getLocationInWindow(sourcePosition)
            sceneX = sourcePosition[0] - scene.x - position[0]
            sceneY = sourcePosition[1] - scene.y - position[1]
        }
        decoration?.let(::resolveSkinPosition)
        val key = SampleKey(width, height, sceneNode, sceneX, sceneY, blurTop, blurHeight, decoration,
            if (decoration == null) 0 else sourcePosition[0] - position[0],
            if (decoration == null) 0 else sourcePosition[1] - position[1],
            decoration?.width ?: 0, decoration?.height ?: 0, displayedSkinAlpha.toInt())
        val composite = sampledNode ?: RenderNode("LiquidTabProgressiveSample").also { sampledNode = it }
        val geometryChanged = key != sampleKey
        if (!geometryChanged && composite.hasDisplayList() && decoration?.isDirty != true) return composite
        return runCatching {
            composite.setPosition(0, 0, width, height)
            val canvas = composite.beginRecording()
            try {
                if (sceneNode != null) {
                    val save = canvas.save()
                    canvas.translate(sceneX, sceneY)
                    try { canvas.drawRenderNode(sceneNode) } finally { canvas.restoreToCount(save) }
                    drawFallback(canvas)
                }
                drawSkin(canvas)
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

    private fun resolveSkinPosition(decoration: View) {
        val pinned = skinWindowOrigin
        if (pinned == null) decoration.getLocationInWindow(sourcePosition)
        else {
            sourcePosition[0] = pinned.x
            sourcePosition[1] = pinned.y
        }
    }

    private fun drawSkin(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val decoration = visibleSkin() ?: return
        resolveSkinPosition(decoration)
        getLocationInWindow(position)
        val skinY = sourcePosition[1] - position[1]
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), displayedSkinAlpha.toInt())
        try {
            val translated = canvas.save()
            canvas.translate((sourcePosition[0] - position[0]).toFloat(), skinY.toFloat())
            try { decoration.draw(canvas) } finally { canvas.restoreToCount(translated) }
            val bottom = (skinY + decoration.height).toFloat().coerceIn(1f, height.toFloat())
            val fade = (24f * resources.displayMetrics.density).coerceAtMost(bottom)
            setMask(bottom - fade, bottom)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        } finally { canvas.restoreToCount(save) }
    }

    private fun drawFallback(canvas: Canvas) {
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
                sourcePosition[1] - scene.y - position[1] + pad, originX = -pad, originY = -pad)
            if (backdropKey != key || !node.hasDisplayList()) {
                node.setPosition(-pad, -pad, width + pad, height + pad)
                val recording = node.beginRecording()
                try {
                    recording.translate(key.translationX, key.translationY)
                    recording.drawRenderNode(sourceNode)
                } finally { node.endRecording() }
                backdropKey = key
            }
            val blur = 16f * resources.displayMetrics.density
            if (fallbackBlurRadius != blur) {
                node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
                fallbackBlurRadius = blur
            }
            val save = canvas.saveLayer(0f, clipTop, width.toFloat(), clipBottom, null)
            try {
                canvas.clipRect(0f, clipTop, width.toFloat(), clipBottom)
                canvas.drawRenderNode(node)
                if (fallbackMask == null || fallbackMaskTop != top || fallbackMaskHeight != viewportHeight) {
                    fallbackMaskTop = top
                    fallbackMaskHeight = viewportHeight
                    fallbackMask = LinearGradient(0f, top, 0f, bottom, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                }
                mask.shader = fallbackMask
                canvas.drawRect(0f, clipTop, width.toFloat(), clipBottom, mask)
            } finally { canvas.restoreToCount(save) }
        }.onFailure { report("fallback-draw: ${it.javaClass.simpleName}") }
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
