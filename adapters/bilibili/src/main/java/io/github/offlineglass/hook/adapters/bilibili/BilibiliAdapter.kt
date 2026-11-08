package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.TargetAdapter

/** Domestic Bilibili's app-owned bottom navigation policy and artwork. */
internal object BilibiliAdapter : TargetAdapter {
    override val key = "bilibili"
    override val preserveMeloXNativeSlotContent = true
    override val nativeIconScale = BilibiliVisualPolicy.NAVIGATION_ICON_SCALE
    // Project the live native row so paid/theme skins keep their artwork,
    // selected colors, animation and badges instead of our static icon paths.
    override val ownsNavigationDrawing = false
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val trackSourceDrawableIdentity = true
    override fun createNavigationState(context: android.content.Context) =
        object : io.github.offlineglass.hook.adapters.AppNavigationState {
            private var lastDark: Boolean? = null
            private var renderDark: Boolean? = null
            private var loggedLabels = false
            private var iconScratch: android.graphics.Bitmap? = null
            private val iconPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            private val clearPaint = android.graphics.Paint().apply { blendMode = android.graphics.BlendMode.CLEAR }
            private val iconBounds = android.graphics.Rect()
            private val scratchBounds = android.graphics.Rect()
            private val enlargedBounds = android.graphics.RectF()
            private val sourcePosition = IntArray(2)
            private val iconPosition = IntArray(2)

