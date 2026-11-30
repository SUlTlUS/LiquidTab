package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** Glass replays live RenderNodes under a different transform. ColorOS must
 * track the real card, not its second occurrence inside the glass material. */
internal object BilibiliSeamlessCoordinates {
    private val feeds = WeakHashMap<View, Boolean>() // Main thread only.
    private val positions = Collections.synchronizedMap(WeakHashMap<Any, Position>())
    private val main = Handler(Looper.getMainLooper())

    private class Position(view: View, feed: View) {
        val view = WeakReference(view)
        val feed = WeakReference(feed)
        @Volatile var bounds: Bounds? = null
        @Volatile var windowSpace = false
        @Volatile var reported = false
    }

    private class Bounds(val screen: Rect, val window: Rect)

    fun install(loader: ClassLoader) {
        val transition = runCatching { XposedHelpers.findClass(
            "android.app.viewseamless.ViewSeamlessRemoteTransition", loader) }.getOrNull() ?: return
        val listener = runCatching { XposedHelpers.findClass(
            "android.app.viewseamless.ViewSeamlessRemoteTransition\$ViewPositionListener", loader) }.getOrNull() ?: return
        runCatching {
            // Match the shipped ColorOS contract before installing any hooks.
            if (listener.declaredMethods.none { it.name == "positionChanged" &&
                    it.parameterTypes.toList() == listOf(Long::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType) }) return
            XposedBridge.hookAllMethods(transition, "registerPositionUpdateListener", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.args.getOrNull(0) as? View ?: return
                    val target = param.args.getOrNull(1)?.takeIf { listener.isInstance(it) } ?: return
                    val register = {
                        val feed = generateSequence(view as View?) { it.parent as? View }
                            .firstOrNull { feeds[it] == true }
                        if (feed != null) {
                            val state = Position(view, feed)
                            capture(state)
                            positions[target] = state
                        }
                    }
                    if (Looper.myLooper() == Looper.getMainLooper()) register()
                    else main.post { register() }
                }
            })
            XposedBridge.hookAllMethods(transition, "initPositionListenerOrigin", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val target = param.args.getOrNull(0) ?: return
                    val x = param.args.getOrNull(2) as? Int ?: return
                    val y = param.args.getOrNull(3) as? Int ?: return
                    positions[target]?.windowSpace = x != 0 || y != 0
                }
            })
            XposedBridge.hookAllMethods(listener, "positionChanged", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = positions[param.thisObject] ?: return
                    val bounds = state.bounds ?: return
                    val rect = if (state.windowSpace) bounds.window else bounds.screen
                    if (param.args[1] == rect.left && param.args[2] == rect.top &&
                        param.args[3] == rect.right && param.args[4] == rect.bottom) return
                    if (!state.reported) {
                        state.reported = true
                        XposedBridge.log("[LiquidTab][Seamless] sampled position=${param.args[1]},${param.args[2]} real=$rect")
                    }
                    // Called on RenderThread: consume an immutable UI-thread
                    // snapshot, never traverse or modify the view tree here.
                    param.args[1] = rect.left
                    param.args[2] = rect.top
                    param.args[3] = rect.right
                    param.args[4] = rect.bottom
                }
            })
            XposedBridge.hookAllMethods(listener, "deactivate", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { positions.remove(param.thisObject) }
            })
            XposedBridge.log("[LiquidTab][Seamless] real-card coordinate bridge installed")
        }.onFailure { XposedBridge.log("[LiquidTab][Seamless] coordinate bridge unavailable: $it") }
    }

    fun registerFeed(view: View) { feeds[view] = true }

    fun removeFeed(view: View) {
        feeds.remove(view)
        synchronized(positions) {
            positions.entries.removeAll { it.value.feed.get() === view }
        }
    }

    fun refresh(root: View) {
        if (positions.isEmpty()) return
        val states = synchronized(positions) { positions.values.toList() }
        states.forEach { state ->
            val view = state.view.get()
            if (view == null || !view.isAttachedToWindow) state.bounds = null
            else if (view.rootView === root) capture(state)
        }
    }

    private fun capture(state: Position) {
        val view = state.view.get() ?: return
        state.bounds = runCatching {
            if (!view.isAttachedToWindow) return@runCatching null
            val screen = Rect()
            val window = Rect()
            // Use exactly the geometry APIs used to initialize the OEM listener.
            XposedHelpers.callMethod(view, "getBoundsOnScreen", screen)
            XposedHelpers.callMethod(view, "getBoundsInWindow", window, true)
            if (screen.isEmpty || window.isEmpty) null else Bounds(screen, window)
        }.getOrNull()
    }
}
