package io.github.offlineglass.hook.adapters.netease

import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Resolve in the live Activity loader; plans never survive a process/app update. */
internal class NeteaseNavigationBridge private constructor(private val navigation: ViewGroup, private val plan: Plan) {
    data class Tab(val view: View, val code: String)
    fun count() = (plan.count.invoke(navigation) as Number).toInt()
    fun selected() = (plan.selected.invoke(navigation) as Number).toInt()
    fun tab(index: Int): Tab? {
        val model = plan.tabAt.invoke(navigation, index) ?: return null
        return Tab(plan.view.invoke(model) as? View ?: return null, plan.code.invoke(model) as String)
    }
    fun select(index: Int) {
        val model = plan.tabAt.invoke(navigation, index) ?: return
        plan.click.invoke(model, plan.clickAction)
    }

    internal data class Plan(val count: Method, val selected: Method, val tabAt: Method,
        val view: Method, val code: Method, val click: Method, val clickAction: Any) {
        companion object {
            fun resolve(type: Class<*>): Plan {
                val count = type.getMethod("getTabCount").also { require(it.returnType == Int::class.javaPrimitiveType) }
                val selected = type.getMethod("getSelectedTabPosition").also { require(it.returnType == Int::class.javaPrimitiveType) }
                data class Model(val view: Method, val code: Method, val click: Method, val action: Any)
                fun model(candidate: Class<*>): Model? = runCatching {
                    if (candidate.isPrimitive || candidate == String::class.java) return@runCatching null
                    val methods = candidate.methods.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }
                    fun getter(candidates: List<Method>, names: List<String>): Method? =
                        names.firstNotNullOfOrNull { name -> candidates.singleOrNull { it.name == name } }
                            ?: candidates.singleOrNull()
                    val view = getter(methods.filter { it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType) },
                        listOf("getTabView", "h")) ?: return@runCatching null
                    val code = getter(methods.filter { it.parameterCount == 0 && it.returnType == String::class.java && it.declaringClass != Any::class.java },
                        listOf("getTabCode", "j")) ?: return@runCatching null
                    val actions = methods.mapNotNull { method ->
                        if (method.parameterCount != 1 || method.returnType != Void.TYPE) return@mapNotNull null
                        val action = method.parameterTypes[0].enumConstants?.singleOrNull { (it as Enum<*>).name == "TAB_CLICK" }
                            ?: return@mapNotNull null
                        method to action
                    }
                    val action = actions.singleOrNull { it.first.name == "l" } ?: actions.singleOrNull() ?: return@runCatching null
                    Model(view, code, action.first, action.second)
                }.getOrNull()
                val candidates = type.methods.filter { !Modifier.isStatic(it.modifiers) && it.parameterTypes.toList() == listOf(Int::class.javaPrimitiveType) }
                    .mapNotNull { method -> model(method.returnType)?.let { method to it } }
                val resolved = listOf("getTabAt", "k").firstNotNullOfOrNull { name -> candidates.singleOrNull { it.first.name == name } }
                    ?: candidates.singleOrNull() ?: error("No unambiguous native tab model/action contract")
                return Plan(count, selected, resolved.first, resolved.second.view, resolved.second.code,
                    resolved.second.click, resolved.second.action).also { plan ->
                    listOf(plan.count, plan.selected, plan.tabAt, plan.view, plan.code, plan.click).forEach { it.isAccessible = true }
                }
            }
        }
    }

    companion object {
        private val plans = HashMap<Class<*>, Result<Plan>>()
        private val reported = HashSet<Class<*>>()
        fun create(navigation: ViewGroup): NeteaseNavigationBridge? {
            val type = navigation.javaClass
            val result = plans.getOrPut(type) { runCatching { Plan.resolve(type) } }
            val plan = result.getOrElse {
                if (reported.add(type)) XposedBridge.log("[LiquidTab][AutoCompat] native navigation retained: $it")
                return null
            }
            return runCatching {
                val bridge = NeteaseNavigationBridge(navigation, plan)
                val count = bridge.count()
                if (count !in 2..6) return null // Native tabs may not be populated yet; retry on the next scan.
                val tabs = (0 until count).map { bridge.tab(it) ?: return null }
                require(tabs.all { it.code.isNotBlank() } && tabs.map { it.code }.distinct().size == count)
                if (reported.add(type)) {
                    val version = runCatching {
                        navigation.context.packageManager.getPackageInfo(navigation.context.packageName, 0).longVersionCode
                    }.getOrNull()
                    XposedBridge.log("[LiquidTab][AutoCompat] version=$version navigation=${type.name} tab=${plan.tabAt.name} view=${plan.view.name} code=${plan.code.name} click=${plan.click.name}")
                }
                bridge
            }.getOrElse {
                if (reported.add(type)) XposedBridge.log("[LiquidTab][AutoCompat] native navigation retained: $it")
                null
            }
        }
    }
}
