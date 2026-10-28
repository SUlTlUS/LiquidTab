package io.github.offlineglass.rendering

import android.content.Context
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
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
 * The sibling pager is used only for the non-Oplus fallback, never this parent. */
internal class ProgressiveBackdropBlur(context: Context, private val sceneName: String = "dynamic") : View(context) {
    private var properties: Map<String, String>? = null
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
    private val sourcePosition = IntArray(2)
    private val position = IntArray(2)
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    var skin: View? = null
        set(value) { if (field !== value || value?.isDirty == true) { field = value; invalidate() } }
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
        override fun onChange(selfChange: Boolean) { refresh() }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

    fun update(dark: Boolean, source: View?) {
        this.dark = dark
        this.source = source?.takeUnless { candidate ->
            generateSequence(this as View?) { it.parent as? View }.any { it === candidate }
        }
        refresh()
        if (!native && source?.isDirty == true) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try {
            observing = true
            context.contentResolver.registerContentObserver(Settings.System.getUriFor("system_material_blur_enable"), false, observer)
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor("disable_window_blurs"), false, observer)
        } catch (error: Exception) { report("fallback: observer ${error.javaClass.simpleName}") }
        if (properties == null) Thread({
            val values = listOf("ro.build.version.oplusrom", "ro.build.version.opporom", "persist.sys.oplus.anim_level")
                .associateWith { key -> readProperty(key) }
            main.post { properties = values; if (isAttachedToWindow) refresh() }
        }, "LiquidTab-ColorOs17Probe").apply { isDaemon = true }.start()
        refresh()
    }

    private fun refresh() {
        if (!isAttachedToWindow) return
        val props = properties
        val rom = props?.get("ro.build.version.oplusrom").orEmpty().ifEmpty { props?.get("ro.build.version.opporom").orEmpty() }
        val supported = Regex("^(?:ColorOS\\s*)?[vV]?17(?:\\.|$)", RegexOption.IGNORE_CASE).containsMatchIn(rom)
        val enabled = runCatching {
            Settings.System.getInt(context.contentResolver, "system_material_blur_enable", 0) == 1 &&
                Settings.Global.getInt(context.contentResolver, "disable_window_blurs", 0) == 0 &&
                props?.get("persist.sys.oplus.anim_level")?.trim()?.toIntOrNull() in 1..2
        }.getOrDefault(false)
        if (props == null || !supported || !enabled || failed) {
            clearNative()
            background = null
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
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
                    setColors(colors, if (dark) floatArrayOf(0f, 1f) else floatArrayOf(0f, .6f, 1f))
                }
                val effect = createEffect!!.invoke(null, 30f, 0f, true, 3f, 0, 0, 0) as? RenderEffect
                    ?: error("Oplus gradient effect returned null")
                setBackgroundEffect!!.invoke(null, effect, this)
                native = true
                effectKey = dark
                report("coloros17-system radius=30->0 speed=3")
                invalidate()
            }
        } catch (error: Throwable) {
            failed = true
            clearNative()
            background = null
            report("fallback: ${error.javaClass.simpleName}: ${error.cause?.message ?: error.message}")
        }
    }

    override fun onDraw(canvas: Canvas) {
        drawFallback(canvas)
        val decoration = skin ?: return
        if (width <= 0 || height <= 0 || !decoration.isShown || decoration.width <= 0 || decoration.height <= 0 ||
            generateSequence(this as View?) { it.parent as? View }.any { it === decoration }) return
        decoration.getLocationInWindow(sourcePosition)
        getLocationInWindow(position)
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), displayedSkinAlpha.toInt())
        try {
            val translated = canvas.save()
            canvas.translate((sourcePosition[0] - position[0]).toFloat(), (sourcePosition[1] - position[1]).toFloat())
            try { decoration.draw(canvas) } finally { canvas.restoreToCount(translated) }
            val bottom = (sourcePosition[1] - position[1] + decoration.height).toFloat().coerceIn(1f, height.toFloat())
            val fade = (24f * resources.displayMetrics.density).coerceAtMost(bottom)
            mask.shader = LinearGradient(0f, bottom - fade, 0f, bottom, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        } finally { canvas.restoreToCount(save) }
    }

    private fun drawFallback(canvas: Canvas) {
        if (native || !canvas.isHardwareAccelerated || width <= 0 || height <= 0) return
        val scene = source ?: return
        val sourceNode = renderNodeField?.get(scene) as? RenderNode ?: return
        if (!sourceNode.hasDisplayList()) return
        runCatching {
            scene.getLocationInWindow(sourcePosition)
            getLocationInWindow(position)
            val pad = (48f * resources.displayMetrics.density).toInt()
            node.setPosition(-pad, -pad, width + pad, height + pad)
            val recording = node.beginRecording()
            try {
                recording.translate(sourcePosition[0] - scene.x - position[0] + pad,
                    sourcePosition[1] - scene.y - position[1] + pad)
                recording.drawRenderNode(sourceNode)
            } finally { node.endRecording() }
            val blur = 16f * resources.displayMetrics.density
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
            val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            try {
                canvas.drawRenderNode(node)
                mask.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
            } finally { canvas.restoreToCount(save) }
        }.onFailure { report("fallback-draw: ${it.javaClass.simpleName}") }
    }

    private fun report(value: String) {
        if (decision == value) return
        decision = value
        XposedBridge.log("[LiquidTab][TopBlur] scene=$sceneName backend=$value")
    }

    private fun clearNative() {
        if (native) runCatching { setBackgroundEffect?.invoke(null, null, this) }
        native = false
        effectKey = null
    }

    fun release() {
        skinAnimator.cancel()
        skin = null
        clearNative()
        if (observing) runCatching { context.contentResolver.unregisterContentObserver(observer) }
        observing = false
        node.discardDisplayList()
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
