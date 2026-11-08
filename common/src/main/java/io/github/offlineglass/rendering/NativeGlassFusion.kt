package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.view.View
import dev.liquidglass.GlassStandard
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.MeloXModuleContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** One material for each connected native group; foreground and input remain native. */
internal class NativeGlassFusion(
    private val target: View,
    private val allowColorBackdrop: Boolean = false,
    private val frames: () -> List<NativeGlassFusionBody>,
) :
    View.OnAttachStateChangeListener {
    private var config = GlassConfig()
    private var dark = false
    private var source: View? = null
    private var recording: RenderNode? = null
    private var baseColor = Color.WHITE
    private var unavailable = false
    private val connections = mutableListOf<Connection>()
    private val sourcePosition = IntArray(2)
    private val targetPosition = IntArray(2)
    private val sourceNodeField = runCatching {
        View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
    }.getOrNull()

    init { target.addOnAttachStateChangeListener(this) }

    fun update(config: GlassConfig, dark: Boolean, source: View?, baseColor: Int, recording: RenderNode? = null) {
        val safeSource = source?.takeUnless { candidate ->
            generateSequence(target as View?) { it.parent as? View }.any { it === candidate }
        }
        val safeRecording = recording.takeIf { safeSource != null }
        if (this.config == config && this.dark == dark && this.source === safeSource &&
            this.baseColor == baseColor && this.recording === safeRecording) return
        this.config = config; this.dark = dark; this.baseColor = baseColor; this.source = safeSource
        this.recording = safeRecording
        target.invalidate()
    }

    fun refresh() { if (!unavailable) target.invalidate() }

    /** Prepare native state, but omit the old per-body material wherever the group can paint it. */
    fun drawSurfaces(canvas: Canvas, bounds: Rect, surfaces: List<NativeViewportGlass>) {
        val snapshots = surfaces.map { it to it.fusionBody() }
        val eligible = !unavailable && canvas.isHardwareAccelerated && !bounds.isEmpty &&
            nativeFusionEnabled(config, true, snapshots.count { it.second != null })
        val backdrop = source?.takeIf { eligible && it.isShown }
        val sourceNode = backdrop?.let {
            runCatching { (recording ?: sourceNodeField?.get(it) as? RenderNode)?.takeIf(RenderNode::hasDisplayList) }.getOrNull()
        }
        val ready = eligible && (sourceNode != null || allowColorBackdrop)
        val owned = if (ready) nativeFusionGroups(snapshots.mapNotNull { it.second },
            target.resources.displayMetrics.density).flatten().toSet() else emptySet()
        try {
            for ((surface, body) in snapshots) {
                surface.fusionMaterialOwned = body != null && body in owned
                surface.draw(canvas)
            }
            if (owned.isNotEmpty()) {
                val drawn = draw(canvas, backdrop, sourceNode)
                for ((surface, _) in snapshots) if (surface.fusionMaterialOwned) {
                    if (drawn) surface.drawFusionInteraction(canvas)
                    else {
                        surface.fusionMaterialOwned = false
                        surface.draw(canvas)
                    }
                }
            }
        } finally { surfaces.forEach { it.fusionMaterialOwned = false } }
    }

    private fun draw(canvas: Canvas, source: View?, node: RenderNode?): Boolean {
        return runCatching {
            val density = target.resources.displayMetrics.density
            val groups = nativeFusionGroups(frames(), density)
            var sourceX = 0f
            var sourceY = 0f
            if (source != null && node != null) {
                source.getLocationInWindow(sourcePosition)
                target.getLocationInWindow(targetPosition)
                sourceX = sourcePosition[0] - targetPosition[0] - if (node === recording) 0f else source.x
                sourceY = sourcePosition[1] - targetPosition[1] - if (node === recording) 0f else source.y
            }
            for ((index, group) in groups.withIndex()) {
                if (index == connections.size) connections += Connection()
                connections[index].draw(canvas, node, group, density, sourceX, sourceY)
            }
            while (connections.size > groups.size) connections.removeAt(connections.lastIndex).release()
            groups.isNotEmpty()
        }.onFailure {
            unavailable = true
            release()
            de.robv.android.xposed.XposedBridge.log("[LiquidTab][NativeFusion] disabled: $it")
        }.getOrDefault(false)
    }

    private data class MaterialKey(
        val width: Int, val height: Int, val pad: Int, val density: Float,
        val bodies: List<NativeGlassFusionBody>, val config: GlassConfig, val dark: Boolean,
    )

    private inner class Connection {
        private val context = MeloXModuleContext.create(target.context)
        private val lens = RuntimeShader(context.assets.open("liquidtab/native_fusion_lens.agsl")
            .bufferedReader().use { it.readText() })
        private val feather = RuntimeShader(context.assets.open("liquidtab/native_fusion_feather.agsl")
            .bufferedReader().use { it.readText() })
        private val lighting = NativeControlLighting(context)
        private val capture = RenderNode("LiquidTabFusionCapture")
        private val material = RenderNode("LiquidTabFusionMaterial")
        private val coverage = RenderNode("LiquidTabFusionCoverage")
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var materialKey: MaterialKey? = null
        private var captureKey: RetainedBackdropKey? = null

        fun draw(canvas: Canvas, source: RenderNode?, group: List<NativeGlassFusionBody>,
            density: Float, sourceX: Float, sourceY: Float) {
            val standard = nativeFusionStandard(config)
            val blends = group.zipWithNext { a, b -> nativeFusionBlend(a, b) * density }
            val margin = blends.max()
            val left = floor(group.minOf { it.bounds.left } - margin)
            val top = floor(group.minOf { it.bounds.top } - margin)
            val width = ceil(group.maxOf { it.bounds.right } + margin - left).toInt()
            val height = ceil(group.maxOf { it.bounds.bottom } + margin - top).toInt()
            val bodies = group.map { it.copy(bounds = it.bounds.translate(-left, -top)) }
            val style = ViewportGlassStyle.from(config.topGlass)
            val optics = nativeFusionOptics(config)
            val blur = optics.blurRadiusDp * density
            val pad = style.samplePadding(blur, density, true)
            val w = width + pad * 2
            val h = height + pad * 2
            val nextCapture = RetainedBackdropKey(source ?: capture, w, h,
                if (source == null) 0f else sourceX - left + pad,
                if (source == null) 0f else sourceY - top + pad, baseColor)
            if (captureKey != nextCapture || !capture.hasDisplayList()) {
                capture.setPosition(0, 0, w, h)
                val recording = capture.beginRecording(w, h)
                try {
                    recording.drawColor(baseColor)
                    if (source != null) {
                        recording.translate(nextCapture.translationX, nextCapture.translationY)
                        recording.drawRenderNode(source)
                    }
                } finally { capture.endRecording() }
                captureKey = nextCapture
            }
            // Retain the live child references, never a frozen bitmap of their pixels.
            val nextKey = MaterialKey(width, height, pad, density, bodies, config, dark)
            val materialChanged = materialKey != nextKey
            if (materialChanged) {
                bindLens(width.toFloat(), height.toFloat(), pad.toFloat(), density, bodies, standard, blends, optics)
                capture.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(lens, "uContent"), NativeBackdropBlur.effect(blur, optics.saturation)))
                material.setRenderEffect(if (standard == GlassStandard.Ios27)
                    lighting.effect(width.toFloat(), height.toFloat(), 0f, density, dark, bodies, standard, blends) else null)
                bindFeather(bodies, standard, blends, density, style)
                coverage.setRenderEffect(RenderEffect.createRuntimeShaderEffect(feather, "uContent"))
                materialKey = nextKey
            }

            if (materialChanged || !material.hasDisplayList()) {
            material.setPosition(0, 0, width, height)
            val surface = material.beginRecording(width, height)
            try {
                surface.save()
                surface.translate(-pad.toFloat(), -pad.toFloat())
                surface.drawRenderNode(capture)
                surface.restore()
                // A single opaque sampled surface replaces the old bodies AND their facing rims.
                // Uniform body tint is applied once across the neck as well.
                if (group.map { it.surfaceColor }.distinct().size == 1) {
                    paint.color = group.first().surfaceColor
                    surface.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                } else {
                    for (body in bodies) {
                        val box = body.bounds
                        val (sx, sy) = nativeFusionScale(body, standard)
                        val radius = min(box.width / sx, box.height / sy) * .5f
                        val save = surface.save()
                        surface.scale(sx, sy, box.center.x, box.center.y)
                        paint.color = body.surfaceColor
                        surface.drawRoundRect(box.center.x - box.width / sx * .5f,
                            box.center.y - box.height / sy * .5f, box.center.x + box.width / sx * .5f,
                            box.center.y + box.height / sy * .5f, radius, radius, paint)
                        surface.restoreToCount(save)
                    }
                }
            } finally { material.endRecording() }
            }
            if (materialChanged || !coverage.hasDisplayList()) {
            coverage.setPosition(0, 0, width, height)
            val foreground = coverage.beginRecording(width, height)
            try { foreground.drawRenderNode(material) } finally { coverage.endRecording() }
            }
            val save = canvas.save()
            try { canvas.translate(left, top); canvas.drawRenderNode(coverage) }
            finally { canvas.restoreToCount(save) }
        }

        private fun bindLens(width: Float, height: Float, pad: Float, density: Float,
            bodies: List<NativeGlassFusionBody>, standard: GlassStandard, blends: List<Float>, optics: NativeFusionOptics) {
            lens.setFloatUniform("uSize", width, height)
            lens.setFloatUniform("uInputOffset", pad, pad)
            lens.setFloatUniform("uSampleSize", width + pad * 2, height + pad * 2)
            lens.setFloatUniform("uNativeLens", optics.refractionHeightDp * density, optics.refractionAmountDp * density,
                if (optics.depth) 1f else 0f, if (optics.dispersion) 1f else 0f)
            lens.setFloatUniform("uOptics", optics.refractionHeightDp * density, optics.refractionAmountDp * density)
            lens.setFloatUniform("uDispersion", 0f)
            lens.setFloatUniform("uEndShade", 0f)
            lens.setFloatUniform("uDensity", density)
            lens.setFloatUniform("uRadius", 0f)
            lens.setFloatUniform("uCornerPower", 2f)
            lens.setIntUniform("uOutlineEnabled", 0)
            lens.setFloatUniform("uOutlineRect", 0f, 0f, 0f, 0f)
            lens.setFloatUniform("uOutlineRadius", 0f)
            lens.setIntUniform("uMorphEnabled", 0)
            lens.setFloatUniform("uMorphPlatter", 0f, 0f, 0f, 0f)
            lens.setFloatUniform("uMorphDroplet", 0f, 0f, 0f, 0f)
            lens.setFloatUniform("uMorphSpec", 0f, 0f)
            lens.setIntUniform("uCount", bodies.size)
            val scales = FloatArray(12) { 1f }
            for (i in 0..5) {
                val body = bodies.getOrNull(i)
                lens.setFloatUniform("uPill$i", body?.bounds?.center?.x ?: 0f, body?.bounds?.center?.y ?: 0f,
                    (body?.bounds?.width ?: 0f) * .5f, (body?.bounds?.height ?: 0f) * .5f)
                if (body != null) {
                    val (sx, sy) = nativeFusionScale(body, standard)
                    scales[i * 2] = sx; scales[i * 2 + 1] = sy
                }
            }
            lens.setFloatUniform("uPillScales", scales)
            lens.setFloatUniform("uBlends", FloatArray(4) { blends.getOrElse(it) { 0f } })
            lens.setFloatUniform("uBlendLast", blends.getOrElse(4) { 0f })
        }

        private fun bindFeather(bodies: List<NativeGlassFusionBody>, standard: GlassStandard, blends: List<Float>,
            density: Float, style: ViewportGlassStyle) {
            val scales = FloatArray(12) { 1f }
            for (index in 0..5) {
                val body = bodies.getOrNull(index)
                feather.setFloatUniform("uPill$index", body?.bounds?.center?.x ?: 0f, body?.bounds?.center?.y ?: 0f,
                    (body?.bounds?.width ?: 0f) * .5f, (body?.bounds?.height ?: 0f) * .5f)
                if (body != null) {
                    val (sx, sy) = nativeFusionScale(body, standard)
                    scales[index * 2] = sx; scales[index * 2 + 1] = sy
                }
            }
            feather.setIntUniform("uCount", bodies.size)
            feather.setFloatUniform("uPillScales", scales)
            feather.setFloatUniform("uBlends", FloatArray(4) { blends.getOrElse(it) { 0f } })
            feather.setFloatUniform("uBlendLast", blends.getOrElse(4) { 0f })
            feather.setFloatUniform("uDensity", density)
            feather.setFloatUniform("uRim26", if (standard == GlassStandard.Ios26) style.highlightWidthDp * density else 0f)
        }

        fun release() {
            materialKey = null
            captureKey = null
            capture.discardDisplayList(); material.discardDisplayList(); coverage.discardDisplayList()
        }
    }

    override fun onViewAttachedToWindow(view: View) = Unit
    override fun onViewDetachedFromWindow(view: View) = release()
    fun release() { connections.forEach { it.release() }; connections.clear() }
}
