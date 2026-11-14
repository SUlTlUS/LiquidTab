package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Applies the current glass palette to the home SearchBox's native Text. */
internal object BilibiliHomeKeywordContrast {
    private const val HOME_ROW_ID = "top_bar_collapsible"
    private var state: PaletteState? = null

    fun update(row: View, dark: Boolean?) {
        val palette = state ?: return
        val color = when (dark) {
            true -> BilibiliVisualPolicy.DARK_FOREGROUND
            false -> BilibiliVisualPolicy.LIGHT_FOREGROUND
            null -> null
        }
        runCatching { palette.set(row, color) }
    }

    fun install(loader: ClassLoader) {
        if (state != null) return
        runCatching {
            val composer = Class.forName("androidx.compose.runtime.Composer", false, loader)
            val callback = Class.forName("kotlin.jvm.functions.Function1", false, loader)
            val searchBox = findSearchBoxMethod(loader, composer, callback)
            val text = Class.forName("androidx.compose.material3.TextKt", false, loader)
                .declaredMethods.firstOrNull { method ->
                    val args = method.parameterTypes
                    method.name.startsWith("Text-") && args.size == 22 &&
                        args[0] == String::class.java && args[2] == Long::class.javaPrimitiveType &&
                        args[18] == composer && args[19] == Int::class.javaPrimitiveType
                } ?: error("Material3 Text composable not found")
            val localType = Class.forName("androidx.compose.runtime.CompositionLocal", false, loader)
            val consume = composer.getMethod("consume", localType)
            val localView = Class.forName("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt", false, loader)
                .getDeclaredMethod("getLocalView").invoke(null)
            val palette = PaletteState(loader)
            val searchDepth = ThreadLocal<Int>()
            val searchHook = XposedBridge.hookMethod(searchBox, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    searchDepth.set((searchDepth.get() ?: 0) + 1)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val depth = searchDepth.get() ?: return
                    if (depth == 1) searchDepth.remove() else searchDepth.set(depth - 1)
                }
            })
            try {
                XposedBridge.hookMethod(text, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (searchDepth.get() == null) return
                        val foreground = runCatching {
                            val view = consume.invoke(param.args[18], localView) as? View ?: return
                            val id = view.biliId(HOME_ROW_ID)
                            if (id == View.NO_ID) return
                            val row = generateSequence(view) { it.parent as? View }.firstOrNull { it.id == id } ?: return
                            palette.get(row)
                        }.getOrNull() ?: return
                        // Compose sRGB colors store the ARGB value in the high word.
                        param.args[2] = foreground.toLong() shl 32
                        // Let Text re-check the color when its caller's theme did
                        // not change. Two marks must be cleared: the compare bits
                        // (args[19] bits 7-8 for the color parameter) AND the
                        // caller's static marker (args[21] bit 2) -- a static mark
                        // short-circuits the compare and would silently ignore
                        // the substituted color.
                        param.args[19] = (param.args[19] as Int) and (7 shl 7).inv()
                        param.args[21] = (param.args[21] as Int) and (1 shl 2).inv()
                    }
                })
            } catch (error: Throwable) {
                searchHook.unhook()
                throw error
            }
            state = palette
        }.onFailure { XposedBridge.log("[LiquidTab][TopBar] home keyword color unavailable: $it") }
    }

    /**
     * The host's search-box composable is `static void b(String, Color,
     * Function1, Composer, int)`. Color is an inline value class, so the
     * compiled parameter is a primitive long, and the obfuscated class name
     * changes between host releases. Resolve the method by signature over the
     * short class names of the home widget packages instead.
     */
    private fun findSearchBoxMethod(loader: ClassLoader, composer: Class<*>, callback: Class<*>): Method {
        val signature = arrayOf(
            String::class.java, Long::class.javaPrimitiveType!!, callback,
            composer, Int::class.javaPrimitiveType!!,
        )
        val packages = listOf(
            "tv.danmaku.bili.khome.widget.topbar",
            "tv.danmaku.bili.khome.widget",
        )
        val names = ('a'..'z').map(Char::toString) +
            ('a'..'z').flatMap { first -> ('a'..'z').map { "$first$it" } }
        for (pkg in packages) for (name in names) {
            val type = runCatching { Class.forName("$pkg.$name", false, loader) }.getOrNull() ?: continue
            val match = type.declaredMethods.firstOrNull { method ->
                Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
                    method.parameterTypes.contentEquals(signature)
            }
            if (match != null) {
                XposedBridge.log("[LiquidTab][TopBar] home keyword composable resolved: ${type.name}")
                return match
            }
        }
        error("search box composable not found in ${packages.first()}")
    }

    private class PaletteState(loader: ClassLoader) {
        private val states = WeakHashMap<View, Any>()
        private val stateType = Class.forName("androidx.compose.runtime.MutableState", false, loader)
        private val policy = Class.forName("androidx.compose.runtime.SnapshotMutationPolicy", false, loader)
        private val create = Class.forName("androidx.compose.runtime.SnapshotStateKt", false, loader)
            .getMethod("mutableStateOf\$default", Any::class.java, policy, Int::class.javaPrimitiveType, Any::class.java)
        private val read = stateType.getMethod("getValue")
        private val write = stateType.getMethod("setValue", Any::class.java)

        private fun forRow(row: View): Any = states.getOrPut(row) { checkNotNull(create.invoke(null, null, null, 2, null)) }

        // Reading the host's state from the keyword composition schedules a
        // recompose on module palette changes, even when the keyword is static.
        fun get(row: View): Int? = read.invoke(forRow(row)) as? Int

        fun set(row: View, color: Int?) {
            val entry = if (color == null) states[row] ?: return else forRow(row)
            write.invoke(entry, color)
        }
    }
}
