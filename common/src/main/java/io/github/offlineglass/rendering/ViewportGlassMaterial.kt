package io.github.offlineglass.rendering

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.min

/** Native View bridge for Sketch's lens, Highlight and Shadow layers.
 * These nodes contain only material primitives, never the target View or its ancestors.
 */
internal class ViewportGlassMaterial {
    private val lens by lazy { shader(RoundedRectRefractionShaderString) }
    private val dispersionLens by lazy { shader(RoundedRectRefractionWithDispersionShaderString) }
    private val directional by lazy { shader(DefaultHighlightShaderString) }
    private val ambient by lazy { shader(AmbientHighlightShaderString) }
    private val shadowNode = RenderNode("LiquidTabSketchShadow")
    private val innerNode = RenderNode("LiquidTabSketchInnerShadow")
    private val highlightNode = RenderNode("LiquidTabSketchHighlight")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val composite = Paint().apply { blendMode = BlendMode.PLUS }
    private val local = RectF()
    private val mask = Path()
    private var effectKey: Optics? = null
    private var cachedEffect: RenderEffect? = null
    private var decorationKey: Decorations? = null

    private data class Optics(
        val width: Float, val height: Float, val radius: Float, val padding: Int,
        val blur: Float, val density: Float, val liquid: Boolean, val style: ViewportGlassStyle,
    )
    private data class Decorations(
        val width: Float, val height: Float, val radius: Float, val density: Float,
        val dark: Boolean, val strength: Float, val style: ViewportGlassStyle,
    )

