package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.WeakHashMap

/** Draw-time text correction also covers native Compose paragraphs, without changing models. */
internal object BilibiliTopBarContrast {
    private val rows = WeakHashMap<View, Boolean>()
    private val homeComposeRows = WeakHashMap<View, Unit>()
    private val scopes = ThreadLocal<ArrayDeque<Boolean>>()
    private val entered = ThreadLocal<ArrayDeque<View>>()
    private val manualDensity = ThreadLocal<Float>()
    private var installed = false

    fun darkScope(): Boolean? = scopes.get()?.lastOrNull()
    fun density(): Float? = entered.get()?.lastOrNull()?.resources?.displayMetrics?.density ?: manualDensity.get()

    fun register(view: View, dark: Boolean, homeCompose: Boolean = false) {
        val scopeChanged = if (homeCompose) homeComposeRows.put(view, Unit) == null
            else homeComposeRows.remove(view) != null
        val changed = rows.put(view, dark) != dark || scopeChanged
        if (!changed) return
        if (homeCompose || scopeChanged) BilibiliHomeKeywordContrast.update(view, dark.takeIf { homeCompose })
        invalidateTree(view)
    }

    fun remove(view: View) {
        if (homeComposeRows.remove(view) != null) BilibiliHomeKeywordContrast.update(view, null)
        if (rows.remove(view) != null) invalidateTree(view)
    }

    // Retained text layers must be re-recorded when the palette changes or is restored.
    private fun invalidateTree(view: View) {
        view.invalidate()
        if (view is ViewGroup) for (index in 0 until view.childCount) invalidateTree(view.getChildAt(index))
    }

    fun begin(view: View) {
        val dark = rows[view] ?: return
        val views = entered.get() ?: ArrayDeque<View>().also(entered::set)
        val colors = scopes.get() ?: ArrayDeque<Boolean>().also(scopes::set)
        views.addLast(view)
        colors.addLast(dark)
    }

    fun end(view: View) {
        val views = entered.get() ?: return
        if (views.lastOrNull() !== view) return
        views.removeLast()
        scopes.get()?.removeLast()
        if (views.isEmpty()) { entered.remove(); scopes.remove() }
    }

    fun <T> withPalette(dark: Boolean, target: View? = null, action: () -> T): T {
        val stack = scopes.get() ?: ArrayDeque<Boolean>().also(scopes::set)
        val previousDensity = manualDensity.get()
        target?.let { manualDensity.set(it.resources.displayMetrics.density) }
        stack.addLast(dark)
        try { return action() } finally {
            stack.removeLast()
            if (stack.isEmpty()) scopes.remove()
            if (previousDensity == null) manualDensity.remove() else manualDensity.set(previousDensity)
        }
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        runCatching { BilibiliTopBarIconContrast.install(loader) }
            .onFailure { XposedBridge.log("[LiquidTab][TopBar] icon contrast unavailable: $it") }
        installHomeComposeScope(loader)
        BilibiliHomeKeywordContrast.install(loader)
        val saved = WeakHashMap<XC_MethodHook.MethodHookParam, Pair<Paint, Int>>()
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val dark = scopes.get()?.lastOrNull() ?: return
                val paint = param.args.lastOrNull() as? Paint ?: return
                if (paint.shader != null || paint.colorFilter != null) return
                val native = paint.color
                val corrected = BilibiliVisualPolicy.topBarText(native, dark)
                if (corrected == native) return
                saved[param] = paint to native
                paint.color = corrected
            }
            override fun afterHookedMethod(param: MethodHookParam) {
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
            for (name in listOf("drawText", "drawTextRun", "drawTextOnPath")) {
                XposedBridge.hookAllMethods(type, name, hook)
            }
        }
    }

    private fun installHomeComposeScope(loader: ClassLoader) {
        runCatching {
            val owner = Class.forName("androidx.compose.ui.platform.AndroidComposeView", false, loader)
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
                    val view = param.thisObject as? View ?: return
                    // Compose can record dirty owned layers inside this draw
                    // before entering the framework ViewGroup dispatch hook.
                    val row = generateSequence(view.parent as? View) { it.parent as? View }
                        .firstOrNull { homeComposeRows.containsKey(it) } ?: return
                    begin(row)
                    entries[param] = row
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    entries.remove(param)?.let(::end)
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][TopBar] home Compose palette unavailable: $it") }
    }
}
