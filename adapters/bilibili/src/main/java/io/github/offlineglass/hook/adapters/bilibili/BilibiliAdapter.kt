package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.ColorStateListDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.Composable
import java.util.WeakHashMap
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.MeloXAdapterParameters
import io.github.offlineglass.hook.adapters.TargetAdapter

/** Domestic Bilibili's app-owned bottom navigation policy and artwork. */
internal object BilibiliAdapter : TargetAdapter {
    override val key = "bilibili"
    override val meloX = MeloXAdapterParameters(showMiniPlayer = true)
    override fun hasMeloXMedia(host: GlassHostLayout) = BilibiliListenDock.hasPlayer(host)
    override val observeWindowTouches = true

    override fun onWindowTouch(host: View, event: MotionEvent) {
        if (host is GlassHostLayout) BilibiliListenDock.onWindowTouch(host, event)
    }

    @Composable
    override fun MeloXMiniPlayer(host: GlassHostLayout, compactProgress: Float) {
        BilibiliListenDock.MiniPlayer(host, compactProgress)
    }

    override val preserveMeloXNativeSlotContent = true
    override val nativeIconScale: Float get() = BilibiliLocalSkin.iconScale()
    // Project the live native row so paid/theme skins keep their artwork,
    // selected colors, animation and badges instead of our static icon paths.
    override val ownsNavigationDrawing = false
    override val ownsNavigationTap = true
    override val hideRedrawnNavigationSource = true
    override val preserveNativeSourceMetrics = true
    override val trackSourceDrawableIdentity = true
    override fun createNavigationState(context: android.content.Context, host: GlassHostLayout) =
        object : io.github.offlineglass.hook.adapters.AppNavigationState {
            private val hostLayout = host
            private var lastDark: Boolean? = null
            private var renderDark: Boolean? = null
            private var loggedLabels = false
            private val iconPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            private val clearPaint = android.graphics.Paint().apply { blendMode = android.graphics.BlendMode.CLEAR }
            private val iconBounds = android.graphics.Rect()
            private val copyBounds = android.graphics.Rect()
            private val enlargedBounds = android.graphics.RectF()
            private val sourcePosition = IntArray(2)
            private val iconPosition = IntArray(2)
            private val slotPosition = IntArray(2)
            private var slotForegroundIcons: Map<Int, List<SlotForegroundIcon>> = emptyMap()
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
            private val suppressedChrome = WeakHashMap<View, SavedViewChrome>()

            override val meloXMinimized: Boolean get() = BilibiliListenDock.isMinimized(hostLayout)
            override fun expandMeloXIfMinimized() = BilibiliListenDock.expandIfMinimized(hostLayout)

            override fun onMeloXChromeVisibilityChanged(visible: Boolean) {
                BilibiliListenDock.onChromeVisibilityChanged(hostLayout, visible)
            }

            override fun onHostFrame(host: View) {
                BilibiliLocalSkin.request(host)
                val current = BilibiliLocalSkin.artwork.takeUnless { BilibiliNativeSkinHooks.usesNavigation() }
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
                if (publish) return skin.publishIcon()
                val tab = tabForLabel(navigationLabel(slot)?.text) ?: tabForLabel(slot.contentDescription) ?: return null
                return skin.icon(tab, selected) ?: skin.icon(tab, false)
            }

