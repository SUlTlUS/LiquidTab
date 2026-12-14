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
        var loggedMeasure = false
        var loggedBounds = false
        var loggedCandidate = false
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
            // Compose can remeasure during layout or drawing without another
            // Android View.onMeasure pass.
            for (method in listOf("onMeasure", "onLayout", "v", "w")) {
                hooks += XposedBridge.hookAllMethods(owner, method, ownerScope)
            }
            val node = XposedHelpers.findClass("androidx.compose.ui.node.LayoutNode", loader)
            for ((name, types) in listOf(
                    "q" to arrayOf(java.lang.Boolean.TYPE),
                    "k" to arrayOf(node, java.lang.Long.TYPE))) {
                owner.declaredMethods.singleOrNull {
                    it.name == name && it.returnType == Void.TYPE && it.parameterTypes.contentEquals(types)
                }?.let { hooks += XposedBridge.hookMethod(it, ownerScope) }
            }
            for (names in listOf(
                    listOf("androidx.compose.foundation.lazy.C", "androidx.compose.foundation.lazy.z", "zl21"),
                    listOf("androidx.compose.foundation.lazy.grid.F", "androidx.compose.foundation.lazy.grid.G", "di21"))) {
                val policy = BilibiliApkContract.resolveClass(loader, names) { type ->
                    type.declaredFields.any { it.name == "b" && it.type == java.lang.Boolean.TYPE } &&
                        type.declaredFields.any { it.name == "c" && it.type == paddingType } &&
                        type.declaredMethods.any { it.name == "a" && it.parameterTypes.size == 2 &&
                            it.parameterTypes[1] == java.lang.Long.TYPE &&
                            it.returnType.name == "androidx.compose.ui.layout.MeasureResult" }
                }
                BilibiliLog.i("Compose inset policy=${policy.name}")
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
                        measuring.get()?.let { current ->
                            if (!current.loggedCandidate) {
                                current.loggedCandidate = true
                                BilibiliLog.i("Compose inset candidate policy=${policy.name} vertical=${vertical.getBoolean(param.thisObject)}")
                            }
                        }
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
                            width == Int.MAX_VALUE || height == Int.MAX_VALUE) {
                            if (!inset.loggedBounds) {
                                inset.loggedBounds = true
                                BilibiliLog.i("Compose inset skipped bounds=$width x $height host=${host.width} x ${host.height}")
                            }
                            return
                        }
                        if (!inset.loggedMeasure) {
                            inset.loggedMeasure = true
                            BilibiliLog.i("Compose inset measured policy=${policy.name} top=${inset.top}")
                        }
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
            installRefreshIndicators(loader)
            BilibiliLog.i("Compose inset hooks ready")
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            BilibiliLog.i("Compose inset hooks unavailable: $it")
            android.util.Log.w("LiquidTabTopBar", "Compose scroll-inset contract unavailable", it)
        }
    }

    fun isApplied(view: View, top: Int): Boolean = hosts[view]?.let { it.active && it.top == top } == true

    private fun installRefreshIndicators(loader: ClassLoader) {
        runCatching {
            val modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", loader)
            val composer = XposedHelpers.findClass("androidx.compose.runtime.Composer", loader)
            val type = XposedHelpers.findClass("com.bilibili.ogv.kmm.operation.page.h", loader)
            val indicator = type.declaredMethods.single {
                val p = it.parameterTypes
                it.name == "a" && it.returnType == Void.TYPE && p.size == 5 &&
                    p[0] == java.lang.Boolean.TYPE && p[1].name == "androidx.compose.material3.pulltorefresh.b" &&
                    p[2] == modifier && p[3] == composer && p[4] == Integer.TYPE
            }
            val offset = XposedHelpers.findClass("androidx.compose.foundation.layout.OffsetKt", loader)
                .getDeclaredMethod("offset-VpY3zN4", modifier, java.lang.Float.TYPE, java.lang.Float.TYPE)
            val applier = composer.getMethod("getApplier")
            val current = applier.returnType.getMethod("getCurrent")
            val owner = XposedHelpers.findClass("androidx.compose.ui.node.LayoutNode", loader)
                .getDeclaredField("p").apply { isAccessible = true }
            // The restart lambda captures the modified argument. Always apply
            // the current inset to the original chain, even across restarts.
            val shifted = mutableListOf<Pair<WeakReference<Any>, WeakReference<Any>>>()
            XposedBridge.hookMethod(indicator, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val input = param.args[2] ?: return
                    shifted.removeAll { it.first.get() == null }
                    val original = shifted.firstOrNull { it.first.get() === input }?.second?.get() ?: input
                    val node = current.invoke(applier.invoke(param.args[3]))
                    val view = if (owner.declaringClass.isInstance(node)) owner.get(node) as? View else null
                    val inset = generateSequence(view) { it.parent as? View }.mapNotNull { hosts[it] }.firstOrNull()
                    val top = inset?.takeIf { it.active }?.top ?: 0
                    if (top > 0 && view != null) {
                        val result = offset.invoke(null, original, 0f, top / view.resources.displayMetrics.density) ?: return
                        shifted.add(WeakReference(result) to WeakReference(original))
                        param.args[2] = result
                    } else if (original !== input) param.args[2] = original else return
                    // Ask Compose to compare the changed Modifier, even if the
                    // caller supplied a cached stability mask.
                    param.args[4] = (param.args[4] as Int) and 3072.inv()
                }
            })
            BilibiliLog.i("Compose OGV refresh indicator offset installed")
        }.onFailure { BilibiliLog.i("Compose OGV refresh indicator unavailable: $it") }
    }

    fun set(view: View, top: Int) {
        if (!supported) return
        val inset = hosts.getOrPut(view) { Inset(view) }
        if (inset.top == top) return
        inset.top = top
        BilibiliLog.i("Compose inset set top=$top size=${view.width} x ${view.height}")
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
                        // The four-argument requestRemeasure moved from B to A;
                        // a three-argument B in newer Compose requests placement.
                        val remeasure = child.javaClass.methods.firstOrNull { method ->
                            method.name in setOf("B", "A") && method.parameterTypes.size == 4 &&
                                method.parameterTypes[0].isInstance(node) &&
                                method.parameterTypes.drop(1).all { it == java.lang.Boolean.TYPE }
                        } ?: error("Compose remeasure contract unavailable")
                        remeasure.invoke(child, node, false, true, true)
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
