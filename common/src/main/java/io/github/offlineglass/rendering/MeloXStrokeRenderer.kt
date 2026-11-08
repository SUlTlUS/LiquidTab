package io.github.offlineglass.rendering

import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import kotlin.math.min
import kotlin.math.sqrt

/** The same rounded-to-pixels, doubled, blurred, inside-clipped stroke as MeloX's HighlightNode. */
internal class MeloXStrokeRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        blendMode = BlendMode.SRC_OVER
    }
    private var blurRadius = -1f

    fun draw(
        canvas: Canvas, path: Path, width: Float, height: Float, density: Float,
        shader: RuntimeShader?, alpha: Float, direction: FloatArray,
    ) {
        if (!canvas.isHardwareAccelerated || shader == null || alpha <= 0f || width <= 0f || height <= 0f) return
        configureBloomShader(shader, width, height, alpha, direction)
        paint.strokeWidth = BottomBarHighlightSpec.strokeWidthPx(density, min(width, height))
        val radius = BottomBarHighlightSpec.BlurRadiusDp * density
        if (radius != blurRadius) {
            blurRadius = radius
            paint.maskFilter = if (radius > 0f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) else null
        }
        paint.shader = shader
        val save = canvas.save()
        try {
            canvas.clipPath(path)
            canvas.drawPath(path, paint)
        } finally {
            canvas.restoreToCount(save)
            paint.shader = null
        }
    }
}

/** Shared light uniforms for the native renderer, manager preview and MeloX adapter. */
internal fun configureBloomShader(shader: RuntimeShader, width: Float, height: Float, alpha: Float, direction: FloatArray) {
    shader.setFloatUniform("halfView", width / 2f, height / 2f)
    shader.setFloatUniform("highlightAlpha", alpha.coerceIn(0f, 1f))
    shader.setColorUniform("strokeColor", Color.WHITE)
    shader.setFloatUniform("strokeAlphaMul", 0.12f)
    shader.setFloatUniform("lightDir1", direction[0], direction[1], direction[2])
    shader.setColorUniform("lightColor1", Color.WHITE)
    shader.setFloatUniform("lightIntensity1", 1f)
    val length = sqrt(0.1f * 0.1f + 0.5f * 0.5f)
    shader.setFloatUniform("lightDir2", 0f, 0.1f / length, -0.5f / length)
    shader.setColorUniform("lightColor2", Color.WHITE)
    shader.setFloatUniform("lightIntensity2", 0.4f)
}
