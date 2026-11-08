package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** Canvas wrappers are class-stable; do not enumerate all DEX fields for every drawn label/frame. */
internal object BilibiliCanvasAccess {
    private val fields = mutableMapOf<Class<*>, Field>()

    fun resolve(scope: Any): Pair<Any, Field> {
        val context = XposedHelpers.callMethod(scope, "getDrawContext")
        val owner = XposedHelpers.callMethod(context, "getCanvas")
        val field = fields.getOrPut(owner.javaClass) {
            owner.javaClass.declaredFields.first {
                !Modifier.isStatic(it.modifiers) && Canvas::class.java.isAssignableFrom(it.type)
            }.apply { isAccessible = true }
        }
        return owner to field
    }
}