            private fun enlargeIcons(source: android.view.ViewGroup, target: android.graphics.Bitmap) {
                val iconIds = setOf(source.biliId("tab_icon"), source.biliId("tab_image")) - android.view.View.NO_ID
                source.getLocationInWindow(sourcePosition)
                val canvas = Canvas(target)
                val pending = ArrayDeque<android.view.View>()
                pending.add(source)
                while (pending.isNotEmpty()) {
                    val view = pending.removeLast()
                    if (view is android.widget.ImageView && view.id in iconIds && view.visibility == android.view.View.VISIBLE &&
                        view.width > 0 && view.height > 0) {
                        view.getLocationInWindow(iconPosition)
                        val x = iconPosition[0] - sourcePosition[0]
                        val y = iconPosition[1] - sourcePosition[1]
                        iconBounds.set(x, y, x + view.width, y + view.height)
                        if (iconBounds.intersect(0, 0, target.width, target.height)) {
                            val w = iconBounds.width()
                            val h = iconBounds.height()
                            var scratch = iconScratch
                            if (scratch == null || scratch.width < w || scratch.height < h) {
                                val scratchWidth = maxOf(w, scratch?.width ?: 0)
                                val scratchHeight = maxOf(h, scratch?.height ?: 0)
                                scratch?.recycle()
                                scratch = android.graphics.Bitmap.createBitmap(scratchWidth, scratchHeight, android.graphics.Bitmap.Config.ARGB_8888)
                                iconScratch = scratch
                            }
                            scratch.eraseColor(android.graphics.Color.TRANSPARENT)
                            scratchBounds.set(0, 0, w, h)
                            Canvas(scratch).drawBitmap(target, iconBounds, scratchBounds, iconPaint)
                            canvas.drawRect(iconBounds, clearPaint)
                            enlargedBounds.set(iconBounds)
                            val grow = (BilibiliVisualPolicy.NAVIGATION_ICON_SCALE - 1f) / 2f
                            enlargedBounds.inset(-w * grow, -h * grow)
                            canvas.drawBitmap(scratch, scratchBounds, enlargedBounds, iconPaint)
                        }
                    }
                    if (view is android.view.ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
                }
            }

            override fun dispose() {
                iconScratch?.recycle()
                iconScratch = null
            }

            override fun resolveAutoDarkMode(host: android.view.View): Boolean {
                // Native skins can retain dark/colored labels in night mode.
                // Use the same live app Configuration as the top glass instead
                // of inferring the theme from the skin artwork's text colors.
                val dark = host.resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                if (lastDark != dark) {
                    lastDark = dark
                    de.robv.android.xposed.XposedBridge.log("[LiquidTab][NavigationTheme] source=app-configuration dark=$dark")
                }
                return dark
            }

            private fun skinStrip(source: android.view.ViewGroup?) = source?.let { parent ->
                (0 until parent.childCount).map { parent.getChildAt(it) }.firstOrNull {
                    it.id != android.view.View.NO_ID && runCatching {
                        it.resources.getResourceEntryName(it.id) == "tab_background"
                    }.getOrDefault(false)
                }
            }

            override fun drawNavigationBackground(canvas: Canvas, frame: AdapterNavigationFrame, source: android.view.ViewGroup?) {
                renderDark = frame.darkGlass
                val strip = skinStrip(source) ?: return
                if (strip.width <= 0 || strip.height <= 0 || strip.visibility != android.view.View.VISIBLE) return
                val saved = canvas.saveLayerAlpha(0f, 0f, frame.width.toFloat(), frame.height.toFloat(),
                    (strip.alpha * 96f).toInt().coerceIn(0, 255))
                try {
                    // The skin belongs to the whole glass panel, not to the
                    // inset/scaled icon slots. The host supplies its outline.
                    canvas.scale(frame.width.toFloat() / strip.width, frame.height.toFloat() / strip.height)
                    strip.draw(canvas)
                } finally { canvas.restoreToCount(saved) }
            }

            override fun captureNavigation(source: android.view.ViewGroup, target: android.graphics.Bitmap): Boolean {
                // Capture artwork only; the panel-sized skin is drawn separately.
                val strip = skinStrip(source)
                val stripAlpha = strip?.alpha
                val sourceAlpha = source.alpha
                val labels = mutableListOf<Pair<android.widget.TextView, android.content.res.ColorStateList>>()
                try {
                    if (renderDark ?: resolveAutoDarkMode(source)) {
                        val pending = ArrayDeque<android.view.View>()
                        pending.add(source)
                        while (pending.isNotEmpty()) {
                            val view = pending.removeFirst()
                            // Match only native bottom labels, never badges,
                            // skin images or other app text.
                            if (view is android.widget.TextView && view.id == source.biliId("tab_comment")) {
                                val color = view.currentTextColor
                                val luminance = 0.2126f * android.graphics.Color.red(color) +
                                    0.7152f * android.graphics.Color.green(color) + 0.0722f * android.graphics.Color.blue(color)
                                if (luminance < 210f) {
                                    labels += view to view.textColors
                                    val blend = ((210f - luminance) / (255f - luminance)).coerceIn(0f, 1f)
                                    fun lift(value: Int) = (value + (255 - value) * blend).toInt().coerceIn(0, 255)
                                    view.setTextColor(android.graphics.Color.argb(android.graphics.Color.alpha(color),
                                        lift(android.graphics.Color.red(color)), lift(android.graphics.Color.green(color)),
                                        lift(android.graphics.Color.blue(color))))
                                }
                            }
                            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
                        }
                    }
                    strip?.alpha = 0f
                    source.alpha = 1f
                    target.eraseColor(android.graphics.Color.TRANSPARENT)
                    source.draw(Canvas(target))
                    // Enlarge only captured icon pixels; labels, skin and native
                    // View transforms keep their original metrics and behavior.
                    enlargeIcons(source, target)
                    if (!loggedLabels && labels.isNotEmpty()) {
                        loggedLabels = true
                        de.robv.android.xposed.XposedBridge.log("[LiquidTab][NavigationTheme] native night labels lifted=${labels.size}")
                    }
                } finally {
                    labels.forEach { (view, colors) -> view.setTextColor(colors) }
                    if (stripAlpha != null) strip.alpha = stripAlpha
                    source.alpha = sourceAlpha
                }
                return true
            }

        }
    override val usesContentDarkMode = true
    override val sceneVisibilityAnimation = true
    override val drawsNavigationInOptics = true
    override val accentColor: Int = 0xFFFB7299.toInt()
    override val sourceIconScale = 1.15f
    override val sourceTextTranslationDp = 4f
    override val sourceIconTranslationDp = 0f
    override val snapIndicatorToSelectionOnRebind = true
    override val refreshHostGeometryOnRebind = true
    override fun screenReferenceHeight(rootHeight: Int?, displayHeight: Int): Int =
        maxOf(rootHeight ?: 0, displayHeight)

    const val PUBLISH_INDEX = 2
    const val SHOP_INDEX = 3
    override fun drawNavigation(canvas: Canvas, frame: AdapterNavigationFrame) =
        BilibiliRenderer.draw(canvas, frame)
    override fun hookSignals() = io.github.offlineglass.hook.adapters.bilibili.hookSignals()
    override fun installHooks(
        lpparam: de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam,
        spec: io.github.offlineglass.targets.TargetSpec,
    ) {
        runCatching { BilibiliPlaybackAdHooks.install() }
            .onFailure { de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] ad hooks unavailable: $it") }
        // A changed page-specific contract must not abort common navigation hooks.
        runCatching { BilibiliTopBarHooks.install(lpparam) }
            .onFailure {
                de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] page hooks unavailable: $it")
                android.util.Log.e("LiquidTabInject", "Bilibili page hooks unavailable; navigation continues", it)
            }
    }
}
