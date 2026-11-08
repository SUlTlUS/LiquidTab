package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** 9.16.1 lazy content padding, owned by the native scroll state, not its View. */
internal object BilibiliComposeInsets {
    private class Inset(view: View) {
        val host = WeakReference(view)
        var top = 0
        var active = true
    }
    private val hosts = WeakHashMap<View, Inset>()
    private val measuring = ThreadLocal<Inset?>()
    private val nativePadding = ThreadLocal<Boolean?>()
    private var supported = false
    val available: Boolean get() = supported

    fun install(loader: ClassLoader) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val owner = XposedHelpers.findClass("androidx.compose.ui.platform.AndroidComposeView", loader)
            val constraints = XposedHelpers.findClass("androidx.compose.ui.unit.Constraints", loader)
            val maxWidth = constraints.getDeclaredMethod("getMaxWidth-impl", java.lang.Long.TYPE)
            val maxHeight = constraints.getDeclaredMethod("getMaxHeight-impl", java.lang.Long.TYPE)
            val paddingType = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingValues", loader)
            val previousScopes = WeakHashMap<XC_MethodHook.MethodHookParam, Inset?>()
            val ownerScope = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    previousScopes[param] = measuring.get()
                    val view = param.thisObject as View
                    val inset = generateSequence(view as View?) { it.parent as? View }
                        .mapNotNull { hosts[it] }.firstOrNull()
                    measuring.set(inset)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    val previous = previousScopes.remove(param)
                    if (previous == null) measuring.remove() else measuring.set(previous)
                }
            }
            // v/w also cover direct remeasure during native lazy-list scrolling.
            for (method in listOf("onMeasure", "v", "w")) {
                hooks += XposedBridge.hookAllMethods(owner, method, ownerScope)
            }
            for (names in listOf(
                    listOf("androidx.compose.foundation.lazy.C", "androidx.compose.foundation.lazy.z"),
                    listOf("androidx.compose.foundation.lazy.grid.F", "androidx.compose.foundation.lazy.grid.G"))) {
                val policy = BilibiliApkContract.resolveClass(loader, names) { type ->
                    type.declaredFields.any { it.name == "b" && it.type == java.lang.Boolean.TYPE } &&
                        type.declaredFields.any { it.name == "c" && it.type == paddingType } &&
                        type.declaredMethods.any { it.name == "a" && it.parameterTypes.size == 2 &&
                            it.parameterTypes[1] == java.lang.Long.TYPE &&
                            it.returnType.name == "androidx.compose.ui.layout.MeasureResult" }
                }
                val vertical = policy.getDeclaredField("b").apply { isAccessible = true }
                val padding = policy.getDeclaredField("c").apply { isAccessible = true }
                check(padding.type == paddingType && vertical.type == java.lang.Boolean.TYPE)
                val bindings = WeakHashMap<Any, WeakReference<Inset>>()
                val nativeLists = WeakHashMap<Any, Boolean>()
                policy.declaredMethods.single {
                    it.name == "a" && it.parameterTypes.size == 2 && it.parameterTypes[1] == java.lang.Long.TYPE
                }
                val savedPadding = WeakHashMap<XC_MethodHook.MethodHookParam, Any>()
                hooks += XposedBridge.hookAllMethods(policy, "a", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!vertical.getBoolean(param.thisObject)) return
                        nativePadding.get()?.let { nativeLists[param.thisObject] = it }
                        if (nativeLists[param.thisObject] == true) return
                        val inset = measuring.get() ?: bindings[param.thisObject]?.get() ?: return
                        val host = inset.host.get() ?: return
                        if (!inset.active || inset.top <= 0 || !host.isShown) return
                        val size = param.args[1] as Long
                        val width = maxWidth.invoke(null, size) as Int
                        val height = maxHeight.invoke(null, size) as Int
                        // Do not inset carousels or nested card-sized lists.
                        if (width < host.width * 0.8f || height < host.height * 0.6f ||
                            width == Int.MAX_VALUE || height == Int.MAX_VALUE) return
                        bindings[param.thisObject] = WeakReference(inset)
                        val native = padding.get(param.thisObject) ?: return
                        val proxy = Proxy.newProxyInstance(loader, arrayOf(paddingType)) { _, method, args ->
                            val value = try { method.invoke(native, *(args ?: emptyArray())) }
                            catch (error: InvocationTargetException) { throw error.targetException }
                            if (method.name == "calculateTopPadding-D9Ej5fM" && inset.active) {
                                maxOf(value as Float, inset.top / host.resources.displayMetrics.density)
                            } else value
                        }
                        savedPadding[param] = native
                        padding.set(param.thisObject, proxy)
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        savedPadding.remove(param)?.let { padding.set(param.thisObject, it) }
                    }
                })
            }
            supported = true
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            android.util.Log.w("LiquidTabTopBar", "Compose scroll-inset contract unavailable", it)
        }
    }

    fun isApplied(view: View, top: Int): Boolean = hosts[view]?.let { it.active && it.top == top } == true

    fun set(view: View, top: Int) {
        if (!supported) return
        val inset = hosts.getOrPut(view) { Inset(view) }
        if (inset.top == top) return
        inset.top = top
        // The owner reads our inset during its next native measure. No
        // recomposition replacement, touch interception or scroll-state reset.
        requestContentMeasure(view)
    }

    /** Reply titles already reserve their own space above this list. */
    fun <T> withNativePadding(native: Boolean, block: () -> T): T {
        val previous = nativePadding.get()
        nativePadding.set(native)
        return try { block() } finally {
            if (previous == null) nativePadding.remove() else nativePadding.set(previous)
        }
    }

    fun remove(view: View) {
        val inset = hosts.remove(view) ?: return
        inset.active = false
        inset.top = 0
        requestContentMeasure(view)
    }

    fun requestContentMeasure(view: View) {
        runCatching {
            val views = ArrayDeque<View>()
            views.add(view)
            while (views.isNotEmpty()) {
                val child = views.removeLast()
                if (child.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") {
                    val nodes = ArrayDeque<Any>()
                    nodes.add(XposedHelpers.callMethod(child, "getRoot"))
                    var visited = 0
                    while (nodes.isNotEmpty() && visited++ < 4_000) {
                        val node = nodes.removeLast()
                        // B(node, lookahead=false, force=true, schedule=true).
                        // Android requestLayout alone can reuse unchanged
                        // Compose constraints and never remeasure the list.
                        XposedHelpers.callMethod(child, "B", node, false, true, true)
                        (XposedHelpers.callMethod(node, "v") as? List<*>)
                            ?.filterNotNull()?.forEach { nodes.add(it) }
                    }
                    break
                }
                if (child is ViewGroup) for (i in 0 until child.childCount) views.add(child.getChildAt(i))
            }
        }.onFailure { android.util.Log.w("LiquidTabTopBar", "Compose inset remeasure unavailable", it) }
        view.requestLayout()
        view.invalidate()
    }
}
