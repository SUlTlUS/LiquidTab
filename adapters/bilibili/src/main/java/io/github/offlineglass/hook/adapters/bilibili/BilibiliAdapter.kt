package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.util.WeakHashMap
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.TargetAdapter

/** Domestic Bilibili's app-owned bottom navigation policy and artwork. */
internal object BilibiliAdapter : TargetAdapter {
    override val key = "bilibili"
    override val preserveMeloXNativeSlotContent = true
    override val nativeIconScale: Float get() = BilibiliLocalSkin.iconScale()
    // Project the live native row so paid/theme skins keep their artwork,
    // selected colors, animation and badges instead of our static icon paths.
    override val ownsNavigationDrawing = false
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val trackSourceDrawableIdentity = true
    override fun createNavigationState(context: android.content.Context, host: GlassHostLayout) =
        object : io.github.offlineglass.hook.adapters.AppNavigationState {
            private val hostLayout = host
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
            private val slotPosition = IntArray(2)
            private var artwork: BilibiliLocalSkin.Artwork? = null
            private var artworkSelection = -1
            private var partsRevision = -1
            private var currentIconScale = BilibiliSkinPartsStore.DEFAULT_ICON_SCALE
            // Keep native TextView metrics; scaling the View instead of changing
            // setTextSize avoids forcing layout during a navigation screenshot.
            private val originalLabelTransforms = WeakHashMap<TextView, FloatArray>()
            private var lastLabelSource: ViewGroup? = null
            private var lastLabelSyncAt = 0L
            private val skinBounds = android.graphics.RectF()
            private val skinPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = 96 }

            override fun onHostFrame(host: View) {
                BilibiliLocalSkin.request(host)
                val current = BilibiliLocalSkin.artwork
                val selection = hostLayout.meloXSelectedIndex
                // A part switch changes what the getters return without changing
                // the Artwork instance, so the cached snapshot needs its own cue.
                BilibiliLocalSkin.partEnabled(BilibiliSkinParts.NAVIGATION)
                val revision = BilibiliLocalSkin.partsRevision
                BilibiliLocalSkin.refreshSettingsAsync(host.context)
                val iconScale = BilibiliLocalSkin.iconScale()
                val scaleChanged = iconScale != currentIconScale
                if (scaleChanged) currentIconScale = iconScale
                val now = SystemClock.uptimeMillis()
                val source = hostLayout.navigationSource
                val labelsChanged = if (scaleChanged || source !== lastLabelSource ||
                    now - lastLabelSyncAt >= 500L) {
                    lastLabelSource = source
                    lastLabelSyncAt = now
                    syncNavigationLabels()
                } else false
                if (artwork !== current || current != null && artworkSelection != selection ||
                    revision != partsRevision || scaleChanged || labelsChanged) {
                    artwork = current
                    artworkSelection = selection
                    partsRevision = revision
                    hostLayout.invalidateNavigationSnapshot()
                }
            }

            private fun syncNavigationLabels(): Boolean {
                // Enlarged icons consume more of the native icon/label gap.
                // Make labels proportionally smaller and anchor them at the
                // bottom: the top edge moves down as glyphs get larger.
                val delta = currentIconScale - BilibiliSkinPartsStore.DEFAULT_ICON_SCALE
                val textScale = (1f - delta * .5f).coerceIn(.78f, 1.18f)
                var changed = false
                for (index in hostLayout.meloXVisibleIndices) {
                    val slot = hostLayout.navigationSlotForAdapter(index) ?: continue
                    for (name in navigationLabels) {
                        val id = slot.biliId(name)
                        val label = if (id == View.NO_ID) null else slot.findViewById<View>(id) as? TextView
                        if (label == null || !label.isAttachedToWindow || label.width <= 0 || label.height <= 0) continue
                        val original = originalLabelTransforms.getOrPut(label) {
                            floatArrayOf(label.scaleX, label.scaleY, label.pivotX,
                                label.pivotY, label.translationY)
                        }
                        val normalSize = textScale == 1f
                        val targetX = original[0] * textScale
                        val targetY = original[1] * textScale
                        val pivotX = if (normalSize) original[2] else label.width / 2f
                        val pivotY = if (normalSize) original[3] else label.height.toFloat()
                        // A small vertical adjustment follows the icon size
                        // while the bottom-anchored shrink preserves label room.
                        val offsetY = original[4] + delta * 2f * slot.resources.displayMetrics.density
                        if (label.scaleX != targetX || label.scaleY != targetY ||
                            label.pivotX != pivotX || label.pivotY != pivotY ||
                            label.translationY != offsetY) {
                            label.pivotX = pivotX
                            label.pivotY = pivotY
                            label.scaleX = targetX
                            label.scaleY = targetY
                            label.translationY = offsetY
                            changed = true
                        }
                    }
                }
                return changed
            }