    fun effect(
        width: Float, height: Float, radius: Float, padding: Int, blur: Float,
        density: Float, liquid: Boolean, style: ViewportGlassStyle,
    ): RenderEffect {
        val key = Optics(width, height, radius, padding, blur, density, liquid, style)
        if (effectKey == key) cachedEffect?.let { return it }
        val blurred = NativeBackdropBlur.effect(blur, style.saturation)
        val shader = if (!liquid || radius <= 0f || style.lensHeightDp <= 0f || style.lensAmountDp <= 0f) null
            else if (style.dispersion) dispersionLens else lens
        val result = if (shader == null) blurred else runCatching {
            shader.setFloatUniform("size", width, height)
            shader.setFloatUniform("offset", -padding.toFloat(), -padding.toFloat())
            shader.setFloatUniform("cornerRadii", radius, radius, radius, radius)
            shader.setFloatUniform("refractionHeight", min(radius, style.lensHeightDp * density))
            shader.setFloatUniform("refractionAmount", -style.lensAmountDp * density)
            shader.setFloatUniform("depthEffect", if (style.depth) 1f else 0f)
            if (style.dispersion) shader.setFloatUniform("chromaticAberration", 1f)
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blurred)
        }.getOrElse { blurred }
        cachedEffect = result
        effectKey = key
        return result
    }

    fun prepare(
        rect: RectF, radius: Float, density: Float, dark: Boolean,
        darkStrength: Float, style: ViewportGlassStyle,
    ) {
        val key = Decorations(rect.width(), rect.height(), radius, density, dark, darkStrength, style)
        if (decorationKey == key) return
        val width = rect.width()
        val height = rect.height()
        local.set(0f, 0f, width, height)
        val shadowRadius = style.shadowRadiusDp * density
        record(shadowNode, width, height, shadowRadius, shadowRadius / 6f) { canvas ->
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.argb(if (dark) 46 else 26, 0, 0, 0)
            canvas.translate(0f, shadowRadius / 6f)
            canvas.drawRoundRect(local, radius, radius, paint)
        }
        val innerRadius = style.innerShadowRadiusDp * density
        record(innerNode, width, height, innerRadius) { canvas ->
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.argb(if (dark) 48 else 25, 0, 0, 0)
            val pad = ceil(innerRadius * 3f)
            mask.reset()
            mask.fillType = Path.FillType.EVEN_ODD
            mask.addRect(-pad, -pad, width + pad, height + pad, Path.Direction.CW)
            val hole = RectF(local).apply { offset(0f, innerRadius / 2f) }
            mask.addRoundRect(hole, radius, radius, Path.Direction.CW)
            canvas.drawPath(mask, paint)
        }
        val highlightBlur = style.highlightWidthDp * density / 2f
        record(highlightNode, width, height, highlightBlur) { canvas ->
            val shader = when (style.highlight) {
                ViewportGlassStyle.Highlight.DIRECTIONAL -> directional
                ViewportGlassStyle.Highlight.AMBIENT -> ambient
                ViewportGlassStyle.Highlight.PLAIN -> null
            }
            shader?.apply {
                setFloatUniform("size", width, height)
                setFloatUniform("cornerRadii", radius, radius, radius, radius)
                setFloatUniform("angle", style.highlightAngleDegrees * (PI / 180f).toFloat())
                setFloatUniform("falloff", style.highlightFalloff)
                if (style.highlight == ViewportGlassStyle.Highlight.DIRECTIONAL) setColorUniform("color", Color.WHITE)
            }
            paint.reset()
            paint.isAntiAlias = true
            paint.color = Color.WHITE
            paint.alpha = (255f * (if (style.highlight == ViewportGlassStyle.Highlight.DIRECTIONAL) 0.5f else 0.38f) *
                (if (dark) darkStrength else 1f)).toInt().coerceIn(0, 255)
            paint.shader = shader
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = style.highlightWidthDp * density
            val inset = paint.strokeWidth / 2f
            val stroke = RectF(local).apply { inset(inset, inset) }
            canvas.drawRoundRect(stroke, (radius - inset).coerceAtLeast(0f), (radius - inset).coerceAtLeast(0f), paint)
        }
        decorationKey = key
    }

    /** External shadow is drawn before the surface clip, with its interior removed. */
    fun drawShadow(canvas: Canvas, rect: RectF, clip: Path) {
        if (!canvas.isHardwareAccelerated) return
        val save = canvas.save()
        try {
            canvas.clipOutPath(clip)
            canvas.translate(rect.left, rect.top)
            canvas.drawRenderNode(shadowNode)
        } finally { canvas.restoreToCount(save) }
    }

    /** Caller clips the inner shadow and highlight to the actual surface. */
    fun drawFront(canvas: Canvas, rect: RectF, outline: Boolean, style: ViewportGlassStyle) {
        if (!canvas.isHardwareAccelerated) return
        val save = canvas.save()
        try {
            canvas.translate(rect.left, rect.top)
            if (style.innerShadowRadiusDp > 0f) canvas.drawRenderNode(innerNode)
            if (outline && style.highlightWidthDp > 0f) {
                // Ambient contains dark as well as light lobes, so it uses SrcOver.
                val layer = if (style.highlight != ViewportGlassStyle.Highlight.AMBIENT)
                    canvas.saveLayer(local, composite) else canvas.save()
                try { canvas.drawRenderNode(highlightNode) }
                finally { canvas.restoreToCount(layer) }
            }
        } finally { canvas.restoreToCount(save) }
    }

    private fun record(
        node: RenderNode, width: Float, height: Float, blur: Float, offset: Float = 0f,
        draw: (Canvas) -> Unit,
    ) {
        val pad = ceil(blur.coerceAtLeast(0f) * 3f + offset).toInt()
        val w = ceil(width).toInt() + pad * 2
        val h = ceil(height).toInt() + pad * 2
        node.setPosition(-pad, -pad, w - pad, h - pad)
        val canvas = node.beginRecording(w, h)
        try { canvas.translate(pad.toFloat(), pad.toFloat()); draw(canvas) }
        finally { node.endRecording() }
        node.setRenderEffect(if (blur > 0f) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL) else null)
    }

    fun release() {
        shadowNode.discardDisplayList()
        innerNode.discardDisplayList()
        highlightNode.discardDisplayList()
        decorationKey = null
        effectKey = null
        cachedEffect = null
    }

    private fun shader(source: String): RuntimeShader? = runCatching { RuntimeShader(source) }
        .onFailure { android.util.Log.w("LiquidTabTopBar", "Sketch shader unavailable", it) }.getOrNull()
}
