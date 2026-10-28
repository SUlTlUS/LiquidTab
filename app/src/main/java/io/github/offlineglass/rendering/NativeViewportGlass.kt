package io.github.offlineglass.rendering

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.rendering.NativeBackdropBlur
import kotlin.math.min
import kotlin.math.roundToInt

/** Samples the native page viewport, never an ancestor containing this drawable. */
internal class NativeViewportGlass(
    private val target: View,
) : Drawable() {
    private var scene: View? = null
    private var recordedBackdrop: RenderNode? = null
    private val node = RenderNode("LiquidTabViewportBackdrop")
    private val lens = runCatching {
        RuntimeShader(GlassHostLayout.ROUNDED_RECT_REFRACTION_SHADER)
    }.getOrNull()
    private val renderNodeField = runCatching {
        View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
    }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val clip = Path()
    private val sourcePosition = IntArray(2)
    private val targetPosition = IntArray(2)
    private var config = GlassConfig()
    private var dark = false
    private var effectKey: List<Float>? = null
    var contentTopInset = 0
    var cornerRadiusDp: Float? = null
    var horizontalInsetDp = 0f
    var verticalInsetDp = 0f
    var inputSurface = false
    var surfaceColor: Int? = null
    var recordedOffsetX = 0f
    var recordedOffsetY = 0f
    // Composite the native page base before filtering transparent list glyphs.
    var backdropBaseColor: Int? = null
    private var animatedSkinAlpha = 96f
    private val skinAnimator = ValueAnimator().apply {
        duration = 220L
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            animatedSkinAlpha = it.animatedValue as Float
            invalidateSelf()
        }
    }
    var skinAlpha = 96
        set(value) {
            val alpha = value.coerceIn(0, 255)
            if (field == alpha) return
            field = alpha
            skinAnimator.cancel()
            if (skin == null || !target.isAttachedToWindow) {
                animatedSkinAlpha = alpha.toFloat()
                invalidateSelf()
            } else {
                skinAnimator.setFloatValues(animatedSkinAlpha, alpha.toFloat())
                skinAnimator.start()
            }
        }
    var skin: View? = null
        set(value) {
            if (field !== value || value?.isDirty == true) {
                field = value
                invalidateSelf()
            }
        }

    fun update(value: GlassConfig, isDark: Boolean, backdrop: View?) {
        recordedBackdrop = null
        val safeBackdrop = backdrop?.takeUnless { candidate ->
            generateSequence(target as View?) { it.parent as? View }.any { it === candidate }
        }
        if (config == value && dark == isDark && scene === safeBackdrop) return
        if (scene !== safeBackdrop) node.discardDisplayList()
        scene = safeBackdrop
        config = value
        dark = isDark
        // Called only on a frame already requested by the app. No frame pump.
        invalidateSelf()
    }

    /** Independent display list recorded with the native Compose header omitted. */
    fun updateRecorded(value: GlassConfig, isDark: Boolean, source: View, recording: RenderNode) {
        scene = source
        recordedBackdrop = recording
        config = value
        dark = isDark
    }

    fun refreshBackdrop() = invalidateSelf()

    override fun draw(canvas: Canvas) {
        val density = target.resources.displayMetrics.density
        rect.set(bounds.left + horizontalInsetDp * density,
            bounds.top + contentTopInset + verticalInsetDp * density,
            bounds.right - horizontalInsetDp * density, bounds.bottom - verticalInsetDp * density)
        val w = rect.width().roundToInt()
        val h = rect.height().roundToInt()
        if (w <= 0 || h <= 0) return
        val radius = cornerRadiusDp?.let { (it * density).coerceIn(0f, min(w, h) / 2f) } ?: h / 2f
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        if (config.backdropCapture && !config.solidBarEnabled && canvas.isHardwareAccelerated) {
            runCatching {
                val source = scene ?: return@runCatching
                val sourceNode = recordedBackdrop ?: renderNodeField?.get(source) as? RenderNode
                    ?: run { logOnce("source RenderNode unavailable; using tint"); return@runCatching }
                if (!sourceNode.hasDisplayList() || !source.isShown) {
                    logOnce("source display list not ready; using tint until next content frame")
                    return@runCatching
                }
                val blur = config.blurRadius * density
                val pad = NativeBackdropBlur.padding(blur, 24f * density).roundToInt()
                source.getLocationInWindow(sourcePosition)
                target.getLocationInWindow(targetPosition)
                node.setPosition(0, 0, w + 2 * pad, h + 2 * pad)
                val recording = node.beginRecording()
                try {
                    backdropBaseColor?.let { recording.drawColor(it) }
                    recording.translate(
                        sourcePosition[0] - (if (recordedBackdrop == null) source.x else recordedOffsetX) - targetPosition[0] - rect.left + pad,
                        sourcePosition[1] - (if (recordedBackdrop == null) source.y else recordedOffsetY) - targetPosition[1] - rect.top + pad,
                    )
                    recording.drawRenderNode(sourceNode)
                } finally {
                    node.endRecording()
                }
                val key = listOf(w.toFloat(), h.toFloat(), pad.toFloat(), blur,
                    if (config.liquidGlassEnabled) 1f else 0f)
                if (effectKey != key) {
                    val blurEffect = NativeBackdropBlur.effect(blur)
                    val shader = lens?.takeIf { config.liquidGlassEnabled }
                    val effect = if (shader != null) {
                        shader.setFloatUniform("size", w.toFloat(), h.toFloat())
                        shader.setFloatUniform("offset", -pad.toFloat(), -pad.toFloat())
                        shader.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                        shader.setFloatUniform("refractionHeight", min(radius, 16f * density))
                        shader.setFloatUniform("refractionAmount", -16f * density)
                        shader.setFloatUniform("depthEffect", 0f)
                        RenderEffect.createChainEffect(
                            RenderEffect.createRuntimeShaderEffect(shader, "content"), blurEffect,
                        )
                    } else blurEffect
                    node.setRenderEffect(effect)
                    effectKey = key
                }
                val opticalSave = canvas.save()
                try {
                    canvas.translate(rect.left - pad.toFloat(), rect.top - pad.toFloat())
                    canvas.drawRenderNode(node)
                } finally {
                    canvas.restoreToCount(opticalSave)
                }
            }.onFailure { logOnce("backdrop unavailable: ${it.javaClass.simpleName}") }
        }
        if (!config.solidBarEnabled) skin?.takeIf { source ->
            source.isShown && source.width > 0 && source.height > 0 &&
                generateSequence(target as View?) { it.parent as? View }.none { it === source }
        }?.let { source ->
            runCatching {
                source.getLocationInWindow(sourcePosition)
                target.getLocationInWindow(targetPosition)
                val skinSave = canvas.saveLayerAlpha(rect, animatedSkinAlpha.roundToInt())
                try {
                    val cropTop = (targetPosition[1] + rect.top - sourcePosition[1])
                        .coerceIn(0f, (source.height - rect.height()).coerceAtLeast(0f))
                    canvas.translate((sourcePosition[0] - targetPosition[0]).toFloat(), rect.top - cropTop)
                    source.draw(canvas)
                } finally { canvas.restoreToCount(skinSave) }
            }.onFailure { logOnce("skin unavailable: ${it.javaClass.simpleName}") }
        }
        paint.shader = null
        paint.style = Paint.Style.FILL
        val alpha = if (config.solidBarEnabled) 255 else
            ((if (dark) config.darkAlpha else config.lightAlpha) * 255f).roundToInt()
        paint.color = surfaceColor?.let { (it and 0x00ffffff) or (alpha shl 24) }
            ?: if (dark) Color.argb(alpha, 25, 25, 29) else if (inputSurface)
            Color.argb(alpha, 232, 236, 242) else Color.argb(alpha, 255, 255, 255)
        canvas.drawRoundRect(rect, radius, radius, paint)
        canvas.restoreToCount(save)
        if (config.outlineEnabled) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            paint.shader = LinearGradient(0f, rect.top, rect.right, rect.bottom,
                if (inputSurface && !dark) intArrayOf(0xCCFFFFFF.toInt(), 0x20949FAF, 0x50949FAF)
                else intArrayOf(0xB3FFFFFF.toInt(), 0x16FFFFFF, 0x66FFFFFF), null, Shader.TileMode.CLAMP)
            rect.inset(density / 2f, density / 2f)
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null
            paint.style = Paint.Style.FILL
        }
    }

    private var logged = false
    private fun logOnce(message: String) {
        if (logged) return
        logged = true
        android.util.Log.w("LiquidTabTopBar", message)
    }

    fun release() {
        skinAnimator.cancel()
        animatedSkinAlpha = skinAlpha.toFloat()
        node.discardDisplayList()
        scene = null
        skin = null
        recordedBackdrop = null
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
