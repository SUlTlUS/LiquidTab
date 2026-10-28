package io.github.offlineglass.hook.adapters.bilibili

import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Proxy

/** Resolve default methods on their declaring interface, never on an obfuscated implementor. */
internal class BilibiliReplyLayout(private val loader: ClassLoader) {
    private fun type(name: String) = Class.forName(name, false, loader)
    private val function = type("kotlin.jvm.functions.Function1")
    private val unit = type("kotlin.Unit").getField("INSTANCE").get(null)
    private val constraints = type("androidx.compose.ui.unit.Constraints")
    private val maxWidth = constraints.getMethod("getMaxWidth-impl", java.lang.Long.TYPE)
    private val maxHeight = constraints.getMethod("getMaxHeight-impl", java.lang.Long.TYPE)
    private val minWidth = constraints.getMethod("getMinWidth-impl", java.lang.Long.TYPE)
    private val pack = type("androidx.compose.ui.unit.ConstraintsKt").getMethod("Constraints",
        Integer.TYPE, Integer.TYPE, Integer.TYPE, Integer.TYPE)
    private val measure = type("androidx.compose.ui.layout.Measurable").getMethod("measure-BRTryo0", java.lang.Long.TYPE)
    private val placeable = type("androidx.compose.ui.layout.Placeable")
    private val getHeight = placeable.getMethod("getHeight")
    private val place = type("androidx.compose.ui.layout.Placeable\$PlacementScope").getMethod("placeRelative",
        placeable, Integer.TYPE, Integer.TYPE, java.lang.Float.TYPE)
    private val layout = type("androidx.compose.ui.layout.MeasureScope").getMethod("layout",
        Integer.TYPE, Integer.TYPE, Map::class.java, function)
    private val checked = mutableMapOf<Class<*>, Boolean>()
    private var logged = false

    private fun placement(action: (Any) -> Unit): Any = Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, args ->
        when (method.name) {
            "invoke" -> { args?.firstOrNull()?.let(action); unit }
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "LiquidTab native reply placement"
            else -> null
        }
    }

    fun measure(scope: Any, children: List<*>, packed: Long): Any? {
        val width = maxWidth.invoke(null, packed) as Int
        val height = maxHeight.invoke(null, packed) as Int
        if (width == Int.MAX_VALUE || height == Int.MAX_VALUE) return null
        // Preflight before touching any Measurable. Failure can still safely
        // delegate to the original policy without measuring a child twice.
        if (!checked.getOrPut(scope.javaClass) {
            runCatching { layout.invoke(scope, 0, 0, emptyMap<Any, Any>(), placement {}) }
                .onFailure { XposedBridge.log("[LiquidTab][CommentInput] reply interface unavailable: $it") }.isSuccess
        }) return null
        val minimumWidth = minWidth.invoke(null, packed) as Int
        fun child(index: Int, min: Int, max: Int): Any = measure.invoke(children[index], pack.invoke(null, minimumWidth, width, min, max))!!
        val header = child(0, 0, height)
        val headerHeight = getHeight.invoke(header) as Int
        val available = (height - headerHeight).coerceAtLeast(0)
        val input = child(2, 0, available)
        val list = BilibiliComposeInsets.withNativePadding(true) { child(1, available, available) }
        val inputHeight = getHeight.invoke(input) as Int
        return layout.invoke(scope, width, height, emptyMap<Any, Any>(), placement { owner ->
            place.invoke(owner, header, 0, 0, 0f)
            place.invoke(owner, list, 0, headerHeight, 0f)
            place.invoke(owner, input, 0, height - inputHeight, 0f)
            if (!logged) {
                logged = true
                XposedBridge.log("[LiquidTab][CommentInput] reply interface placed header=$headerHeight list=$available input=$inputHeight")
            }
        })
    }
}