            // The dynamic asset keys hold the publish button artwork, so the
            // following/dynamic tab reads the shared channel artwork instead.
            private fun tabForLabel(label: CharSequence?) = BilibiliSkinIcons.tab(label?.toString())

            private fun navigationLabel(slot: View): TextView? = navigationLabels.firstNotNullOfOrNull { name ->
                val id = slot.biliId(name)
                if (id == View.NO_ID) null else slot.findViewById<View>(id) as? TextView
            }

            private fun importedIcon(slot: View, selected: Boolean, publish: Boolean): android.graphics.Bitmap? {
                val skin = artwork ?: return null
                if (publish) return skin.icon("dynamic", selected = false)
                val tab = tabForLabel(navigationLabel(slot)?.text) ?: tabForLabel(slot.contentDescription) ?: return null
                return skin.icon(tab, selected) ?: skin.icon(tab, false)
            }

            private fun importedSnapshotIcons(source: ViewGroup, hidden: MutableMap<View, Float>): List<Pair<android.graphics.Bitmap, RectF>> {
                if (artwork == null) return emptyList()
                source.getLocationInWindow(sourcePosition)
                val density = source.resources.displayMetrics.density
                val slots = host.meloXVisibleIndices.mapNotNull { index ->
                    val slot = host.navigationSlotForAdapter(index) ?: return@mapNotNull null
                    if (slot.width <= 0 || slot.height <= 0 ||
                        generateSequence(slot.parent) { it.parent }.none { it === source }) return@mapNotNull null
                    index to slot
                }
                return slots.mapNotNull { (index, slot) ->
                    val publish = index in host.meloXActionIndices
                    val image = importedIcon(slot, index == host.meloXSelectedIndex, publish) ?: return@mapNotNull null
                    val names = if (publish) publishIcons else navigationIcons
                    val nativeIcons = names.mapNotNull { name ->
                        val id = slot.biliId(name)
                        if (id == View.NO_ID) null else slot.findViewById<View>(id)
                    }.filter { it.isShown && it.alpha > 0f && it.width > 0 && it.height > 0 }
                    val anchor = nativeIcons.firstOrNull() ?: return@mapNotNull null
                    // Fit the asset once to the native icon surface, then apply the
                    // user's scale to the fitted glyph itself. Do not cap it at the
                    // slot or label bounds: those caps made values above the default
                    // visually stop growing.
                    val skinView = slot.biliId("tab_svg").takeUnless { it == View.NO_ID }?.let { slot.findViewById<View>(it) }
                    val params = skinView?.layoutParams
                    val maxWidth = params?.width?.takeIf { it > 0 }?.toFloat() ?: 60f * density
                    val maxHeight = params?.height?.takeIf { it > 0 }?.toFloat() ?: 45f * density
                    val fit = minOf(maxWidth / image.width, maxHeight / image.height)
                    val width = image.width * fit * currentIconScale
                    val height = image.height * fit * currentIconScale
                    slot.getLocationInWindow(slotPosition)
                    anchor.getLocationInWindow(iconPosition)
                    val centerX = iconPosition[0] - slotPosition[0] + anchor.width / 2f
                    val centerY = iconPosition[1] - slotPosition[1] + anchor.height / 2f
                    val left = centerX - width / 2f + slotPosition[0] - sourcePosition[0]
                    val top = centerY - height / 2f + slotPosition[1] - sourcePosition[1]
                    nativeIcons.forEach { view ->
                        hidden[view] = view.alpha
                        view.alpha = 0f
                    }
                    image to RectF(left, top, left + width, top + height)
                }
            }

            private fun drawImportedIcon(canvas: Canvas, image: android.graphics.Bitmap, bounds: RectF) {
                val scale = minOf(bounds.width() / image.width, bounds.height() / image.height)
                bounds.inset((bounds.width() - image.width * scale) / 2f, (bounds.height() - image.height * scale) / 2f)
                canvas.drawBitmap(image, null, bounds, iconPaint)
            }

            override fun drawProjectedNavigationIcon(canvas: Canvas, slot: View, selected: Boolean,
                width: Float, height: Float): Boolean {
                if (artwork == null) return false
                val publish = hostLayout.meloXActionIndices.any { hostLayout.navigationSlotForAdapter(it) === slot }
                val image = importedIcon(slot, selected, publish) ?: return false
                // drawMeloXIcon already applies nativeIconScale around the
                // icon canvas; applying it here again would double-scale skins.
                enlargedBounds.set(0f, 0f, width, height)
                drawImportedIcon(canvas, image, enlargedBounds)
                return true
            }

            private fun hasVisibleIconDescendant(group: ViewGroup, iconIds: Set<Int>): Boolean {
                val pending = ArrayDeque<View>()
                for (index in 0 until group.childCount) pending.addLast(group.getChildAt(index))
                while (pending.isNotEmpty()) {
                    val child = pending.removeLast()
                    if (child.id in iconIds && child.visibility == View.VISIBLE && child.alpha > 0f &&
                        child.width > 0 && child.height > 0) return true
                    if (child is ViewGroup) {
                        for (index in 0 until child.childCount) pending.addLast(child.getChildAt(index))
                    }
                }
                return false
            }

