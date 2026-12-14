package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.view.View
import dev.liquidglass.NativeGlassControlSurface
import io.github.offlineglass.hook.MeloXModuleContext
import kotlin.math.ceil

/** A material-only node. Native content, touch dispatch and the page source remain outside it. */
internal class NativeTopBar27(target: View) {
    private val moduleContext = MeloXModuleContext.create(target.context)
    private val surface = NativeGlassControlSurface(moduleContext)
    private val lighting = NativeControlLighting(moduleContext)
    private val node = RenderNode("LiquidTabTopBar27")
    private var geometry = listOf<Float>()
    private var contour = Path()
    private var appliedEffect: RenderEffect? = null

    fun outline(rect: RectF, radius: Float, destination: Path) {
        val key = listOf(rect.width(), rect.height(), radius)
        if (key != geometry) {
            contour = surface.contour(rect.width(), rect.height(), radius)
            geometry = key
        }
        destination.reset()
        destination.addPath(contour, rect.left, rect.top)
    }

    fun tint(dark: Boolean) = surface.tint(dark)

    fun begin(rect: RectF, radius: Float, density: Float, dark: Boolean): Canvas {
        val width = ceil(rect.width()).toInt()
        val height = ceil(rect.height()).toInt()
        node.setPosition(0, 0, width, height)
        val nextEffect = lighting.effect(rect.width(), rect.height(), radius, density, dark)
        if (appliedEffect !== nextEffect) {
            appliedEffect = nextEffect
            node.setRenderEffect(nextEffect)
        }
        return node.beginRecording(width, height).also { it.translate(-rect.left, -rect.top) }
    }

    fun end() = node.endRecording()

    fun draw(canvas: Canvas, rect: RectF) {
        val save = canvas.save()
        try { canvas.translate(rect.left, rect.top); canvas.drawRenderNode(node) }
        finally { canvas.restoreToCount(save) }
    }

    fun release() = node.discardDisplayList()
}
