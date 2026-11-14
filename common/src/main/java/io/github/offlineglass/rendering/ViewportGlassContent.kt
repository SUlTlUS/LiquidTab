package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Transforms native content drawing, leaving layout, listeners and hit regions intact. */
internal object ViewportGlassContent {
    private val owners = WeakHashMap<View, WeakReference<NativeViewportGlass>>()
    private val hooked = HashSet<Pair<Class<*>, String>>()
    private val drawing = HashSet<View>()
    private var hooksEnabled = false

    fun enableHooks() { hooksEnabled = true }

    fun bind(glass: NativeViewportGlass, views: List<View>) {
        views.forEach { view ->
            if (owners[view]?.get() === glass) return@forEach
            owners[view] = WeakReference(glass)
            if (hooksEnabled) {
                install(view, "onDraw")
                if (view is ViewGroup) install(view, "dispatchDraw")
            }
        }
    }

    fun unbind(glass: NativeViewportGlass) {
        owners.entries.removeAll { it.value.get() == null || it.value.get() === glass }
    }

    private fun install(view: View, name: String) {
        val type = generateSequence(view.javaClass as Class<*>?) { it.superclass }.firstOrNull {
            runCatching { it.getDeclaredMethod(name, Canvas::class.java) }.isSuccess
        } ?: return
        if (!hooked.add(type to name)) return
        val saves = WeakHashMap<XC_MethodHook.MethodHookParam, Pair<Canvas, Int>>()
        runCatching {
            XposedBridge.hookAllMethods(type, name, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val native = param.thisObject as? View ?: return
                    val canvas = param.args.firstOrNull() as? Canvas ?: return
                    if (native in drawing) return
                    val glass = owners[native]?.get()?.takeIf { it.motionActive || it.clipsRestingContent } ?: return
                    val save = canvas.save()
                    drawing.add(native)
                    saves[param] = canvas to save
                    glass.transformContent(canvas, native)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    val saved = saves.remove(param) ?: return
                    try { saved.first.restoreToCount(saved.second) }
                    finally { drawing.remove(param.thisObject as View) }
                }
            })
        }.onFailure {
            hooked.remove(type to name)
            android.util.Log.w("LiquidTabTopBar", "Native content motion unavailable: ${type.name}.$name", it)
        }
    }

    /** Same draw boundary used by the debug fixture without requiring Xposed. */
    fun draw(view: View, canvas: Canvas, content: () -> Unit) {
        val glass = owners[view]?.get()?.takeIf { it.motionActive || it.clipsRestingContent }
        val save = canvas.save()
        try { glass?.transformContent(canvas, view); content() }
        finally { canvas.restoreToCount(save) }
    }
}

/** Reference-counted transient clipping changes shared by overlapping press animations. */
internal class ViewportGlassClipLease {
    private val held = ArrayList<View>()

    fun acquire(views: List<View>, preserveChildClipping: View? = null) {
        if (held.isNotEmpty()) return
        views.flatMap { generateSequence(it as View?) { v -> v.parent as? View }.toList() }
            .distinct().forEach { view ->
                val state = states.getOrPut(view) { ClipState(view) }
                state.users++
                view.clipToOutline = false
                view.clipBounds = null
                // A whole-row transform already moves its child viewport. Releasing
                // that viewport would expose offscreen tabs and native backgrounds.
                if (view is ViewGroup && view !== preserveChildClipping) {
                    view.clipChildren = false
                    view.clipToPadding = false
                }
                held += view
            }
    }

    fun release() {
        held.forEach { view ->
            val state = states[view] ?: return@forEach
            if (--state.users == 0) {
                states.remove(view)
                if (!view.clipToOutline) view.clipToOutline = state.outline
                if (view.clipBounds == null) view.clipBounds = state.bounds
                if (view is ViewGroup) {
                    if (!view.clipChildren) view.clipChildren = state.children
                    if (!view.clipToPadding) view.clipToPadding = state.padding
                }
                view.invalidate()
            }
        }
        held.clear()
    }

    private class ClipState(view: View) {
        val outline = view.clipToOutline
        val bounds = view.clipBounds?.let(::Rect)
        val children = (view as? ViewGroup)?.clipChildren ?: false
        val padding = (view as? ViewGroup)?.clipToPadding ?: false
        var users = 0
    }
    companion object { private val states = HashMap<View, ClipState>() }
}
