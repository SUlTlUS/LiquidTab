package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object BilibiliBottomGarbContract {
    const val TAB_HOST = "com.bilibili.lib.homepage.widget.TabHost"

    fun updateMethod(frame: Class<*>, garb: Class<*>): Method? = frame.declaredMethods.singleOrNull {
        !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
            it.parameterTypes.contentEquals(arrayOf(garb, Boolean::class.javaPrimitiveType))
    }

    fun slotGarbMethod(frame: Class<*>, garb: Class<*>, tabHost: Class<*>): Method? = frame.declaredFields
        .asSequence()
        .filterNot { Modifier.isStatic(it.modifiers) }
        .map { it.type }
        .distinct()
        .mapNotNull { type ->
            runCatching {
                val methods = type.declaredMethods
                // The factory takes a TabHost slot and returns that same slot type.
                // Match it first to distinguish the bottom renderer from other Garb consumers.
                val buildsTab = methods.any { method ->
                    val params = method.parameterTypes
                    !Modifier.isStatic(method.modifiers) && params.size == 3 &&
                        params[0] == Context::class.java && params[2] == Int::class.javaPrimitiveType &&
                        method.returnType == params[1] && params[1].enclosingClass == tabHost
                }
                if (!buildsTab) return@runCatching null
                methods.singleOrNull {
                    !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                        it.parameterTypes.contentEquals(arrayOf(garb, Int::class.javaPrimitiveType))
                }
            }.getOrNull()
        }
        .singleOrNull()
}