            private fun enlargeIcons(source: ViewGroup, target: android.graphics.Bitmap) {
                val iconIds = (navigationIcons + "home_publish_icon")
                    .map { source.biliId(it) }.filter { it != View.NO_ID }.toSet()
                if (iconIds.isEmpty() || currentIconScale == 1f) return
                source.getLocationInWindow(sourcePosition)
                val canvas = Canvas(target)
                val pending = ArrayDeque<View>()
                pending.add(source)
                while (pending.isNotEmpty()) {
                    val view = pending.removeLast()
                    val isIconSurface = view !== source && view.id in iconIds &&
                        view !is android.widget.TextView &&
                        view.visibility == View.VISIBLE && view.alpha > 0f &&
                        view.width > 0 && view.height > 0 &&
                        (view !is ViewGroup || !hasVisibleIconDescendant(view, iconIds))
                    if (isIconSurface) {
                        view.getLocationInWindow(iconPosition)
                        val x = iconPosition[0] - sourcePosition[0]
                        val y = iconPosition[1] - sourcePosition[1]
                        iconBounds.set(x, y, x + view.width, y + view.height)
                        if (iconBounds.intersect(0, 0, target.width, target.height)) {
                            val w = iconBounds.width()
                            val h = iconBounds.height()
                            enlargedBounds.set(iconBounds)
                            val grow = (currentIconScale - 1f) / 2f
                            enlargedBounds.inset(-w * grow, -h * grow)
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
                            canvas.drawBitmap(scratch, scratchBounds, enlargedBounds, iconPaint)
                        }
                    }
                    if (view is ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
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
                artwork?.navigation?.let { background ->
                    skinBounds.set(0f, 0f, frame.width.toFloat(), frame.height.toFloat())
                    canvas.drawBitmap(background, null, skinBounds, skinPaint)
                    return
                }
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
                val hiddenIcons = mutableMapOf<View, Float>()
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
                    val imported = importedSnapshotIcons(source, hiddenIcons)
                    target.eraseColor(android.graphics.Color.TRANSPARENT)
                    val canvas = Canvas(target)
                    source.draw(canvas)
                    // Enlarge only captured icon pixels; labels, skin and native
                    // View transforms keep their original metrics and behavior.
                    enlargeIcons(source, target)
                    imported.forEach { (image, bounds) -> drawImportedIcon(canvas, image, bounds) }
                    if (!loggedLabels && labels.isNotEmpty()) {
                        loggedLabels = true
                        de.robv.android.xposed.XposedBridge.log("[LiquidTab][NavigationTheme] native night labels lifted=${labels.size}")
                    }
                } finally {
                    hiddenIcons.forEach { (view, alpha) -> view.alpha = alpha }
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
    override val sourceIconScale: Float get() = BilibiliLocalSkin.iconScale()
    override val sourceTextTranslationDp = 4f
    override val sourceIconTranslationDp = 0f
    override val snapIndicatorToSelectionOnRebind = true
    override val refreshHostGeometryOnRebind = true
    override fun screenReferenceHeight(rootHeight: Int?, displayHeight: Int): Int =
        maxOf(rootHeight ?: 0, displayHeight)

    const val PUBLISH_INDEX = 2
    const val SHOP_INDEX = 3
    private val navigationLabels = listOf("tab_text", "tab_comment")
    private val navigationIcons = listOf("tab_icon", "tab_image", "tab_svg", "bubble_icon", "tab_icon_cover")
    private val publishIcons = listOf("home_publish_icon") + navigationIcons
    override fun drawNavigation(canvas: Canvas, frame: AdapterNavigationFrame) =
        BilibiliRenderer.draw(canvas, frame)
    override fun hookSignals() = io.github.offlineglass.hook.adapters.bilibili.hookSignals()
    override fun installHooks(
        lpparam: de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam,
        spec: io.github.offlineglass.targets.TargetSpec,
    ) {
        runCatching { BilibiliMineThemeEntry.install(lpparam.classLoader) }
            .onFailure { de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] local theme entry unavailable: $it") }
        runCatching { BilibiliSkinExtrasHooks.install(lpparam.classLoader) }
            .onFailure { de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] local theme extras unavailable: $it") }
        runCatching { BilibiliPlaybackAdHooks.install() }
        // A changed page-specific contract must not abort common navigation hooks.
        runCatching { BilibiliTopBarHooks.install(lpparam) }
            .onFailure {
                de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] page hooks unavailable: $it")
                android.util.Log.e("LiquidTabInject", "Bilibili page hooks unavailable; navigation continues", it)
            }
    }
}
