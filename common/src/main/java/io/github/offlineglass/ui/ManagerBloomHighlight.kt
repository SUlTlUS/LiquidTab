package io.github.offlineglass.ui

import android.graphics.RuntimeShader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.rendering.MeloXStrokeRenderer
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import kotlin.math.sqrt

@Composable
internal fun Modifier.managerBloomHighlight(
    shape: Shape, light: LightPosition, alpha: Float, scale: Float = 1f,
): Modifier {
    val renderer = remember { MeloXStrokeRenderer() }
    val shader = remember { runCatching { RuntimeShader(GlassHostLayout.BLOOM_STROKE_DUAL_SHADER) }.getOrNull() }
    return drawWithCache {
        val path = when (val outline = shape.createOutline(size, layoutDirection, this)) {
            is Outline.Generic -> outline.path
            is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
            is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        }.asAndroidPath()
        val dx = light.x - 0.5f
        val dy = light.y - 0.7f
        val length = sqrt(dx * dx + dy * dy + light.z * light.z).coerceAtLeast(0.000001f)
        val direction = floatArrayOf(dx / length, dy / length, light.z / length)
        onDrawWithContent {
            drawContent()
            val canvas = drawContext.canvas.nativeCanvas
            val save = canvas.save()
            try {
                canvas.scale(scale, scale, size.width / 2f, size.height / 2f)
                renderer.draw(canvas, path, size.width, size.height, density, shader, alpha, direction)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }
}