            private fun prepareImportedForegroundIcons(
                source: ViewGroup,
                hidden: MutableMap<View, Float>,
            ): Map<Int, List<SlotForegroundIcon>> {
                if (artwork == null) return emptyMap()
                val density = source.resources.displayMetrics.density
                val result = mutableMapOf<Int, List<SlotForegroundIcon>>()
                for (index in host.meloXVisibleIndices) {
                    val slot = host.navigationSlotForAdapter(index) ?: continue
                    if (slot.width <= 0 || slot.height <= 0 ||
                        generateSequence(slot.parent) { it.parent }.none { it === source }) continue
                    val publish = index in host.meloXActionIndices
                    val image = importedIcon(slot, index == host.meloXSelectedIndex, publish) ?: continue
                    val names = if (publish) publishIcons else navigationIcons
                    val nativeIcons = names.mapNotNull { name ->
                        val id = slot.biliId(name)
                        if (id == View.NO_ID) null else slot.findViewById<View>(id)
                    }.filter { it.isShown && it.alpha > 0f && it.width > 0 && it.height > 0 }
                    val anchor = nativeIcons.firstOrNull() ?: continue
                    // Fit the asset once to the native icon surface, then draw
                    // unclipped at user scale in drawMeloXNativeSlotForeground so
                    // values above default keep growing without edge slicing.
                    val skinView = slot.biliId("tab_svg").takeUnless { it == View.NO_ID }?.let { slot.findViewById<View>(it) }
                    val params = skinView?.layoutParams
                    val maxWidth = params?.width?.takeIf { it > 0 }?.toFloat() ?: 60f * density
                    val maxHeight = params?.height?.takeIf { it > 0 }?.toFloat() ?: 45f * density
                    val fit = minOf(maxWidth / image.width, maxHeight / image.height)
                    slot.getLocationInWindow(slotPosition)
                    anchor.getLocationInWindow(iconPosition)
                    val centerXInSlot = iconPosition[0] - slotPosition[0] + anchor.width / 2f
                    val centerYInSlot = iconPosition[1] - slotPosition[1] + anchor.height / 2f
                    nativeIcons.forEach { view ->
                        hidden[view] = view.alpha
                        view.alpha = 0f
                    }
                    result[index] = listOf(
                        SlotForegroundIcon(
                            bitmap = image,
                            centerXInSlot = centerXInSlot,
                            centerYInSlot = centerYInSlot,
                            baseWidthInSlot = image.width * fit,
                            baseHeightInSlot = image.height * fit,
                        ),
                    )
                }
                return result
            }

            override fun drawMeloXNativeSlotForeground(
                canvas: Canvas,
                source: ViewGroup,
                slot: View,
                index: Int,
                selected: Boolean,
                targetWidth: Float,
                targetHeight: Float,
                slotOffsetX: Float,
                slotOffsetY: Float,
                slotScale: Float,
            ) {
                val icons = slotForegroundIcons[index] ?: return
                for (icon in icons) {
                    val drawW = icon.baseWidthInSlot * currentIconScale * slotScale
                    val drawH = icon.baseHeightInSlot * currentIconScale * slotScale
                    val fitted = BilibiliSkinIcons.positionEnlargedBounds(
                        desiredWidth = drawW,
                        desiredHeight = drawH,
                        centerX = slotOffsetX + icon.centerXInSlot * slotScale,
                        centerY = slotOffsetY + icon.centerYInSlot * slotScale,
                        targetWidth = targetWidth,
                        targetHeight = targetHeight,
                    )
                    enlargedBounds.set(fitted.left, fitted.top, fitted.right, fitted.bottom)
                    drawImportedIcon(canvas, icon.bitmap, enlargedBounds)
                }
            }

            private fun drawImportedIcon(canvas: Canvas, image: android.graphics.Bitmap, bounds: RectF) {
                val scale = minOf(bounds.width() / image.width, bounds.height() / image.height)
                bounds.inset((bounds.width() - image.width * scale) / 2f, (bounds.height() - image.height * scale) / 2f)
                canvas.drawBitmap(image, null, bounds, iconPaint)
            }

