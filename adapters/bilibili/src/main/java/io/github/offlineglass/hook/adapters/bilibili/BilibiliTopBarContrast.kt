package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Draw-time text correction also covers native Compose paragraphs, without changing models. */
internal object BilibiliTopBarContrast {
    private data class TextOwnerCache(
        val version: Int,
        val parent: WeakReference<View>?,
        val row: WeakReference<View>?,
    )

    private val rows = WeakHashMap<View, Boolean>()
    private val homeComposeRows = WeakHashMap<View, Unit>()
    private val homeActionRows = WeakHashMap<View, Unit>()
    private val homeKeywordTextSizes = WeakHashMap<View, Float>()
    private val textOwners = WeakHashMap<View, TextOwnerCache>()
    private var registrationVersion = 0
    private val scopes = ThreadLocal<ArrayDeque<Boolean>>()
    private val homeScopes = ThreadLocal<ArrayDeque<Boolean>>()
    private val entered = ThreadLocal<ArrayDeque<View>>()
    private val manualDensity = ThreadLocal<Float>()
    private var installed = false

    fun darkScope(): Boolean? = scopes.get()?.lastOrNull()
    fun density(): Float? = entered.get()?.lastOrNull()?.resources?.displayMetrics?.density ?: manualDensity.get()
    fun homeKeywordTextSize(row: View): Float? = homeKeywordTextSizes[row]

    fun register(
        view: View,
        dark: Boolean,
        homeCompose: Boolean = false,
        homeAction: Boolean = homeCompose,
    ) {
        val composeChanged = if (homeCompose) homeComposeRows.put(view, Unit) == null
            else homeComposeRows.remove(view) != null
        val actionChanged = if (homeAction) homeActionRows.put(view, Unit) == null
            else homeActionRows.remove(view) != null
        val changed = rows.put(view, dark) != dark || composeChanged || actionChanged
        if (!changed) {
            if (homeCompose && !BilibiliHomeKeywordContrast.isReady) {
                BilibiliHomeKeywordContrast.update(view, dark)
            }
            return
        }
        registrationVersion++
        if (homeCompose || composeChanged) BilibiliHomeKeywordContrast.update(view, dark.takeIf { homeCompose })
        invalidateTree(view)
    }

    fun remove(view: View) {
        homeActionRows.remove(view)
        homeKeywordTextSizes.remove(view)
        if (homeComposeRows.remove(view) != null) BilibiliHomeKeywordContrast.update(view, null)
        if (rows.remove(view) != null) {
            registrationVersion++
            invalidateTree(view)
        }
    }

    // Retained text layers must be re-recorded when the palette changes or is restored.
    private fun invalidateTree(view: View) {
        view.invalidate()
        if (view is ViewGroup) for (index in 0 until view.childCount) invalidateTree(view.getChildAt(index))
    }

    fun begin(view: View) {
        if (rows.isEmpty()) return
        // Compose descendants draw under their own dispatchDraw callbacks.
        // Carry both the inherited palette and its ownership so home-only
        // hotword correction never leaks into the separate search Activity.
        val homeRow = if (homeActionRows.isEmpty()) null else if (homeActionRows.containsKey(view)) view else
            generateSequence(view.parent as? View) { it.parent as? View }
                .firstOrNull { homeActionRows.containsKey(it) }
        val dark = rows[view] ?: homeRow?.let { rows[it] } ?: return
        val views = entered.get() ?: ArrayDeque<View>().also(entered::set)
        val colors = scopes.get() ?: ArrayDeque<Boolean>().also(scopes::set)
        val homes = homeScopes.get() ?: ArrayDeque<Boolean>().also(homeScopes::set)
        views.addLast(view)
        colors.addLast(dark)
        homes.addLast(homeRow != null)
    }

    fun end(view: View) {
        val views = entered.get() ?: return
        if (views.lastOrNull() !== view) return
        views.removeLast()
        scopes.get()?.removeLast()
        homeScopes.get()?.removeLast()
        if (views.isEmpty()) { entered.remove(); scopes.remove(); homeScopes.remove() }
    }

