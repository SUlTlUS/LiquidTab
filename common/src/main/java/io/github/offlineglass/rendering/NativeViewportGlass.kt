package io.github.offlineglass.rendering

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import io.github.offlineglass.config.GlassConfig
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Samples the native page viewport, never an ancestor containing this drawable. */
internal class NativeViewportGlass(
    private val target: View,
) : Drawable() {
    private var scene: View? = null
    private var recordedBackdrop: RenderNode? = null
    private val node = RenderNode("LiquidTabViewportBackdrop")
    private var backdropKey: RetainedBackdropKey? = null
    private var appliedBackdropEffect: RenderEffect? = null
    private val material = ViewportGlassMaterial()
    private var material27: NativeTopBar27? = null
    private var material27Unavailable = false
    private val renderNodeField = runCatching {
        View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
    }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val contentRect = RectF()
    private val clipLease = ViewportGlassClipLease()
    private var contentViews: List<View>? = null
    var canvasContentMotion = false
    var onFusionGeometryChanged: (() -> Unit)? = null
    var fusionCapsule = false
    /** Compact playback controls project their shadow with the native View outline. */
    var outerShadowEnabled = true
    private val outlineBounds = Rect()
    private var outlineRadius = 0f
    /** Whole Bilibili rows retain native child viewports inside the moving capsule. */
    var clipContentToSurface = false
    var restingContentInsetDp = 0f
    internal val clipsRestingContent: Boolean
        get() = clipContentToSurface && restingContentInsetDp > 0f && !contentRect.isEmpty
    var useOriginalSketchMotion = false
    /** Search-only guard for stale controls clipped out by a page transition. */
    var requireVisibleBoundsForTouch = false
    private val gestureBounds = Rect()
    private val touchVisibleBounds = Rect()
    private var originalMotion: OriginalSketchInteraction? = null
    private var ignoreOriginalFrames = false
    private val originalTransform = floatArrayOf(1f, 1f, 0f, 0f)
    val motionActive: Boolean get() = if (useOriginalSketchMotion)
        activePointer >= 0 || pressProgress != 0f || originalTransform[0] != 1f || originalTransform[1] != 1f ||
            originalTransform[2] != 0f || originalTransform[3] != 0f
        else pressProgress > 0f

    private var wholeViewMotion = false
    private val viewMotion = ViewportGlassViewMotion(::writeContentTransform)
    /** Restricted toolbars keep their native icon size and move only within available ink margins. */
    var dragLimitDp: Float? = null
    private var dragRange = ViewportGlassDragRange.NONE
    private val evaluatedMotion = FloatArray(4)
    private val motionMatrix = Matrix()
    fun setMotionContent(views: List<View>, animateWholeView: Boolean = false) {
        if (contentViews == views && wholeViewMotion == animateWholeView) return
        if (contentViews != null) resetPress()
        ViewportGlassContent.unbind(this)
        contentViews = views.toList()
        wholeViewMotion = animateWholeView
        if (!wholeViewMotion) ViewportGlassContent.bind(this, views)
    }

    private fun bindContent() {
        ensureMotionLifecycle()
        if (!canvasContentMotion && !wholeViewMotion) ViewportGlassContent.bind(this, contentViews ?: listOf(target))
    }

    private fun invalidateMotion() {
        if (wholeViewMotion) viewMotion.update(contentViews.orEmpty(), motionActive)
        invalidateSelf()
        (contentViews ?: listOf(target)).forEach { it.invalidate() }
        target.invalidate()
        onFusionGeometryChanged?.invoke()
    }
    private val clip = Path()
    private val contentClip = Path()
    private val sourcePosition = IntArray(2)
    private val targetPosition = IntArray(2)
    private var config = GlassConfig()
    private var interactionEnabled: Boolean? = null
    /** Set while the owning page is hidden; window touches must not revive a stale surface. */
    private var retired = false

    /** Retire this surface on a page switch without destroying its reusable state. */
    fun retire() {
        if (retired) return
        retired = true
        ViewportGlassTouches.unregister(this)
        ViewportGlassContent.unbind(this)
        resetPress()
        // The Sketch bridge owns a ComposeView in the window overlay. Leaving it
        // attached paints a second press highlight over the returning home row.
        originalMotion?.release()
        originalMotion = null
        node.discardDisplayList()
        backdropKey = null
        appliedBackdropEffect = null
        invalidateSelf()
    }

    /** Re-arm only when the owning page is explicitly active again. update() must not do this. */
    fun revive() {
        if (!retired) return
        retired = false
        interactionEnabled = null
    }

    private fun configureInteraction(value: GlassConfig) {
        val enabled = !retired && value.liquidGlassEnabled && !value.solidBarEnabled && value.topGlass.interactive
        if (enabled) {
            ViewportGlassTouches.register(this)
            bindContent()
        } else if (interactionEnabled != false) {
            ViewportGlassTouches.unregister(this)
            ViewportGlassContent.unbind(this)
            resetPress()
            originalMotion?.release(); originalMotion = null
        }
        interactionEnabled = enabled
    }
    private var dark = false
    var style = ViewportGlassStyle()
        set(value) { if (field != value) { field = value; invalidateSelf() } }
    private val screenPosition = IntArray(2)
    private var activePointer = -1
    private var touchX = 0f
    private var touchY = 0f
    private var startTouchX = 0f
    private var startTouchY = 0f
    private var pressProgress = 0f
    private val pressAnimator = ValueAnimator().apply {
        duration = 650L
        // Sketch InteractiveHighlight: spring(dampingRatio = .5, stiffness = 300).
        setInterpolator { fraction ->
            if (fraction >= 1f) 1f else {
                val t = fraction * 0.65f
                val omega = sqrt(300f)
                val damped = omega * sqrt(0.75f)
                1f - exp(-0.5f * omega * t) * (cos(damped * t) + sin(damped * t) / sqrt(3f))
            }
        }
        addUpdateListener {
            if (!target.isAttachedToWindow) {
                resetPress()
                return@addUpdateListener
            }
            pressProgress = it.animatedValue as Float
            // The first press frame is also zero; only a released gesture may restore clipping.
            if (pressProgress == 0f && activePointer < 0) clipLease.release()
            invalidateMotion()
        }
    }
    var contentTopInset = 0
    var cornerRadiusDp: Float? = null
    var horizontalInsetDp = 0f
    var verticalInsetDp = 0f
    var inputSurface = false
    var surfaceColor: Int? = null
    var recordedOffsetX = 0f
    var recordedOffsetY = 0f
    var motionOriginX = 0f
    var motionOriginY = 0f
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

    fun update(value: GlassConfig, isDark: Boolean, backdrop: View?, recording: RenderNode? = null) {
        configureInteraction(value)
        val safeBackdrop = backdrop?.takeUnless { candidate ->
            generateSequence(target as View?) { it.parent as? View }.any { it === candidate }
        }
        val safeRecording = recording.takeIf { safeBackdrop != null }
        if (config == value && dark == isDark && scene === safeBackdrop && recordedBackdrop === safeRecording) return
        if (scene !== safeBackdrop || recordedBackdrop !== safeRecording) node.discardDisplayList()
        scene = safeBackdrop
        recordedBackdrop = safeRecording
        config = value
        style = ViewportGlassStyle.from(value.topGlass)
        dark = isDark
        // Called only on a frame already requested by the app. No frame pump.
        invalidateSelf()
    }

    /** Independent display list recorded with the native Compose header omitted. */
    fun updateRecorded(value: GlassConfig, isDark: Boolean, source: View, recording: RenderNode) {
        configureInteraction(value)
        scene = source
        recordedBackdrop = recording
        config = value
        style = ViewportGlassStyle.from(value.topGlass)
        dark = isDark
    }

    fun refreshBackdrop() = invalidateSelf()

    /** Read the same live transform as the body, without drawing or changing native hit bounds. */
    fun fusionBody(): NativeGlassFusionBody? {
        if (!fusionCapsule || cornerRadiusDp != null || !config.liquidGlassEnabled ||
            config.solidBarEnabled || bounds.isEmpty) return null
        val density = target.resources.displayMetrics.density
        val left = bounds.left + horizontalInsetDp * density
        val top = bounds.top + contentTopInset + verticalInsetDp * density
        val width = bounds.width() - 2f * horizontalInsetDp * density
        val height = bounds.height() - contentTopInset - 2f * verticalInsetDp * density
        if (width <= 0f || height <= 0f) return null
        val motion = evaluateMotion(pressProgress, width, height)
        return nativeFusionBody(androidx.compose.ui.geometry.Rect(left, top, left + width, top + height),
            motion[0], motion[1], motion[2], motion[3], pressProgress, surfaceTint())
    }

    private fun surfaceTint(use27: Boolean = material27 != null): Int {
        val alpha = if (config.solidBarEnabled) 255 else
            ((if (dark) config.darkAlpha else config.lightAlpha) * 255f).roundToInt()
        val tint = surfaceColor?.let { (it and 0x00ffffff) or (alpha shl 24) }
            ?: if (dark) Color.argb(alpha, 25, 25, 29) else if (inputSurface)
            Color.argb(alpha, 232, 236, 242) else Color.argb(alpha, 255, 255, 255)
        return if (use27 && config.liquidGlassEnabled && !config.solidBarEnabled &&
            config.topGlass.style == io.github.offlineglass.config.TopBarStyle.IOS27)
            material27?.tint(dark) ?: tint else tint
    }

    override fun onBoundsChange(bounds: Rect) {
        outlineBounds.setEmpty()
    }

    override fun getOutline(outline: Outline) {
        if (outerShadowEnabled) { super.getOutline(outline); return }
        if (!outlineBounds.isEmpty) outline.setRoundRect(outlineBounds, outlineRadius)
        else {
            val d = target.resources.displayMetrics.density
            val left = (bounds.left + horizontalInsetDp * d).roundToInt()
            val top = (bounds.top + contentTopInset + verticalInsetDp * d).roundToInt()
            val right = (bounds.right - horizontalInsetDp * d).roundToInt()
            val bottom = (bounds.bottom - verticalInsetDp * d).roundToInt()
            if (right <= left || bottom <= top) { outline.setEmpty(); return }
            val radius = cornerRadiusDp?.let { it * d } ?: (bottom - top) / 2f
            outline.setRoundRect(left, top, right, bottom, radius.coerceAtMost(min(right - left, bottom - top) / 2f))
        }
        outline.alpha = 1f
    }

    /** The group owns material only; this drawable still maintains native motion and input state. */
    internal var fusionMaterialOwned = false

    override fun draw(output: Canvas) {
        val density = target.resources.displayMetrics.density
        rect.set(bounds.left + horizontalInsetDp * density,
            bounds.top + contentTopInset + verticalInsetDp * density,
            bounds.right - horizontalInsetDp * density, bounds.bottom - verticalInsetDp * density)
        val w = rect.width().roundToInt()
        val h = rect.height().roundToInt()
        if (w <= 0 || h <= 0) return
        val liquid = config.liquidGlassEnabled && !config.solidBarEnabled
        val progress = if (liquid) {
            if (useOriginalSketchMotion) pressProgress else pressProgress.coerceIn(0f, 1.15f)
        } else 0f
        contentRect.set(rect)
        if (liquid && useOriginalSketchMotion && !retired && originalMotion == null && target.isAttachedToWindow) {
            originalMotion = OriginalSketchInteraction(target,
                onBegin = { x, y ->
                    ignoreOriginalFrames = false
                    startTouchX = x; startTouchY = y; touchX = x; touchY = y
                    activePointer = 0
                    clipLease.acquire((contentViews ?: listOf(target)) + target)
                    invalidateMotion()
                },
                onEnd = {
                    activePointer = -1
                    if (!motionActive) clipLease.release()
                    invalidateMotion()
                },
                onFrame = { p, offsetX, offsetY, sx, sy, dx, dy ->
                    if (!ignoreOriginalFrames) {
                        pressProgress = p
                        touchX = startTouchX + offsetX; touchY = startTouchY + offsetY
                        originalTransform[0] = sx; originalTransform[1] = sy
                        originalTransform[2] = dx; originalTransform[3] = dy
                        if (!motionActive) clipLease.release()
                        invalidateMotion()
                    }
                })
        }
        gestureBounds.set(bounds)
        originalMotion?.layout(gestureBounds)
        val motion = evaluateMotion(progress)
        val scaleX = motion[0]
        val scaleY = motion[1]
        rect.inset(-rect.width() * (scaleX - 1f) / 2f, -rect.height() * (scaleY - 1f) / 2f)
        rect.offset(motion[2], motion[3])
        val baseRadius = cornerRadiusDp?.let { it * density }
            ?: contentRect.height() / 2f
        val radiusX = (baseRadius * scaleX).coerceIn(0f, rect.width() / 2f)
        val radiusY = (baseRadius * scaleY).coerceIn(0f, rect.height() / 2f)
        val ios27 = liquid && config.topGlass.style == io.github.offlineglass.config.TopBarStyle.IOS27
        val radius = if (ios27 && fusionCapsule && cornerRadiusDp == null)
            min(rect.width(), rect.height()) / 2f else min(radiusX, radiusY)
        val native27 = if (ios27 && output.isHardwareAccelerated && !material27Unavailable) {
            material27 ?: runCatching { NativeTopBar27(target).also { material27 = it } }
                .onFailure {
                    material27Unavailable = true
                    logOnce("27 material unavailable: ${it.javaClass.simpleName}")
                }.getOrNull()
        } else null
        if (!outerShadowEnabled) {
            val left = rect.left.roundToInt()
            val top = rect.top.roundToInt()
            val right = rect.right.roundToInt()
            val bottom = rect.bottom.roundToInt()
            if (outlineBounds.left != left || outlineBounds.top != top || outlineBounds.right != right ||
                outlineBounds.bottom != bottom || outlineRadius != radius) {
                outlineBounds.set(left, top, right, bottom)
                outlineRadius = radius
                target.invalidateOutline()
            }
        }
        clip.reset()
        clip.addRoundRect(rect, radiusX, radiusY, Path.Direction.CW)
        native27?.outline(rect, radius, clip)
        if (liquid && !ios27 && output.isHardwareAccelerated) {
            runCatching {
                material.prepare(rect, radius, density, dark, 1f, style)
                if (outerShadowEnabled && style.shadowRadiusDp > 0f) material.drawShadow(output, rect, clip)
            }.onFailure { logOnce("material unavailable: ${it.javaClass.simpleName}") }
        }
        if (fusionMaterialOwned && liquid && output.isHardwareAccelerated) return
        val canvas = native27?.begin(rect, radius, density, dark) ?: output
        try {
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
                val blur = config.topGlass.blurRadius * density
                val pad = style.samplePadding(blur, density, liquid)
                source.getLocationInWindow(sourcePosition)
                target.getLocationInWindow(targetPosition)
                val key = RetainedBackdropKey(sourceNode,
                    kotlin.math.ceil(rect.width()).toInt() + 2 * pad,
                    kotlin.math.ceil(rect.height()).toInt() + 2 * pad,
                    sourcePosition[0] - (if (recordedBackdrop == null) source.x else recordedOffsetX) - targetPosition[0] - rect.left + pad,
                    sourcePosition[1] - (if (recordedBackdrop == null) source.y else recordedOffsetY) - targetPosition[1] - rect.top + pad,
                    backdropBaseColor)
                if (backdropKey != key || !node.hasDisplayList()) {
                    node.setPosition(0, 0, key.width, key.height)
                    val recording = node.beginRecording()
                    try {
                        backdropBaseColor?.let { recording.drawColor(it) }
                        recording.translate(key.translationX, key.translationY)
                        recording.drawRenderNode(sourceNode)
                    } finally { node.endRecording() }
                    backdropKey = key
                }
                val effect = material.effect(rect.width(), rect.height(), radius, pad, blur, density, liquid, style)
                if (appliedBackdropEffect !== effect) {
                    node.setRenderEffect(effect)
                    appliedBackdropEffect = effect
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
                    // Skin is part of the original surface, so use its original
                    // viewport mapping and the same affine motion as the glass.
                    // An unmoved skin leaves a rectangular patch inside an
                    // expanded capsule, especially at full native skin alpha.
                    canvas.translate(rect.centerX() - contentRect.centerX(), rect.centerY() - contentRect.centerY())
                    canvas.scale(scaleX, scaleY, contentRect.centerX(), contentRect.centerY())
                    val cropTop = (targetPosition[1] + contentRect.top - sourcePosition[1])
                        .coerceIn(0f, (source.height - contentRect.height()).coerceAtLeast(0f))
                    canvas.translate((sourcePosition[0] - targetPosition[0]).toFloat(), contentRect.top - cropTop)
                    source.draw(canvas)
                } finally { canvas.restoreToCount(skinSave) }
            }.onFailure { logOnce("skin unavailable: ${it.javaClass.simpleName}") }
        }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = surfaceTint(native27 != null)
        if (native27 != null) canvas.drawRect(rect, paint)
        else canvas.drawRoundRect(rect, radiusX, radiusY, paint)
        if (liquid && canvas.isHardwareAccelerated) {
            runCatching { if (!ios27) material.drawFront(canvas, rect, true, style) }
                .onFailure { logOnce("material front unavailable: ${it.javaClass.simpleName}") }
            drawInteractiveHighlight(canvas, progress)
        }
        canvas.restoreToCount(save)
        if (config.outlineEnabled && (!liquid || !canvas.isHardwareAccelerated)) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            paint.shader = LinearGradient(0f, rect.top, rect.right, rect.bottom,
                if (inputSurface && !dark) intArrayOf(0xCCFFFFFF.toInt(), 0x20949FAF, 0x50949FAF)
                else intArrayOf(0xB3FFFFFF.toInt(), 0x16FFFFFF, 0x66FFFFFF), null, Shader.TileMode.CLAMP)
            rect.inset(density / 2f, density / 2f)
            canvas.drawRoundRect(rect, radiusX, radiusY, paint)
            paint.shader = null
            paint.style = Paint.Style.FILL
        }
        } finally {
            native27?.end()
        }
        native27?.draw(output, rect)
    }

    internal fun drawFusionInteraction(canvas: Canvas) {
        val save = canvas.save()
        try { canvas.clipPath(clip); drawInteractiveHighlight(canvas, pressProgress.coerceIn(0f, 1.15f)) }
        finally { canvas.restoreToCount(save) }
    }

    private fun drawInteractiveHighlight(canvas: Canvas, progress: Float) {
        if (progress <= 0f) return
        // Same 8% wash + 15% radial lobe as Sketch InteractiveHighlight.
        paint.style = Paint.Style.FILL
        paint.blendMode = BlendMode.PLUS
        paint.color = Color.argb((0.08f * progress * 255).roundToInt(), 255, 255, 255)
        canvas.drawRect(rect, paint)
        paint.color = Color.WHITE
        paint.shader = RadialGradient(touchX.coerceIn(rect.left, rect.right), touchY.coerceIn(rect.top, rect.bottom),
            min(rect.width(), rect.height()) * 1.5f,
            intArrayOf(Color.argb((0.15f * progress * 255).roundToInt(), 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(rect, paint)
        paint.shader = null
        paint.blendMode = BlendMode.SRC_OVER
    }

    /** Observe the existing window dispatch; never consume or replace native listeners. */
    fun observeTouch(root: View, event: MotionEvent) {
        if (target.rootView !== root) return
        if (retired) { resetPress(); return }
        if (!target.isShown || bounds.isEmpty || !config.liquidGlassEnabled || config.solidBarEnabled || !config.topGlass.interactive) {
            resetPress()
            return
        }
        // A tab switch can leave the old row VISIBLE but clipped off-screen.
        // isShown() ignores clipping; letting such a row start a press would
        // acquire the transient clip lease and repaint the outgoing top bar.
        if (requireVisibleBoundsForTouch && event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (target.alpha <= 0f || !target.getGlobalVisibleRect(touchVisibleBounds) ||
                !touchVisibleBounds.contains(event.rawX.roundToInt(), event.rawY.roundToInt())) {
                resetPress()
                return
            }
        }
        if (useOriginalSketchMotion) {
            if (!ValueAnimator.areAnimatorsEnabled()) { resetPress(); return }
            originalMotion?.observe(event)
            return
        }
        target.getLocationOnScreen(screenPosition)
        fun position(index: Int) {
            touchX = event.getRawX(index) - screenPosition[0] - motionOriginX
            touchY = event.getRawY(index) - screenPosition[1] - motionOriginY
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endPress()
                position(0)
                if (!rect.contains(touchX, touchY)) return
                val radius = cornerRadiusDp?.let { it * target.resources.displayMetrics.density }
                    ?.coerceIn(0f, min(rect.width(), rect.height()) / 2f) ?: rect.height() / 2f
                val dx = touchX - touchX.coerceIn(rect.left + radius, rect.right - radius)
                val dy = touchY - touchY.coerceIn(rect.top + radius, rect.bottom - radius)
                if (dx * dx + dy * dy > radius * radius) return
                activePointer = event.getPointerId(0)
                dragLimitDp?.let { maximum ->
                    dragRange = ViewportGlassDragRange.capture(contentViews.orEmpty(), target,
                        maximum * target.resources.displayMetrics.density)
                }
                clipLease.acquire((contentViews ?: listOf(target)) + target,
                    preserveChildClipping = target.takeIf { clipContentToSurface })
                startTouchX = touchX
                startTouchY = touchY
                animatePress(1f)
            }
            MotionEvent.ACTION_MOVE -> if (activePointer >= 0) {
                val index = event.findPointerIndex(activePointer)
                if (index >= 0) { position(index); invalidateMotion() } else endPress()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endPress()
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == activePointer) endPress()
        }
    }

    private fun animatePress(value: Float) {
        pressAnimator.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) { resetPress(); return }
        pressAnimator.setFloatValues(pressProgress, value)
        pressAnimator.start()
    }

    private fun endPress() {
        if (activePointer < 0) return
        activePointer = -1
        animatePress(0f)
    }

    private fun resetPress() {
        val changed = motionActive || pressAnimator.isRunning
        ignoreOriginalFrames = true
        originalMotion?.cancel()
        originalTransform[0] = 1f; originalTransform[1] = 1f
        originalTransform[2] = 0f; originalTransform[3] = 0f
        pressAnimator.cancel()
        pressProgress = 0f
        activePointer = -1
        viewMotion.release()
        dragRange = ViewportGlassDragRange.NONE
        clipLease.release()
        if (changed) invalidateMotion()
    }

    private val motionLifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            resetPress()
            originalMotion?.release(); originalMotion = null
        }
    }
    private var lifecycleAttached = false
    private fun ensureMotionLifecycle() {
        if (lifecycleAttached) return
        lifecycleAttached = true
        target.addOnAttachStateChangeListener(motionLifecycle)
    }

    /** Compose adapters call this around their original drawContent callback. */
    fun drawContent(canvas: Canvas, content: () -> Unit) {
        val save = canvas.save()
        try { transformContent(canvas, target); content() }
        finally { canvas.restoreToCount(save) }
    }

    fun transformContent(canvas: Canvas, native: View) {
        val moving = motionActive
        if (contentRect.isEmpty || (!moving && !clipsRestingContent)) return
        if (clipContentToSurface) {
            target.getLocationInWindow(targetPosition)
            native.getLocationInWindow(sourcePosition)
            val x = (targetPosition[0] - sourcePosition[0] + native.scrollX).toFloat()
            val y = (targetPosition[1] - sourcePosition[1] + native.scrollY).toFloat()
            contentClip.set(clip)
            contentClip.offset(x, y)
            canvas.clipPath(contentClip)
            if (!moving) {
                val inset = (restingContentInsetDp * target.resources.displayMetrics.density)
                    .coerceAtMost(contentRect.width() / 2f)
                canvas.clipRect(contentRect.left + x + inset, contentRect.top + y,
                    contentRect.right + x - inset, contentRect.bottom + y)
            }
        }
        if (!moving) return
        writeContentTransform(native, motionMatrix)
        canvas.concat(motionMatrix)
    }

    private fun evaluateMotion(progress: Float, width: Float = contentRect.width(),
        height: Float = contentRect.height()): FloatArray {
        if (useOriginalSketchMotion) return originalTransform
        val size = min(width, height)
        val scale = if (dragLimitDp != null) 1f else
            1f + style.pressedExpansionDp * target.resources.displayMetrics.density * progress / size
        val limit = size * scale
        val dx = limit * tanh(style.dragStrength * (touchX - startTouchX) / limit) * progress
        val dy = limit * tanh(style.dragStrength * (touchY - startTouchY) / limit) * progress
        evaluatedMotion[0] = scale
        evaluatedMotion[1] = scale
        evaluatedMotion[2] = if (dragLimitDp != null) dragRange.x(dx) else dx
        evaluatedMotion[3] = if (dragLimitDp != null) dragRange.y(dy) else dy
        return evaluatedMotion
    }

    /** The glass and native controls use exactly the same bounded displacement. */
    private fun writeContentTransform(native: View, matrix: Matrix) {
        matrix.reset()
        if (!motionActive || contentRect.isEmpty) return
        val p = pressProgress.coerceIn(0f, 1.15f)
        val motion = evaluateMotion(p)
        val scaleX = motion[0]
        val scaleY = motion[1]
        val dx = motion[2]
        val dy = motion[3]
        var offsetX = 0f
        var offsetY = 0f
        if (native !== target) {
            target.getLocationInWindow(targetPosition)
            native.getLocationInWindow(sourcePosition)
            offsetX = (targetPosition[0] - sourcePosition[0]).toFloat()
            offsetY = (targetPosition[1] - sourcePosition[1]).toFloat()
        }
        if (clipContentToSurface) {
            // View records onDraw/dispatchDraw after translating by -scrollX/Y;
            // its background drawable uses unscrolled viewport coordinates.
            offsetX += native.scrollX
            offsetY += native.scrollY
        }
        val cx = contentRect.centerX() + offsetX
        val cy = contentRect.centerY() + offsetY
        matrix.setScale(scaleX, scaleY, cx, cy)
        matrix.postTranslate(dx, dy)
    }

    private var logged = false
    private fun logOnce(message: String) {
        if (logged) return
        logged = true
        android.util.Log.w("LiquidTabTopBar", message)
    }

    fun release() {
        onFusionGeometryChanged = null
        target.removeOnAttachStateChangeListener(motionLifecycle)
        lifecycleAttached = false
        interactionEnabled = null
        ViewportGlassTouches.unregister(this)
        ViewportGlassContent.unbind(this)
        resetPress()
        originalMotion?.release(); originalMotion = null
        material.release()
        material27?.release()
        material27 = null
        material27Unavailable = false
        skinAnimator.cancel()
        animatedSkinAlpha = skinAlpha.toFloat()
        node.discardDisplayList()
        backdropKey = null
        appliedBackdropEffect = null
        scene = null
        skin = null
        recordedBackdrop = null
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