            override fun drawProjectedNavigationIcon(canvas: Canvas, slot: View, selected: Boolean,
                width: Float, height: Float): Boolean {
                val publish = hostLayout.meloXActionIndices.any { hostLayout.navigationSlotForAdapter(it) === slot } ||
                    isPublishSlotView(slot)
                val image = if (artwork != null) importedIcon(slot, selected, publish) else null
                if (image != null) {
                    // drawMeloXIcon already applies nativeIconScale around the
                    // icon canvas; applying it here again would double-scale skins.
                    enlargedBounds.set(0f, 0f, width, height)
                    drawImportedIcon(canvas, image, enlargedBounds)
                    return true
                }
                if (publish) return false
                val iconView = navigationIcons.asSequence().mapNotNull { name ->
                    val id = slot.biliId(name)
                    if (id == View.NO_ID) null else slot.findViewById<View>(id)
                }.firstOrNull { view ->
                    view.isShown && view.width > 0 && view.height > 0 &&
                        !(view is ImageView && (view.drawable == null || isFlatSolidDrawable(view.drawable)))
                } ?: return false
                val tempChrome = mutableMapOf<View, SavedViewChrome>()
                clearChromeIfNeeded(iconView, temporary = tempChrome)
                val scale = minOf(width / iconView.width, height / iconView.height)
                val saved = canvas.save()
                try {
                    canvas.translate((width - iconView.width * scale) / 2f, (height - iconView.height * scale) / 2f)
                    canvas.scale(scale, scale)
                    iconView.draw(canvas)
                } finally {
                    canvas.restoreToCount(saved)
                    restoreChrome(tempChrome)
                }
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

            private fun extractNativeForegroundIcons(
                source: ViewGroup,
                target: android.graphics.Bitmap,
                imported: MutableMap<Int, List<SlotForegroundIcon>>,
            ) {
                val iconIds = (navigationIcons + "home_publish_icon")
                    .map { source.biliId(it) }.filter { it != View.NO_ID }.toSet()
                if (iconIds.isEmpty() || currentIconScale == 1f) return
                source.getLocationInWindow(sourcePosition)
                val canvas = Canvas(target)
                for (index in host.meloXVisibleIndices) {
                    if (index in imported) continue
                    val slot = host.navigationSlotForAdapter(index) ?: continue
                    if (slot.width <= 0 || slot.height <= 0 ||
                        generateSequence(slot.parent) { it.parent }.none { it === source }) continue
                    slot.getLocationInWindow(slotPosition)
                    val slotLeftInSource = (slotPosition[0] - sourcePosition[0]).toFloat()
                    val slotTopInSource = (slotPosition[1] - sourcePosition[1]).toFloat()
                    val extracted = mutableListOf<SlotForegroundIcon>()
                    val pending = ArrayDeque<View>()
                    pending.add(slot)
                    while (pending.isNotEmpty()) {
                        val view = pending.removeLast()
                        val isIconSurface = view !== slot && view.id in iconIds &&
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
                                val iconBitmap = android.graphics.Bitmap.createBitmap(
                                    w,
                                    h,
                                    android.graphics.Bitmap.Config.ARGB_8888,
                                )
                                copyBounds.set(0, 0, w, h)
                                Canvas(iconBitmap).drawBitmap(target, iconBounds, copyBounds, iconPaint)
                                canvas.drawRect(iconBounds, clearPaint)
                                extracted += SlotForegroundIcon(
                                    bitmap = iconBitmap,
                                    centerXInSlot = iconBounds.centerX() - slotLeftInSource,
                                    centerYInSlot = iconBounds.centerY() - slotTopInSource,
                                    baseWidthInSlot = w.toFloat(),
                                    baseHeightInSlot = h.toFloat(),
                                )
                            }
                        }
                        if (view is ViewGroup) {
                            for (childIndex in 0 until view.childCount) pending.add(view.getChildAt(childIndex))
                        }
                    }
                    if (extracted.isNotEmpty()) {
                        imported[index] = extracted
                    }
                }
            }

            override fun suppressNativeChrome(source: ViewGroup?) {
                if (source == null) return
                sanitizeNavigationViews(source, temporaryChrome = null, hiddenDecorations = null)
            }

            override fun onHostDetached() {
                restoreChrome(suppressedChrome)
                suppressedChrome.clear()
            }

