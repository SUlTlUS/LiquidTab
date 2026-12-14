package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.rendering.NativeGlassFusion
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import kotlin.math.abs
import kotlin.math.roundToInt

/** Paint the native controls in place. Their layout, semantics and touch routing stay in the host. */
internal class BilibiliSegmentedTopBar(private val row: View, private val categories: Boolean) :
    Drawable(), Drawable.Callback, BilibiliInkRecorder {
    internal data class KeywordRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

    internal data class SearchKeyword(
        val text: String,
        val clipOut: KeywordRect,
        val drawLeft: Float,
        val drawRight: Float,
        val centerY: Float,
        val textSizePx: Float? = null,
    )

    private data class RawKeyword(
        val text: String,
        val bounds: Rect,
        val iconRight: Int? = null,
        val trailingLeft: Int? = null,
        val textSizePx: Float? = null,
    )

    private data class Control(
        val id: Int, val bounds: Rect, val search: Boolean, val native: View? = null,
        val label: Boolean = false, val selected: Boolean = false,
        val actionable: Boolean = true, val ink: Rect = bounds, val anchor: Rect = bounds,
        val avatar: Rect? = null, val foregroundDx: Int = 0,
        val keyword: SearchKeyword? = null, val rawKeyword: RawKeyword? = null,
    ) {
        fun hasSelfDrawnKeyword(): Boolean = keyword != null
    }
    private data class Part(val control: Control, val surface: BilibiliTopBarGlass)
    private data class SemanticsResult(
        val action: Boolean,
        val search: Boolean,
        val avatar: Rect? = null,
        val keywordText: String? = null,
        val keywordBounds: Rect? = null,
        val leftIcon: Rect? = null,
        val rightIcon: Rect? = null,
    )
    private val parts = mutableListOf<Part>()
    private var surfaceList: List<BilibiliTopBarGlass> = emptyList()
    private val origin = IntArray(2)
    private val position = IntArray(2)
    private val matrix = Matrix()
    private val backgroundOrigin = FloatArray(2)
    private val fields = mutableMapOf<Pair<Class<*>, String>, Field>()
    private val fusion = NativeGlassFusion(row, allowColorBackdrop = true) {
        parts.mapNotNull { it.surface.fusionBody() }
    }
    private var foreground: RenderNode? = null
    private var recordingForeground = false
    private val capsuleClip = Path()
    private val capsuleRect = RectF()
    private var capsuleClipDirty = true
    private val keywordClipRect = Rect()
    private val keywordPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.DEFAULT
    }
    private var cachedKeywordText: String? = null
    private var cachedKeywordWidth = -1f
    private var cachedKeywordTextSize = -1f
    private var cachedKeywordEllipsized: CharSequence = ""
    private var cachedKeywordBaselineOffset = 0f
    private var lastDark = false
    private var legacyKeywordView: WeakReference<TextView>? = null
    private var legacyKeywordText: String? = null
    private var searchBackground: Pair<View, Drawable>? = null
    private var lastScan = -250L
    private var nativeCategorySearch: View? = null
    private val nativeSearchIds by lazy {
        categorySearchIds.map { row.resources.getIdentifier(it, "id", row.context.packageName) }.filter { it != 0 }
    }
    private var measuredWidth = 0
    private var measuredHeight = 0
    private var lastLeadingWindowX: Int? = null

    fun update(
        config: GlassConfig, dark: Boolean, backdrop: View?, trackCategoryMotion: Boolean,
        recording: RenderNode?, leadingWindowX: Int?,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val darkChanged = lastDark != dark
        lastDark = dark
        val nativeCategory = if (categories) {
            (nativeCategorySearch?.takeIf { it.isAttachedToWindow }
                ?: nativeSearchIds.firstNotNullOfOrNull { row.findViewById<View>(it) })
                .also { nativeCategorySearch = it }
        } else null
        val liveLegacyText = if (!categories) {
            val tv = legacyKeywordView?.get()
            if (tv != null && !tv.isShown) {
                lastScan = -250L
                null
            } else {
                tv?.let(::textViewLabel)
            }
        } else null
        if (liveLegacyText != null && liveLegacyText != legacyKeywordText) {
            lastScan = -250L
        }
        val scanInterval = if (categories && trackCategoryMotion) 0L else 250L
        val needsCategoryScan = nativeCategory != null &&
            (trackCategoryMotion || parts.none { it.control.native === nativeCategory })
        if (needsCategoryScan || now - lastScan >= scanInterval ||
            measuredWidth != row.width || measuredHeight != row.height || lastLeadingWindowX != leadingWindowX) {
            measuredWidth = row.width
            measuredHeight = row.height
            lastLeadingWindowX = leadingWindowX
            lastScan = now
            val controls = runCatching { discover(nativeCategory) }.getOrDefault(emptyList())
            if (parts.map { it.control } != controls) {
                val previous = parts.associateBy { it.control.id }
                parts.clear()
                controls.forEach { control ->
                    val surface = previous[control.id]?.surface ?: BilibiliTopBarGlass(row).apply {
                        callback = this@BilibiliSegmentedTopBar
                        canvasContentMotion = true
                        useOriginalSketchMotion = true
                        fusionCapsule = true
                    }
                    surface.bounds = control.bounds
                    parts += Part(control, surface)
                }
                surfaceList = parts.map { it.surface }
                capsuleClipDirty = true
                val live = parts.mapTo(HashSet()) { it.control.id }
                previous.filterKeys { it !in live }.values.forEach { release(it.surface) }
                invalidateSelf()
                row.invalidate()
            }
        } else if (darkChanged && parts.any { it.control.hasSelfDrawnKeyword() }) {
            row.invalidate()
        }
        val nativeSearch = parts.firstOrNull { it.control.search && it.control.actionable }?.control?.native
        searchBackground?.takeIf { it.first !== nativeSearch }?.let { restoreSearchBackground() }
        nativeSearch?.background?.let {
            searchBackground = nativeSearch to it
            nativeSearch.background = null
        }
        val base = if (dark) 0xff17181a.toInt() else Color.WHITE
        for ((_, surface) in parts) {
            surface.backdropBaseColor = base
            surface.update(config, dark, backdrop, recording)
        }
        fusion.update(config, dark, backdrop, base, recording)
        if (backdrop?.isDirty == true && parts.isNotEmpty()) invalidateSelf()
        return parts.isNotEmpty()
    }

    fun suppressSearchBackground(scope: Any, width: Float, height: Float): Boolean {
        val search = parts.firstOrNull { it.control.search && it.control.native == null }?.control ?: return false
        val density = row.resources.displayMetrics.density
        // Compare with the native slot, which can be shorter than our glass.
        val slot = search.anchor
        if (width < slot.width() - 16f * density || width > slot.width() + 8f * density ||
            height < 16f * density || height > slot.height() + 8f * density) return false
        if (!categories) return true
        // Compact category pills can share the search button's size.
        return runCatching {
            val (owner, field) = BilibiliCanvasAccess.resolve(scope)
            val canvas = field.get(owner) as Canvas
            @Suppress("DEPRECATION")
            canvas.getMatrix(matrix)
            backgroundOrigin.fill(0f)
            matrix.mapPoints(backgroundOrigin)
            abs(backgroundOrigin[0] + width / 2f - slot.exactCenterX()) <= 6f * density &&
                abs(backgroundOrigin[1] + height / 2f - slot.exactCenterY()) <= 6f * density
        }.getOrDefault(false)
    }

    override fun refreshBackdrop() = invalidateSelf()
    fun refreshGeometry() { lastScan = -250L }

    /**
     * Union of every split capsule in row coordinates, for the row's outline
     * clip. A ViewOutlineProvider can describe only ONE rounded rect, so
     * clipping to the category capsule alone cuts the native search button
     * off the right edge: it reappears only while a press starts the
     * foreground replay, which clips to the exact capsule union in
     * [finishForeground]. Keep the outline wide enough for both capsules.
     */
    fun contentClipBounds(): Rect? {
        val merged = Rect()
        var found = false
        for ((control, _) in parts) {
            val bounds = control.bounds
            if (bounds.width() <= 0 || bounds.height() <= 0) continue
            if (found) merged.union(bounds)
            else { merged.set(bounds); found = true }
        }
        return merged.takeIf { found }
    }

    override fun beginForeground(canvas: Canvas): Canvas? {
        if (recordingForeground || !canvas.isHardwareAccelerated ||
            parts.none { it.surface.motionActive || it.control.foregroundDx != 0 || it.control.hasSelfDrawnKeyword() } ||
            row.width <= 0 || row.height <= 0) return null
        val node = foreground ?: RenderNode("LiquidTabBilibiliTopBarInk").also { foreground = it }
        node.setPosition(0, 0, row.width, row.height)
        return node.beginRecording(row.width, row.height).also {
            recordingForeground = true
            it.translate(-row.scrollX.toFloat(), -row.scrollY.toFloat())
        }
    }

    override fun finishForeground(canvas: Canvas, draw: Boolean) {
        val node = requireNotNull(foreground)
        recordingForeground = false
        node.endRecording()
        if (!draw) return
        val save = canvas.save()
        try {
            canvas.translate(row.scrollX.toFloat(), row.scrollY.toFloat())
            // Moving ink is replayed from a separate RenderNode. The row's
            // ViewOutlineProvider clip is not re-applied to that replay while
            // the tab strip scrolls, so the labels get a straight rectangular
            // cut and only snap back to the pill's arc after the fling stops.
            // Clip the replay itself to the union of the capsule outlines.
            if (capsuleClipDirty) {
                capsuleClipDirty = false
                capsuleClip.rewind()
                for ((control, _) in parts) {
                    val bounds = control.bounds
                    if (bounds.width() <= 0 || bounds.height() <= 0) continue
                    capsuleRect.set(bounds)
                    capsuleClip.addRoundRect(
                        capsuleRect, bounds.height() / 2f, bounds.height() / 2f, Path.Direction.CW,
                    )
                }
            }
            if (!capsuleClip.isEmpty) canvas.clipPath(capsuleClip)
            val stationary = canvas.save()
            for ((control, surface) in parts) {
                if (surface.motionActive || control.foregroundDx != 0) {
                    canvas.clipOutRect(control.ink)
                } else {
                    control.keyword?.clipOut?.let { clipOut ->
                        keywordClipRect.set(clipOut.left, clipOut.top, clipOut.right, clipOut.bottom)
                        canvas.clipOutRect(keywordClipRect)
                    }
                }
            }
            canvas.drawRenderNode(node)
            canvas.restoreToCount(stationary)
            for ((control, surface) in parts) {
                if (surface.motionActive || control.foregroundDx != 0) continue
                control.keyword?.let { drawSearchKeyword(canvas, it) }
            }
            for ((control, surface) in parts) {
                if (surface.motionActive || control.foregroundDx != 0) surface.drawContent(canvas) {
                    // The avatar must leave its native slot to align with the glass button.
                    // Move its source clip with it while the outer capsule still clips the replay.
                    val inkDx = if (control.avatar != null) control.foregroundDx else 0
                    val ink = control.ink
                    canvas.clipRect(ink.left + inkDx, ink.top, ink.right + inkDx, ink.bottom)
                    canvas.translate(control.foregroundDx.toFloat(), 0f)
                    val keyword = control.keyword
                    if (keyword != null) {
                        val textSave = canvas.save()
                        keywordClipRect.set(keyword.clipOut.left, keyword.clipOut.top, keyword.clipOut.right, keyword.clipOut.bottom)
                        canvas.clipOutRect(keywordClipRect)
                        canvas.drawRenderNode(node)
                        canvas.restoreToCount(textSave)
                        drawSearchKeyword(canvas, keyword)
                    } else {
                        canvas.drawRenderNode(node)
                    }
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawSearchKeyword(canvas: Canvas, keyword: SearchKeyword) {
        val liveText = if (!categories) {
            legacyKeywordView?.get()?.takeIf { it.isShown }?.let(::textViewLabel) ?: keyword.text
        } else keyword.text
        val textSize = keyword.textSizePx
            ?: BilibiliTopBarContrast.homeKeywordTextSize(row)
            ?: TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, row.resources.displayMetrics)
        val availableWidth = (keyword.drawRight - keyword.drawLeft).coerceAtLeast(1f)
        keywordPaint.color = if (lastDark) BilibiliVisualPolicy.DARK_FOREGROUND else BilibiliVisualPolicy.LIGHT_FOREGROUND
        keywordPaint.textSize = textSize
        if (cachedKeywordText != liveText || cachedKeywordWidth != availableWidth || cachedKeywordTextSize != textSize) {
            cachedKeywordText = liveText
            cachedKeywordWidth = availableWidth
            cachedKeywordTextSize = textSize
            cachedKeywordEllipsized = TextUtils.ellipsize(liveText, keywordPaint, availableWidth, TextUtils.TruncateAt.END)
            val metrics = keywordPaint.fontMetrics
            cachedKeywordBaselineOffset = -(metrics.ascent + metrics.descent) / 2f
        }
        canvas.drawText(
            cachedKeywordEllipsized, 0, cachedKeywordEllipsized.length,
            keyword.drawLeft, keyword.centerY + cachedKeywordBaselineOffset, keywordPaint,
        )
    }

    private fun discover(nativeCategory: View?): List<Control> {
        if (row.width <= 0 || row.height <= 0 || !row.isShown) return emptyList()
        row.getLocationInWindow(origin)
        val density = row.resources.displayMetrics.density
        if (nativeCategory != null) {
            val search = nativeCategory.takeIf { it.isShown && it.width > 0 && it.height > 0 }
                ?.let { Control(System.identityHashCode(it), boundsInRow(it), true, it, actionable = it.isClickable) }
            return categoryControls(search, density)
        }
        val controls = mutableListOf<Control>()
        collectViews(row, controls)
        if (categories) return categoryControls(findCategorySearch(controls, density), density)
        val band = controls.filter { it.actionable }.distinctBy { it.bounds }.sortedBy { it.bounds.left }
        if (band.size < 2) return emptyList()
        val search = band.filter { it.search }.maxByOrNull { it.bounds.width() } ?:
            // The home search field often exposes only the current trending phrase.
            band.singleOrNull { it.bounds.width() >= 112f * density && it.bounds.width() >= row.width * .34f }
        if (search == null || band.any { abs(it.bounds.centerY() - search.bounds.centerY()) > 12f * density }) return emptyList()
        if (band.zipWithNext().any { (a, b) -> a.bounds.right > b.bounds.left + 3f * density }) return emptyList()
        val inset = (2f * density).roundToInt()
        val height = buttonHeight(density).coerceAtMost(
            band.filter { it !== search }.minOf { it.bounds.width() - 2 * inset },
        )
        if (height <= 0) return emptyList()
        val gap = (10f * density).roundToInt()
        val centers = band.map { (it.avatar ?: it.anchor).centerX() }
        val searchIndex = band.indexOf(search)
        val alignedCenter = lastLeadingWindowX?.takeIf { searchIndex > 0 }
            ?.let { (it - origin[0]).coerceIn(0, row.width - height) + height / 2 }
            ?: centers.first()
        val spans = BilibiliVisualPolicy.homeToolbarSpans(
            band.map { BilibiliVisualPolicy.ToolbarSpan(it.anchor.left, it.anchor.right) },
            centers, alignedCenter, searchIndex, height, gap, inset,
        )
        return band.mapIndexed { index, control ->
            val span = spans[index]
            val top = buttonTop(control, height)
            val shift = span.center - centers[index]
            val capsuleBounds = Rect(span.left, top, span.right, top + height)
            val resolvedKeyword = if (control === search) {
                control.rawKeyword?.let { raw ->
                    resolveSearchKeyword(
                        text = raw.text,
                        capsuleBounds = KeywordRect(capsuleBounds.left, capsuleBounds.top, capsuleBounds.right, capsuleBounds.bottom),
                        anchorBounds = KeywordRect(control.anchor.left, control.anchor.top, control.anchor.right, control.anchor.bottom),
                        textBounds = KeywordRect(raw.bounds.left, raw.bounds.top, raw.bounds.right, raw.bounds.bottom),
                        iconRight = raw.iconRight,
                        trailingLeft = raw.trailingLeft,
                        density = density,
                        textSizePx = raw.textSizePx,
                    )
                }
            } else null
            if (control === search) {
                legacyKeywordView = if (control.native != null) findSearchTextView(control.native)?.let(::WeakReference) else null
                legacyKeywordText = resolvedKeyword?.text
            }
            control.copy(
                bounds = capsuleBounds,
                search = control === search,
                foregroundDx = if (control === search && abs(shift) > 8f * density) 0 else shift,
                keyword = resolvedKeyword,
                rawKeyword = null,
            )
        }
    }

    private fun findCategorySearch(controls: List<Control>, density: Float): Control? {
        val edgeDistance = 72f * density
        val compact = controls.filter {
            it.bounds.width() <= 60f * density &&
                minOf(it.bounds.centerX(), row.width - it.bounds.centerX()) <= edgeDistance
        }
        return compact.filter { it.search }.maxWithOrNull(
            compareBy<Control> { resourceName(it.native) in categorySearchIds }
                .thenBy { it.actionable }.thenBy { it.bounds.width() },
        ) ?: compact.distinctBy { it.bounds }.singleOrNull {
            val edge = if (row.layoutDirection == View.LAYOUT_DIRECTION_RTL) it.bounds.centerX()
                else row.width - it.bounds.centerX()
            it.actionable && !it.label && !it.selected && edge <= edgeDistance &&
                resourceName(it.native) != "category_click_area" &&
                controls.any { tab -> tab !== it && (tab.label || tab.selected) && !tab.search }
        }
    }

    private fun categoryControls(search: Control?, density: Float): List<Control> {
        val height = buttonHeight(density)
        if (height <= 0) return emptyList()
        val top = search?.let { buttonTop(it, height) } ?: (row.height - height) / 2
        val inset = (CATEGORY_EDGE_INSET_DP * density).roundToInt()
        val group = Rect(inset, top, row.width - inset, top + height)
        if (search == null) return listOf(Control(Int.MIN_VALUE, group, false))
        val slot = search.bounds
        val center = when {
            search.native == null && slot.width() < height && slot.right >= row.width - 1 -> slot.left + height / 2
            search.native == null && slot.width() < height && slot.left <= 1 -> slot.right - height / 2
            else -> slot.centerX()
        }
        val searchBounds = capsule(center, top, height, height)
        if (searchBounds.right <= 0 || searchBounds.left >= row.width) return listOf(Control(Int.MIN_VALUE, group, false))
        val visibleWidth = minOf(row.width, searchBounds.right) - maxOf(0, searchBounds.left)
        val gap = (5f * density * visibleWidth / height).roundToInt()
        val searchOnRight = center >= row.width / 2
        if (searchOnRight) group.right = minOf(group.right, searchBounds.left - gap)
        else group.left = maxOf(group.left, searchBounds.right + gap)
        if (group.width() < height) return emptyList()
        val divider = (if (searchOnRight) minOf(slot.left, searchBounds.left) else
            maxOf(slot.right, searchBounds.right)).coerceIn(0, row.width)
        val searchInk = if (searchOnRight) Rect(divider, 0, row.width, row.height) else Rect(0, 0, divider, row.height)
        val categoryInk = if (searchOnRight) Rect(0, 0, divider, row.height) else Rect(divider, 0, row.width, row.height)
        return listOf(Control(Int.MIN_VALUE, group, false, ink = categoryInk),
            search.copy(bounds = searchBounds, search = true, ink = searchInk))
    }

    // Sketch's toolbar example uses a 44.dp circle and a long button of the same height.
    private fun buttonHeight(density: Float) = minOf(row.width, row.height, (44f * density).roundToInt())

    private fun buttonTop(anchor: Control, height: Int) =
        ((anchor.avatar ?: anchor.anchor).centerY() - height / 2).coerceIn(0, row.height - height)

    private fun capsule(center: Int, top: Int, width: Int, height: Int): Rect {
        val left = center - width / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun collectViews(view: View, output: MutableList<Control>) {
        if (!view.isShown || output.size >= 24) return
        if (view.javaClass.name == composeClass("androidx", "compose", "ui", "platform", "AndroidComposeView")) {
            val owner = XposedHelpers.callMethod(view, "getSemanticsOwner") ?: return
            val obfuscated = owner.javaClass.name == "b1.z" &&
                owner.javaClass.getDeclaredMethod("a").returnType.name == "b1.v"
            val root = if (obfuscated) XposedHelpers.callMethod(owner, "a") else {
                runCatching { XposedHelpers.callMethod(owner, "getUnmergedRootSemanticsNode") }.getOrNull()
                    ?: XposedHelpers.callMethod(owner, "getRootSemanticsNode")
            }
            if (root != null) collectSemantics(root, output, 0, obfuscated)
            return
        }
        val search = view !== row && view.isEnabled && isSearchView(view)
        if (view !== row && view.isEnabled && (view.isClickable || categories && search)) {
            val bounds = boundsInRow(view)
            val density = row.resources.displayMetrics.density
            if (accept(bounds, search && categories)) {
                val avatar = if (!categories && !search && bounds.centerX() < row.width / 4)
                    findAvatar(view)?.let(::avatarBounds)?.takeIf { bounds.contains(it) } else null
                val rawKeyword = if (!categories && (search || bounds.width() >= 112f * density)) {
                    extractLegacyKeyword(view, density)
                } else null
                output += Control(System.identityHashCode(view), bounds, search, view,
                    label = view.contentDescription?.isNotBlank() == true || view is TextView,
                    selected = view.isSelected, actionable = view.isClickable, avatar = avatar,
                    rawKeyword = rawKeyword)
                if (!categories || search && view.isClickable) return
            }
        }
        if (view is ViewGroup) for (index in 0 until view.childCount) collectViews(view.getChildAt(index), output)
    }

    private fun textViewLabel(tv: TextView): String? =
        tv.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: tv.hint?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private fun findSearchTextView(view: View): TextView? {
        if (!view.isShown) return null
        if (view is TextView && view.width > 0 && view.height > 0 && textViewLabel(view) != null) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findSearchTextView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun extractLegacyKeyword(container: View, density: Float): RawKeyword? {
        val tv = findSearchTextView(container) ?: return null
        val text = textViewLabel(tv) ?: return null
        val rawBounds = boundsInRow(tv)
        val textBounds = Rect(
            rawBounds.left + tv.compoundPaddingLeft,
            rawBounds.top + tv.compoundPaddingTop,
            rawBounds.right - tv.compoundPaddingRight,
            rawBounds.bottom - tv.compoundPaddingBottom,
        )
        if (textBounds.isEmpty) return null
        var iconRight: Int? = if (tv.compoundPaddingLeft > tv.paddingLeft) {
            rawBounds.left + tv.compoundPaddingLeft - (2f * density).roundToInt()
        } else null
        var trailingLeft: Int? = null
        val pad = (4f * density).roundToInt()
        fun scanSiblings(v: View) {
            if (!v.isShown || v === tv) return
            if (v is ViewGroup && containsView(v, tv)) {
                for (i in 0 until v.childCount) scanSiblings(v.getChildAt(i))
                return
            }
            val b = boundsInRow(v)
            if (!b.isEmpty) {
                if (b.right <= textBounds.left + pad) {
                    iconRight = maxOf(iconRight ?: b.right, b.right)
                } else if (b.left >= textBounds.right - pad && b.width() <= 48f * density) {
                    trailingLeft = minOf(trailingLeft ?: b.left, b.left)
                }
            }
        }
        scanSiblings(container)
        return RawKeyword(text, textBounds, iconRight, trailingLeft, tv.textSize)
    }

    private fun containsView(group: ViewGroup, target: View): Boolean {
        var current: Any? = target.parent
        while (current is View) {
            if (current === group) return true
            current = current.parent
        }
        return false
    }

    private fun boundsInRow(view: View): Rect {
        view.getLocationInWindow(position)
        val left = position[0] - origin[0]
        val top = position[1] - origin[1]
        return Rect(left, top, left + view.width, top + view.height)
    }

    private fun findAvatar(view: View): ImageView? {
        if (!view.isShown) return null
        if (view is ImageView && view.drawable != null) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            findAvatar(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun avatarBounds(view: ImageView): Rect {
        val bounds = boundsInRow(view)
        val drawable = view.drawable ?: return bounds
        val ink = RectF(drawable.bounds)
        view.imageMatrix.mapRect(ink)
        ink.offset((bounds.left + view.paddingLeft).toFloat(), (bounds.top + view.paddingTop).toFloat())
        if (!ink.intersect(RectF(bounds))) return bounds
        return Rect().also { ink.round(it) }
    }

    private fun collectSemantics(node: Any, output: MutableList<Control>, depth: Int, obfuscated: Boolean): SemanticsResult {
        if (depth >= 16 || output.size >= 24) return SemanticsResult(false, false)
        // The retained host DEX maps i(ZZZ) to children, n() to the
        // unmerged configuration and h() to LayoutCoordinates.boundsInWindow.
        if (obfuscated && node.javaClass.name != "b1.v") return SemanticsResult(false, false)
        val childList = if (obfuscated) XposedHelpers.callMethod(node, "i", true, false, false)
            else XposedHelpers.callMethod(node, "getChildren")
        val children = childList as? List<*> ?: emptyList<Any>()
        var hasActionChild = false
        var childSearch = false
        var avatar: Rect? = null
        var childKeywordText: String? = null
        var childKeywordBounds: Rect? = null
        var childLeftIcon: Rect? = null
        var childRightIcon: Rect? = null
        fun recordIcon(icon: Rect?) {
            if (icon == null || icon.isEmpty) return
            if (childLeftIcon == null || icon.left < childLeftIcon!!.left) childLeftIcon = icon
            if (childRightIcon == null || icon.right > childRightIcon!!.right) childRightIcon = icon
        }
        for (child in children.filterNotNull()) {
            val result = collectSemantics(child, output, depth + 1, obfuscated)
            hasActionChild = hasActionChild || result.action
            childSearch = childSearch || result.search
            if (avatar == null) avatar = result.avatar
            if (result.keywordText != null && result.keywordBounds != null) {
                val prev = childKeywordBounds
                if (prev == null || result.keywordBounds.width() > prev.width()) {
                    childKeywordText = result.keywordText
                    childKeywordBounds = result.keywordBounds
                }
            }
            recordIcon(result.leftIcon)
            recordIcon(result.rightIcon)
        }
        val config = XposedHelpers.callMethod(node, if (obfuscated) "n" else "getConfig") as? Iterable<*>
            ?: return SemanticsResult(hasActionChild, childSearch, avatar, childKeywordText, childKeywordBounds, childLeftIcon, childRightIcon)
        val values = config.filterIsInstance<Map.Entry<*, *>>().associate {
            val key = it.key?.let { key ->
                if (obfuscated && key.javaClass.name == "b1.U") field(key, "a").get(key) as? String
                else runCatching { XposedHelpers.callMethod(key, "getName") as? String }.getOrNull()
                    ?: key.toString().substringAfterLast(": ")
            }
            key to it.value
        }
        val ownSearch = listOf("ContentDescription", "TestTag", "Text").any { searchLabel(values[it]?.toString().orEmpty()) }
        val ownAvatar = !categories && listOf("ContentDescription", "TestTag").any {
            avatarLabel(values[it]?.toString().orEmpty())
        }
        val ownText = if (!categories) extractSemanticsText(values["Text"]) else null
        val search = childSearch || ownSearch
        val actionable = !hasActionChild && "OnClick" in values && "Disabled" !in values
        val needsBounds = actionable || (categories && ownSearch) || ownAvatar ||
            (!categories && (ownText != null || ownSearch || values["ContentDescription"] != null || values["Role"] != null || values["TestTag"] != null))
        if (!needsBounds) {
            return SemanticsResult(hasActionChild, search, avatar, childKeywordText, childKeywordBounds, childLeftIcon, childRightIcon)
        }
        val rect = XposedHelpers.callMethod(node, if (obfuscated) "h" else "getBoundsInWindow")
            ?: return SemanticsResult(hasActionChild, search, avatar, childKeywordText, childKeywordBounds, childLeftIcon, childRightIcon)
        if (obfuscated && rect.javaClass.name != composeClass("androidx", "compose", "ui", "geometry", "Rect")) {
            return SemanticsResult(hasActionChild, search, avatar, childKeywordText, childKeywordBounds, childLeftIcon, childRightIcon)
        }
        fun edge(method: String, member: String): Int =
            (if (obfuscated) field(rect, member).getFloat(rect) else (XposedHelpers.callMethod(rect, method) as Number).toFloat())
                .roundToInt()
        val bounds = Rect(edge("getLeft", "a") - origin[0], edge("getTop", "b") - origin[1],
            edge("getRight", "c") - origin[0], edge("getBottom", "d") - origin[1])
        val density = row.resources.displayMetrics.density
        if (!categories && !actionable && !bounds.isEmpty) {
            if (ownText != null) {
                val prev = childKeywordBounds
                val kwText = if (prev == null || bounds.width() >= prev.width()) ownText else childKeywordText
                val kwBounds = if (prev == null || bounds.width() >= prev.width()) bounds else prev
                return SemanticsResult(hasActionChild, search, avatar, kwText, kwBounds, childLeftIcon, childRightIcon)
            }
            if (bounds.width() <= 40f * density && bounds.height() <= 40f * density) {
                recordIcon(bounds)
            }
        }
        if (ownAvatar && avatar == null && !bounds.isEmpty) avatar = bounds
        if (!accept(bounds, search && categories) || !actionable && !(categories && ownSearch)) {
            return SemanticsResult(hasActionChild, search, avatar, childKeywordText, childKeywordBounds, childLeftIcon, childRightIcon)
        }
        val label = listOf("Text", "ContentDescription").any { values[it]?.toString()?.let { text -> text.isNotBlank() && text != "[]" } == true }
        val id = if (obfuscated) field(node, "f").getInt(node) else XposedHelpers.callMethod(node, "getId") as Int
        val pad = (4f * density).roundToInt()
        val rawKeyword = if (!categories && (search || bounds.width() >= 112f * density)) {
            if (childKeywordText != null && childKeywordBounds != null) {
                val iconRight = childLeftIcon?.takeIf { it.right <= childKeywordBounds.left + pad }?.right
                val trailingLeft = childRightIcon?.takeIf { it.left >= childKeywordBounds.right - pad }?.left
                RawKeyword(childKeywordText, childKeywordBounds, iconRight, trailingLeft)
            } else if (ownText != null && !bounds.isEmpty) {
                val iconRight = childLeftIcon?.takeIf { bounds.contains(it) && it.centerX() < bounds.centerX() }?.right
                    ?: (bounds.left + (27f * density).roundToInt()).coerceAtMost(bounds.right)
                val textLeft = maxOf(bounds.left + (30f * density).roundToInt(), iconRight + (2f * density).roundToInt())
                    .coerceAtMost(bounds.right)
                val trailingLeft = childRightIcon?.takeIf { bounds.contains(it) && it.left > textLeft }?.left
                val textRight = (trailingLeft?.minus(pad) ?: (bounds.right - (10f * density).roundToInt()))
                    .coerceAtLeast(textLeft)
                val estimatedBounds = Rect(textLeft, bounds.top, textRight, bounds.bottom)
                if (!estimatedBounds.isEmpty) RawKeyword(ownText, estimatedBounds, iconRight, trailingLeft) else null
            } else null
        } else null
        output += Control(id, bounds, search, label = label, selected = values["Selected"] == true,
            actionable = actionable, avatar = avatar?.takeIf { bounds.contains(it) }, rawKeyword = rawKeyword)
        return SemanticsResult(actionable || hasActionChild, search, avatar)
    }

    private fun field(owner: Any, name: String): Field = fields.getOrPut(owner.javaClass to name) {
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
    }

    private fun accept(bounds: Rect, searchAnchor: Boolean = false): Boolean {
        val density = row.resources.displayMetrics.density
        if (searchAnchor) return bounds.width() > 0 && bounds.height() >= 14f * density &&
            bounds.width() <= 72f * density && bounds.right > 0 && bounds.left < row.width &&
            bounds.bottom > 0 && bounds.top < row.height
        return bounds.width() >= 22f * density && bounds.height() >= 20f * density &&
            bounds.width() < row.width * .86f && bounds.left >= -2f * density && bounds.right <= row.width + 2f * density &&
            bounds.top >= -2f * density && bounds.bottom <= row.height + 2f * density
    }

    private fun restoreSearchBackground() {
        searchBackground?.let { (view, old) -> if (view.background == null) view.background = old }
        searchBackground = null
    }

    fun release() {
        restoreSearchBackground()
        parts.forEach { release(it.surface) }
        parts.clear()
        surfaceList = emptyList()
        capsuleClipDirty = true
        cachedKeywordText = null
        legacyKeywordView = null
        legacyKeywordText = null
        foreground?.discardDisplayList()
        foreground = null
        fusion.release()
        row.removeOnAttachStateChangeListener(fusion)
    }

    private fun release(surface: BilibiliTopBarGlass) {
        surface.release()
        surface.callback = null
    }

    override fun draw(canvas: Canvas) {
        val surfaces = surfaceList
        if (!categories || parts.none { it.control.search && !bounds.contains(it.control.bounds) }) {
            fusion.drawSurfaces(canvas, bounds, surfaces)
            return
        }
        val save = canvas.save()
        try {
            canvas.clipRect(bounds)
            fusion.drawSurfaces(canvas, bounds, surfaces)
        } finally {
            canvas.restoreToCount(save)
        }
    }
    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val CATEGORY_EDGE_INSET_DP = 2f
        // The legacy HomeFragmentV2 adds these to its native category row at runtime.
        private val categorySearchIds = setOf("search_click_area", "search_image")
        private val searchIds = setOf("iv_search", "iv_search_icon", "dy_iv_search", "container_top_search",
            "iv_search_container", "expand_search", "search", "search_icon", "search_button") + categorySearchIds
        private fun searchLabel(label: String) = "搜索" in label || "搜尋" in label || "search" in label.lowercase()
        private fun avatarLabel(label: String) =
            "\u5934\u50cf" in label || "\u982d\u50cf" in label || "avatar" in label.lowercase()
        private fun resourceName(view: View?): String? =
            view?.takeIf { it.id != View.NO_ID }?.let { runCatching { it.resources.getResourceEntryName(it.id) }.getOrNull() }

        fun isSearchView(view: View): Boolean =
            resourceName(view) in searchIds || searchLabel(view.contentDescription?.toString().orEmpty())

        internal fun extractSemanticsText(raw: Any?): String? {
            if (raw == null) return null
            val text = when (raw) {
                is Iterable<*> -> raw.mapNotNull { it?.toString() }.joinToString("")
                else -> raw.toString()
            }.trim()
            return text.takeIf { it.isNotEmpty() && it != "[]" }
        }

        internal fun resolveSearchKeyword(
            text: String?,
            capsuleBounds: KeywordRect,
            anchorBounds: KeywordRect,
            textBounds: KeywordRect,
            iconRight: Int?,
            trailingLeft: Int?,
            density: Float,
            textSizePx: Float? = null,
        ): SearchKeyword? {
            val clean = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (density <= 0f || textBounds.right <= textBounds.left || textBounds.bottom <= textBounds.top) return null
            val padX = (1f * density).roundToInt()
            val minLeft = iconRight?.plus(padX) ?: anchorBounds.left
            val clipLeft = (textBounds.left - padX).coerceAtLeast(minLeft)
            val fallbackRight = anchorBounds.right - (4f * density).roundToInt()
            val maxRight = trailingLeft?.minus((2f * density).roundToInt()) ?: fallbackRight
            val clipLimit = trailingLeft?.minus(padX) ?: anchorBounds.right
            val clipRight = maxOf(textBounds.right + padX, maxRight).coerceAtMost(clipLimit)
            val clipTop = minOf(textBounds.top, anchorBounds.top, capsuleBounds.top)
            val clipBottom = maxOf(textBounds.bottom, anchorBounds.bottom, capsuleBounds.bottom)
            if (clipRight <= clipLeft || clipBottom <= clipTop) return null
            val drawLeft = textBounds.left.toFloat()
                .coerceAtLeast((iconRight?.plus((3f * density).roundToInt()) ?: anchorBounds.left).toFloat())
            val drawRight = (trailingLeft?.minus((4f * density).roundToInt())
                ?: (minOf(anchorBounds.right, capsuleBounds.right) - (10f * density).roundToInt())).toFloat()
            if (drawRight - drawLeft < 16f * density) return null
            val centerY = (textBounds.top + textBounds.bottom) / 2f
            return SearchKeyword(
                text = clean,
                clipOut = KeywordRect(clipLeft, clipTop, clipRight, clipBottom),
                drawLeft = drawLeft,
                drawRight = drawRight,
                centerY = centerY,
                textSizePx = textSizePx,
            )
        }
    }
}
