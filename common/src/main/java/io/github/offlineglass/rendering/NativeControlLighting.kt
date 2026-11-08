package io.github.offlineglass.rendering

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import dev.liquidglass.GlassStandard
import dev.liquidglass.GlassStyle
import kotlin.math.max
import kotlin.math.min

/** Consumer-side binding of the library's unchanged control-lighting asset. */
internal class NativeControlLighting(context: Context) {
    private val shader = RuntimeShader(context.assets.open("shaders/flclash_control_highlight.agsl")
        .bufferedReader().use { it.readText() })
    private var previous: List<Any>? = null
    private var cached: RenderEffect? = null

    fun effect(width: Float, height: Float, radius: Float, density: Float, dark: Boolean,
        bodies: List<NativeGlassFusionBody> = emptyList(), standard: GlassStandard = GlassStandard.Ios27,
        blends: List<Float> = emptyList()): RenderEffect {
        val key = listOf(width, height, radius, density, dark, bodies, standard, blends)
        if (previous == key) cached?.let { return it }
        val style = GlassStyle.regular(dark)
        val corner = radius.coerceIn(0f, min(width, height) * .5f)
        val curves = nativeCornerCurves(width, height, corner)
        shader.setFloatUniform("uPanelSize", width, height)
        shader.setFloatUniform("uRadius", corner)
        shader.setFloatUniform("uCornerAlong", curves.copyOfRange(0, 4))
        shader.setFloatUniform("uCornerAcross", curves.copyOfRange(4, 8))
        shader.setFloatUniform("uCornerCenters", curves.copyOfRange(8, 12))
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uRim", style.rim, style.rimWidth * density, style.rimTail, style.rimFocus)
        shader.setFloatUniform("uRimAdded", style.rimAdded)
        shader.setFloatUniform("uEdge", style.hairline, style.hairlineSide, style.endShade)
        shader.setFloatUniform("uRefraction", style.refraction)
        shader.setFloatUniform("uGlow", width * .5f, height * .5f, 0f, min(width, height) * .7f)
        shader.setFloatUniform("uGlowWash", 0f)
        shader.setIntUniform("uMorphEnabled", 0)
        shader.setFloatUniform("uMorphPlatter", 0f, 0f, 0f, 0f)
        shader.setFloatUniform("uMorphDroplet", 0f, 0f, 0f, 0f)
        shader.setFloatUniform("uMorphSpec", 0f, 0f)
        shader.setIntUniform("uOutlineEnabled", if (bodies.isEmpty()) 1 else 0)
        shader.setFloatUniform("uOutlineRect", width * .5f, height * .5f, width * .5f, height * .5f)
        shader.setFloatUniform("uOutlineRadius", corner)
        shader.setIntUniform("uCount", bodies.size)
        val scales = FloatArray(12) { 1f }
        val pillCurves = FloatArray(24)
        val pillCenters = FloatArray(12)
        for (i in 0..5) {
            val body = bodies.getOrNull(i)
            shader.setFloatUniform("uPill$i", body?.bounds?.center?.x ?: 0f, body?.bounds?.center?.y ?: 0f,
                (body?.bounds?.width ?: 0f) * .5f, (body?.bounds?.height ?: 0f) * .5f)
            if (body != null) {
                val (sx, sy) = nativeFusionScale(body, standard)
                scales[i * 2] = sx; scales[i * 2 + 1] = sy
                val w = body.bounds.width / sx
                val h = body.bounds.height / sy
                val curve = nativeCornerCurves(max(w, h), min(w, h), min(w, h) * .5f)
                curve.copyInto(pillCurves, i * 4, 0, 4)
                curve.copyInto(pillCenters, i * 2, 8, 10)
            }
        }
        shader.setFloatUniform("uPillScales", scales)
        shader.setFloatUniform("uPillCurves", pillCurves)
        shader.setFloatUniform("uPillCenters", pillCenters)
        shader.setFloatUniform("uBlends", FloatArray(4) { blends.getOrElse(it) { 0f } })
        shader.setFloatUniform("uBlendLast", blends.getOrElse(4) { 0f })
        shader.setIntUniform("uProfileEnabled", 0)
        shader.setFloatUniform("uProfileCenter", 0f, 0f)
        shader.setFloatUniform("uProfile", FloatArray(64))
        return RenderEffect.createRuntimeShaderEffect(shader, "uContent").also { previous = key; cached = it }
    }
}