            override fun dispose() {
                restoreChrome(suppressedChrome)
                suppressedChrome.clear()
                slotForegroundIcons = emptyMap()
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

            private fun resourceEntryName(view: View): String? =
                if (view.id == View.NO_ID) null else runCatching {
                    view.resources.getResourceEntryName(view.id)
                }.getOrNull()

            private fun isFlatSolidDrawable(drawable: Drawable?, depth: Int = 0): Boolean {
                if (drawable == null || depth > 4) return false
                return when (drawable) {
                    is ColorDrawable, is ColorStateListDrawable -> true
                    is GradientDrawable -> {
                        val corners = runCatching { drawable.cornerRadii }.getOrNull()
                        drawable.shape == GradientDrawable.RECTANGLE &&
                            drawable.colors == null &&
                            drawable.cornerRadius <= 0f &&
                            corners?.all { it <= 0f } != false
                    }
                    is DrawableWrapper -> isFlatSolidDrawable(drawable.drawable, depth + 1)
                    is StateListDrawable, is DrawableContainer -> {
                        val current = drawable.current
                        current !== drawable && isFlatSolidDrawable(current, depth + 1)
                    }
                    is LayerDrawable -> drawable.numberOfLayers > 0 &&
                        (0 until drawable.numberOfLayers).all { isFlatSolidDrawable(drawable.getDrawable(it), depth + 1) }
                    else -> false
                }
            }

            private fun isFlatSolidStrip(strip: View): Boolean {
                val bg = strip.background
                val fg = strip.foreground
                return if (strip is ImageView) {
                    val drawable = strip.drawable
                    (drawable == null || isFlatSolidDrawable(drawable)) &&
                        (bg == null || isFlatSolidDrawable(bg)) &&
                        (fg == null || isFlatSolidDrawable(fg))
                } else {
                    (bg != null || fg != null) &&
                        (bg == null || isFlatSolidDrawable(bg)) &&
                        (fg == null || isFlatSolidDrawable(fg))
                }
            }

            private fun isPublishSlotView(view: View): Boolean {
                if (BilibiliNavigationBackdrop.isPublishIdentity(view.javaClass.name, resourceEntryName(view))) {
                    return true
                }
                val iconId = view.biliId(BilibiliNavigationBackdrop.PUBLISH_ICON_NAME)
                return iconId != View.NO_ID && view.findViewById<View>(iconId) != null
            }

            private fun findPublishSlot(source: ViewGroup?): View? {
                val root = source ?: return null
                val stack = ArrayDeque<View>()
                stack.addLast(root)
                while (stack.isNotEmpty()) {
                    val view = stack.removeLast()
                    if (view !== root && BilibiliNavigationBackdrop.isPublishIdentity(
                            view.javaClass.name, resourceEntryName(view))) {
                        return view
                    }
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) {
                            val child = view.getChildAt(index)
                            if (child !== hostLayout) stack.addLast(child)
                        }
                    }
                }
                return null
            }

            override fun setNativeBarTouchable(view: View?, touchable: Boolean): Boolean = true

            override fun refreshNavigationSource(host: View): Boolean {
                if (host !== hostLayout) return false
                val current = hostLayout.navigationSource
                if (current != null && current.isAttachedToWindow && current.isShown &&
                    current.width > 0 && current.height > 0) {
                    return false
                }
                val root = hostLayout.rootView ?: return false
                val replacement = findTabHost(root, hostLayout) ?: return false
                if (replacement === current && current.isAttachedToWindow) return false
                hostLayout.rebindNavigationSource(replacement, emptyList(), hostLayout.meloXConfig)
                de.robv.android.xposed.XposedBridge.log(
                    "[LiquidTab][Bilibili] rebound navigation source=${replacement.javaClass.name}",
                )
                return true
            }

            private fun findTabHost(root: View, excluded: View): ViewGroup? {
                val stack = ArrayDeque<Pair<View, Int>>()
                stack.addLast(root to 0)
                while (stack.isNotEmpty()) {
                    val (view, depth) = stack.removeLast()
                    if (view === excluded) continue
                    if (view is ViewGroup && view !== root && view.isAttachedToWindow &&
                        view.isShown && view.width > 0 && view.height > 0 &&
                        BilibiliNavigationBackdrop.isTabHostIdentity(view.javaClass.name, resourceEntryName(view)) &&
                        hasLaidOutSlots(view)) {
                        return view
                    }
                    if (view is ViewGroup && depth < 14) {
                        for (index in view.childCount - 1 downTo 0) {
                            stack.addLast(view.getChildAt(index) to (depth + 1))
                        }
                    }
                }
                return null
            }

            private fun hasLaidOutSlots(root: ViewGroup): Boolean {
                val stack = ArrayDeque<Pair<ViewGroup, Int>>()
                stack.addLast(root to 0)
                while (stack.isNotEmpty()) {
                    val (group, depth) = stack.removeLast()
                    if (group.childCount in 3..6) {
                        var laidOut = 0
                        for (index in 0 until group.childCount) {
                            val child = group.getChildAt(index)
                            if (child.width > 0 && child.height > 0) laidOut++
                        }
                        if (laidOut >= 2) return true
                    }
                    if (depth < 6) {
                        for (index in 0 until group.childCount) {
                            (group.getChildAt(index) as? ViewGroup)?.let { stack.addLast(it to (depth + 1)) }
                        }
                    }
                }
                return false
            }

            private fun clickViewOrDescendant(root: View): Boolean {
                if (root.performClick()) return true
                val hiddenClickable = ArrayList<View>()
                val stack = ArrayDeque<Pair<View, Int>>()
                stack.addLast(root to 0)
                while (stack.isNotEmpty()) {
                    val (view, depth) = stack.removeLast()
                    if (view !== root && view.isClickable) {
                        if (view.isShown) {
                            if (view.performClick()) return true
                        } else {
                            hiddenClickable.add(view)
                        }
                    }
                    if (view is ViewGroup && depth < 5) {
                        for (childIndex in 0 until view.childCount) {
                            stack.addLast(view.getChildAt(childIndex) to (depth + 1))
                        }
                    }
                }
                return hiddenClickable.any { it.performClick() }
            }

            private fun dispatchTouchAtCoordinates(targetView: View, x: Float, y: Float): Boolean {
                val downTime = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
                    setSource(InputDevice.SOURCE_TOUCHSCREEN)
                }
                val up = MotionEvent.obtain(downTime, downTime + 32L, MotionEvent.ACTION_UP, x, y, 0).apply {
                    setSource(InputDevice.SOURCE_TOUCHSCREEN)
                }
                return try {
                    val downHandled = targetView.dispatchTouchEvent(down)
                    val upHandled = targetView.dispatchTouchEvent(up)
                    downHandled || upHandled
                } finally {
                    down.recycle()
                    up.recycle()
                }
            }

            private fun dispatchSyntheticTap(source: ViewGroup?, slot: View, target: View): Boolean {
                val dispatcher = source?.takeIf { it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0 }
                    ?: (slot as? ViewGroup)?.takeIf { it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0 }
                    ?: source?.takeIf { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
                    ?: (slot as? ViewGroup)?.takeIf { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
                if (dispatcher != null && target.width > 0 && target.height > 0) {
                    val dispatcherOrigin = IntArray(2).also(dispatcher::getLocationInWindow)
                    val targetOrigin = IntArray(2).also(target::getLocationInWindow)
                    val x = (targetOrigin[0] - dispatcherOrigin[0] + target.width / 2f)
                        .coerceIn(1f, (dispatcher.width - 1).coerceAtLeast(1).toFloat())
                    val y = (targetOrigin[1] - dispatcherOrigin[1] + target.height / 2f)
                        .coerceIn(1f, (dispatcher.height - 1).coerceAtLeast(1).toFloat())
                    if (dispatchTouchAtCoordinates(dispatcher, x, y)) return true
                }
                if (target.isAttachedToWindow && target.width > 0 && target.height > 0 &&
                    dispatchTouchAtCoordinates(target, target.width / 2f, target.height / 2f)) {
                    return true
                }
                return target !== slot && slot.isAttachedToWindow && slot.width > 0 && slot.height > 0 &&
                    dispatchTouchAtCoordinates(slot, slot.width / 2f, slot.height / 2f)
            }

            override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
                val initialRoot = source ?: hostLayout.navigationSource
                if (initialRoot == null || !initialRoot.isAttachedToWindow || !initialRoot.isShown) {
                    refreshNavigationSource(hostLayout)
                }
                val root = hostLayout.navigationSource ?: initialRoot
                val isPublish = index in hostLayout.meloXActionIndices || index == PUBLISH_INDEX
                val slot = if (isPublish) {
                    hostLayout.navigationSlotForAdapter(index)?.takeIf(::isPublishSlotView)
                        ?: findPublishSlot(root)
                        ?: hostLayout.navigationSlotForAdapter(index)
                } else {
                    hostLayout.navigationSlotForAdapter(index)
                }
                if (slot == null) {
                    de.robv.android.xposed.XposedBridge.log(
                        "[LiquidTab][Bilibili] performTap miss slot=null index=$index rootAttached=${root?.isAttachedToWindow} rootShown=${root?.isShown}",
                    )
                    return false
                }
                if (isPublish || isPublishSlotView(slot)) {
                    val iconId = slot.biliId(BilibiliNavigationBackdrop.PUBLISH_ICON_NAME)
                    val target = (if (iconId != View.NO_ID) slot.findViewById<View>(iconId) else null)
                        ?.takeIf { it.width > 0 && it.height > 0 } ?: slot
                    if (dispatchSyntheticTap(root, slot, target)) return true
                    if (target !== slot && target.isClickable && target.performClick()) return true
                    if (clickViewOrDescendant(slot)) return true
                } else {
                    if (clickViewOrDescendant(slot)) return true
                    if (dispatchSyntheticTap(root, slot, slot)) return true
                }
                de.robv.android.xposed.XposedBridge.log(
                    "[LiquidTab][Bilibili] performTap rejected index=$index publish=$isPublish slot=${slot.javaClass.name} shown=${slot.isShown} attached=${slot.isAttachedToWindow}",
                )
                return false
            }

            private fun clearChromeIfNeeded(
                view: View,
                temporary: MutableMap<View, SavedViewChrome>?,
            ) {
                val bg = view.background
                val fg = view.foreground
                val tint = view.backgroundTintList
                if (bg == null && fg == null && tint == null) return
                if (temporary != null) {
                    temporary.putIfAbsent(view, SavedViewChrome(bg, fg, tint))
                } else {
                    val existing = suppressedChrome[view]
                    suppressedChrome[view] = SavedViewChrome(
                        background = bg ?: existing?.background,
                        foreground = fg ?: existing?.foreground,
                        backgroundTint = tint ?: existing?.backgroundTint,
                    )
                }
                if (bg != null) view.background = null
                if (fg != null) view.foreground = null
                if (tint != null) view.backgroundTintList = null
            }

            private fun restoreChrome(saved: Map<View, SavedViewChrome>) {
                saved.forEach { (view, chrome) ->
                    if (view.background == null && chrome.background != null) view.background = chrome.background
                    if (view.foreground == null && chrome.foreground != null) view.foreground = chrome.foreground
                    if (view.backgroundTintList == null && chrome.backgroundTint != null) {
                        view.backgroundTintList = chrome.backgroundTint
                    }
                }
            }

            private fun sanitizeNavigationViews(
                source: ViewGroup,
                temporaryChrome: MutableMap<View, SavedViewChrome>?,
                hiddenDecorations: MutableMap<View, Float>?,
            ) {
                val density = source.resources.displayMetrics.density
                val slotFlags = mutableMapOf<View, Boolean>()
                for (index in hostLayout.meloXVisibleIndices) {
                    val slot = hostLayout.navigationSlotForAdapter(index) ?: continue
                    val publish = index in hostLayout.meloXActionIndices || index == PUBLISH_INDEX ||
                        isPublishSlotView(slot)
                    slotFlags[slot] = publish
                }
                val stack = ArrayDeque<Triple<View, View?, Boolean>>()
                stack.addLast(Triple(source, null, false))
                while (stack.isNotEmpty()) {
                    val (view, enclosingSlot, enclosingPublish) = stack.removeLast()
                    if (view === hostLayout) continue
                    val isSlot = view in slotFlags
                    val currentSlot = if (isSlot) view else enclosingSlot
                    val isPublish = enclosingPublish || slotFlags[view] == true ||
                        (view !== source && BilibiliNavigationBackdrop.isPublishIdentity(
                            view.javaClass.name, resourceEntryName(view)))
                    val flatSolid = (view as? ImageView)?.drawable?.let(::isFlatSolidDrawable) == true
                    when (BilibiliNavigationBackdrop.classifyView(
                        isSourceRoot = view === source,
                        isSlot = isSlot,
                        isPublishSlot = isPublish,
                        isContainer = view is ViewGroup,
                        isTextView = view is TextView,
                        isImageView = view is ImageView,
                        hasFlatSolidDrawable = flatSolid,
                        resourceName = resourceEntryName(view),
                        className = view.javaClass.name,
                        widthPx = view.width,
                        heightPx = view.height,
                        slotWidthPx = currentSlot?.width ?: 0,
                        slotHeightPx = currentSlot?.height ?: 0,
                        density = density,
                    )) {
                        BilibiliNavigationBackdrop.Action.HIDE_VIEW -> {
                            if (hiddenDecorations != null && view.alpha > 0f) {
                                hiddenDecorations.putIfAbsent(view, view.alpha)
                                view.alpha = 0f
                            }
                            clearChromeIfNeeded(view, temporary = temporaryChrome)
                        }
                        BilibiliNavigationBackdrop.Action.STRIP_CHROME ->
                            clearChromeIfNeeded(view, temporary = temporaryChrome)
                        BilibiliNavigationBackdrop.Action.KEEP -> Unit
                    }
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) {
                            stack.addLast(Triple(view.getChildAt(index), currentSlot, isPublish))
                        }
                    }
                }
            }

            private fun skinStrip(source: android.view.ViewGroup?): View? {
                val root = source ?: return null
                val queue = ArrayDeque<Pair<View, Int>>()
                queue.addLast(root to 0)
                while (queue.isNotEmpty()) {
                    val (view, depth) = queue.removeFirst()
                    if (view !== root && resourceEntryName(view) == BilibiliNavigationBackdrop.SKIN_STRIP_NAME) {
                        return view
                    }
                    if (view is ViewGroup && depth < 4) {
                        for (index in 0 until view.childCount) {
                            val child = view.getChildAt(index)
                            if (child !== hostLayout) queue.addLast(child to (depth + 1))
                        }
                    }
                }
                return null
            }

            override fun drawNavigationBackground(canvas: Canvas, frame: AdapterNavigationFrame, source: android.view.ViewGroup?) {
                renderDark = frame.darkGlass
                artwork?.navigation?.let { background ->
                    skinBounds.set(0f, 0f, frame.width.toFloat(), frame.height.toFloat())
                    canvas.drawBitmap(background, null, skinBounds, skinPaint)
                    return
                }
                val strip = skinStrip(source) ?: return
                if (strip.width <= 0 || strip.height <= 0 || strip.visibility != android.view.View.VISIBLE ||
                    isFlatSolidStrip(strip)) return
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
                // Capture artwork only; the panel-sized skin and solid-skin surfaces are excluded.
                val sourceAlpha = source.alpha
                val labels = mutableListOf<Pair<android.widget.TextView, android.content.res.ColorStateList>>()
                val hiddenViews = mutableMapOf<View, Float>()
                val tempChrome = mutableMapOf<View, SavedViewChrome>()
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
                    source.alpha = 1f
                    sanitizeNavigationViews(source, tempChrome, hiddenViews)
                    val foregroundIcons = prepareImportedForegroundIcons(source, hiddenViews).toMutableMap()
                    target.eraseColor(android.graphics.Color.TRANSPARENT)
                    val canvas = Canvas(target)
                    source.draw(canvas)
                    // Extract unscaled native icons from the label snapshot so
                    // drawMeloXNativeSlotForeground can scale them freely above
                    // default without snapshot or slot clipping.
                    extractNativeForegroundIcons(source, target, foregroundIcons)
                    slotForegroundIcons = foregroundIcons
                    if (!loggedLabels && labels.isNotEmpty()) {
                        loggedLabels = true
                        de.robv.android.xposed.XposedBridge.log("[LiquidTab][NavigationTheme] native night labels lifted=${labels.size}")
                    }
                } finally {
                    hiddenViews.forEach { (view, alpha) -> view.alpha = alpha }
                    restoreChrome(tempChrome)
                    labels.forEach { (view, colors) -> view.setTextColor(colors) }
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
    private data class SlotForegroundIcon(
        val bitmap: android.graphics.Bitmap,
        val centerXInSlot: Float,
        val centerYInSlot: Float,
        val baseWidthInSlot: Float,
        val baseHeightInSlot: Float,
    )
    private data class SavedViewChrome(
        val background: Drawable?,
        val foreground: Drawable?,
        val backgroundTint: ColorStateList?,
    )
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
        runCatching { BilibiliListenDock.install() }
            .onFailure { de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] listen dock unavailable: $it") }
        // A changed page-specific contract must not abort common navigation hooks.
        runCatching { BilibiliTopBarHooks.install(lpparam) }
            .onFailure {
                de.robv.android.xposed.XposedBridge.log("[LiquidTab][Bilibili] page hooks unavailable: $it")
                android.util.Log.e("LiquidTabInject", "Bilibili page hooks unavailable; navigation continues", it)
            }
    }
}
