package io.github.offlineglass.hook.adapters.mxplayer

import android.view.View
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Known method identities are accepted only when their runtime types still match. */
internal object MxPlayerCapabilities {
    fun theme(type: Class<*>): Pair<Method, Method>? = runCatching {
        val dark = type.getDeclaredMethod("j")
        val factory = type.getDeclaredMethod("b")
        require(dark.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(dark.modifiers))
        require(factory.returnType == type && Modifier.isStatic(factory.modifiers))
        dark.isAccessible = true
        factory.isAccessible = true
        dark to factory
    }.getOrNull()

    fun playGetter(type: Class<*>): Method? = generateSequence(type) { it.superclass }
        .mapNotNull { owner -> runCatching { owner.getDeclaredMethod("e7") }.getOrNull() }
        .firstOrNull { View::class.java.isAssignableFrom(it.returnType) && !Modifier.isStatic(it.modifiers) }
        ?.let { method -> runCatching { method.apply { isAccessible = true } }.getOrNull() }
}