    fun <T> withPalette(dark: Boolean, target: View? = null, action: () -> T): T {
        val stack = scopes.get() ?: ArrayDeque<Boolean>().also(scopes::set)
        val previousDensity = manualDensity.get()
        val homes = homeScopes.get() ?: ArrayDeque<Boolean>().also(homeScopes::set)
        target?.let { manualDensity.set(it.resources.displayMetrics.density) }
        stack.addLast(dark)
        homes.addLast(false)
        try { return action() } finally {
            stack.removeLast()
            homes.removeLast()
            if (stack.isEmpty()) { scopes.remove(); homeScopes.remove() }
            if (previousDensity == null) manualDensity.remove() else manualDensity.set(previousDensity)
        }
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        runCatching { BilibiliTopBarIconContrast.install(loader) }
        installHomeComposeScope(loader)
        installTextViewScope()
        BilibiliHomeKeywordContrast.install(loader)
        val saved = WeakHashMap<XC_MethodHook.MethodHookParam, Pair<Paint, Int>>()
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val dark = scopes.get()?.lastOrNull() ?: return
                val paint = param.args.lastOrNull() as? Paint ?: return
                val native = paint.color
                val home = homeScopes.get()?.lastOrNull() == true
                if (home) {
                    val size = paint.textSize
                    if (size > 0f && !homeActionRows.isEmpty()) {
                        val ownerRow = entered.get()?.lastOrNull()?.let { view ->
                            if (homeActionRows.containsKey(view)) view
                            else generateSequence(view.parent as? View) { it.parent as? View }
                                .firstOrNull { homeActionRows.containsKey(it) }
                        }
                        if (ownerRow != null) {
                            val density = ownerRow.resources.displayMetrics.density
                            if (size in (10f * density)..(22f * density) && homeKeywordTextSizes[ownerRow] != size) {
                                homeKeywordTextSizes[ownerRow] = size
                            }
                        }
                    }
                }
                var corrected = BilibiliVisualPolicy.topBarText(native, dark)
                if (home && dark) {
                    corrected = BilibiliVisualPolicy.homeKeywordText(corrected, dark)
                }
                if (paint.shader != null || paint.colorFilter != null) return
                if (corrected == native) return
                saved[param] = paint to native
                paint.color = corrected
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (saved.isEmpty()) return
                saved.remove(param)?.let { (paint, color) -> paint.color = color }
            }
        }
        // Hardware recording canvases override these overloads instead of calling
        // Canvas's implementation. Resolve the actual available framework owners.
        val owners = linkedSetOf<Class<*>>()
        val candidates = listOf(Canvas::class.java) + listOf(
            "android.graphics.RecordingCanvas", "android.graphics.BaseRecordingCanvas",
            "android.view.DisplayListCanvas",
        ).mapNotNull { runCatching { Class.forName(it) }.getOrNull() }
        candidates.forEach { owner ->
            owners.addAll(generateSequence(owner as Class<*>?) { it.superclass }.toList())
        }
        owners.forEach { type ->
            for (name in listOf("drawText", "drawTextRun", "drawTextOnPath", "drawGlyphs")) {
                XposedBridge.hookAllMethods(type, name, hook)
            }
        }
        installIndicatorContrast(owners)
    }

    /**
     * Tab strips paint their selected-tab underline with neutral native colors
     * (dark bars on dark glass, or white skin bars on light glass). Draw-time
     * text/icon rules cover glyphs, not bar geometry, so recolour only slim
     * horizontal bars while an opted-in top row is drawing.
     * Large surfaces, dividers and coloured accents keep their native colour.
     */
    private fun installIndicatorContrast(owners: Set<Class<*>>) {
        data class IndicatorPaint(val paint: Paint, val color: Int, val filter: android.graphics.ColorFilter?)
        val saved = WeakHashMap<XC_MethodHook.MethodHookParam, IndicatorPaint>()
        val bounds = RectF()
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val dark = scopes.get()?.lastOrNull() ?: return
                val paint = param.args.lastOrNull() as? Paint ?: return
                if (paint.shader != null) return
                val originalFilter = paint.colorFilter
                val correctedFilter = originalFilter?.let { BilibiliTopBarIconContrast.correctedFilter(it, dark) }
                if (originalFilter != null && correctedFilter == null) return
                val native = paint.color
                val correctedColor = if (originalFilter == null) BilibiliVisualPolicy.topBarText(native, dark) else native
                if (correctedFilter == null && correctedColor == native) return
                val density = density() ?: Resources.getSystem().displayMetrics.density
                thinBar(param.method.name, param.args, density, paint, bounds) ?: return
                saved[param] = IndicatorPaint(paint, native, originalFilter)
                if (correctedFilter != null) paint.colorFilter = correctedFilter
                else paint.color = correctedColor
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (saved.isEmpty()) return
                saved.remove(param)?.let {
                    it.paint.color = it.color
                    it.paint.colorFilter = it.filter
                }
            }
        }
        owners.forEach { type ->
            for (name in listOf("drawRect", "drawRoundRect", "drawLine", "drawPath")) {
                XposedBridge.hookAllMethods(type, name, hook)
            }
        }
    }

    /** Width/height of a slim horizontal bar, or null for any other shape. */
    private fun thinBar(
        op: String, args: Array<Any?>, density: Float, paint: Paint, out: RectF,
    ): Pair<Float, Float>? {
        when (op) {
            "drawRect", "drawRoundRect" -> {
                when (val first = args.getOrNull(0)) {
                    is RectF -> out.set(first)
                    is Rect -> out.set(first.left.toFloat(), first.top.toFloat(),
                        first.right.toFloat(), first.bottom.toFloat())
                    is Number -> {
                        val left = first.toFloat()
                        val top = (args.getOrNull(1) as? Number)?.toFloat() ?: return null
                        val right = (args.getOrNull(2) as? Number)?.toFloat() ?: return null
                        val bottom = (args.getOrNull(3) as? Number)?.toFloat() ?: return null
                        out.set(left, top, right, bottom)
                    }
                    else -> return null
                }
            }
            "drawLine" -> {
                val x1 = (args.getOrNull(0) as? Number)?.toFloat() ?: return null
                val y1 = (args.getOrNull(1) as? Number)?.toFloat() ?: return null
                val x2 = (args.getOrNull(2) as? Number)?.toFloat() ?: return null
                val y2 = (args.getOrNull(3) as? Number)?.toFloat() ?: return null
                out.set(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
                out.bottom = out.top + maxOf(out.height(), paint.strokeWidth)
            }
            "drawPath" -> {
                val path = args.getOrNull(0) as? Path ?: return null
                path.computeBounds(out, true)
            }
            else -> return null
        }
        val width = out.width()
        val height = out.height()
        if (!BilibiliVisualPolicy.isSlimHorizontalBar(width, height, density)) return null
        return width to height
    }

    private fun installHomeComposeScope(loader: ClassLoader) {
        runCatching {
            val owner = Class.forName(
                composeClass("androidx", "compose", "ui", "platform", "AndroidComposeView"),
                false,
                loader,
            )
            val entries = WeakHashMap<XC_MethodHook.MethodHookParam, View>()
            // Newer Compose builds inherit dispatchDraw from ViewGroup; the
            // shared dispatch hook then covers the Compose row already, so no
            // extra hook is needed. Only a declared override below ViewGroup
            // would escape that hook and require this dedicated one.
            val declaring = generateSequence(owner as Class<*>) { it.superclass }
                .takeWhile { it != ViewGroup::class.java }
                .firstOrNull { type ->
                    runCatching { type.getDeclaredMethod("dispatchDraw", Canvas::class.java) }.isSuccess
                } ?: return
            val draw = declaring.getDeclaredMethod("dispatchDraw", Canvas::class.java)
            XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (rows.isEmpty()) return
                    val view = param.thisObject as? View ?: return
                    // Compose can record dirty owned layers inside this draw
                    // before entering the framework ViewGroup dispatch hook.
                    val row = generateSequence(view.parent as? View) { it.parent as? View }
                        .firstOrNull { rows.containsKey(it) } ?: return
                    begin(row)
                    entries[param] = row
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    entries.remove(param)?.let(::end)
                }
            })
        }.onFailure {
            XposedBridge.log("[LiquidTab][TopBar] home Compose scope unavailable: $it")
        }
    }

    /** Hardware-accelerated child TextViews re-record their RenderNode without entering row.dispatchDraw. */
    private fun installTextViewScope() {
        runCatching {
            val draw = TextView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
            val entries = WeakHashMap<XC_MethodHook.MethodHookParam, View>()
            XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (rows.isEmpty() || scopes.get()?.isNotEmpty() == true) return
                    val view = param.thisObject as? View ?: return
                    val parent = view.parent as? View
                    val cached = textOwners[view]
                    val row = if (cached != null && cached.version == registrationVersion && cached.parent?.get() === parent) {
                        cached.row?.get()?.takeIf { rows.containsKey(it) } ?: return
                    } else {
                        val resolved = generateSequence(parent) { it.parent as? View }
                            .firstOrNull { rows.containsKey(it) }
                        textOwners[view] = TextOwnerCache(
                            registrationVersion,
                            parent?.let(::WeakReference),
                            resolved?.let(::WeakReference),
                        )
                        resolved ?: return
                    }
                    begin(row)
                    entries[param] = row
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (entries.isEmpty()) return
                    entries.remove(param)?.let(::end)
                }
            })
        }.onFailure {
            XposedBridge.log("[LiquidTab][TopBar] TextView contrast scope unavailable: $it")
        }
    }
}
