package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * This module is shrunk with -adaptclassstrings: a literal that looks like a
 * Compose class name is rewritten to the module's own obfuscated name (e.g.
 * TextKt -> al2). Build the names at runtime so the host's real classes are
 * resolved instead of a stub from the module dex.
 */
private fun composeClass(vararg parts: String): String = parts.joinToString(".")

/** Applies the current glass palette to the home SearchBox's native Text. */
internal object BilibiliHomeKeywordContrast {
    private const val HOME_ROW_ID = "top_bar_collapsible"
    private const val COMPOSER = "androidx.compose.runtime.Composer"
    private const val COMPOSITION_LOCAL = "androidx.compose.runtime.CompositionLocal"
    private const val LOCAL_VIEW = "androidx.compose.ui.platform.AndroidCompositionLocals_androidKt"
    private var state: PaletteState? = null
    private var installAttempts = 0

    private data class TextContract(
        val method: Method, val composerIndex: Int, val colorIndex: Int,
        val changedIndex: Int, val staticIndex: Int,
    )

    private data class ComposeHelpers(
        val consume: Method, val locals: List<Any>,
        val resolved: java.util.concurrent.atomic.AtomicReference<Any?> =
            java.util.concurrent.atomic.AtomicReference(),
    )

    fun update(row: View, dark: Boolean?) {
        // Installing at handleLoadPackage can lose a race with a lazily loaded
        // Compose dex. Retry from the first row that actually needs the palette.
        if (state == null && installAttempts < 6) {
            installAttempts++
            runCatching { row.context.classLoader?.let(::install) }
        }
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
            val intType = Int::class.javaPrimitiveType
            val longType = Long::class.javaPrimitiveType
            // The host ships Compose in more than one dex. Comparing Class
            // objects resolved from different lookups is unreliable, so match
            // the compiled layout by name and resolve every helper through the
            // ClassLoader that defined the matched Composer parameter.
            val textClass = Class.forName(
                composeClass("androidx", "compose", "material3", "TextKt"), false, loader,
            )
            val declared = textClass.declaredMethods
            // R8 can rename both the file class (9.19 resolves this name to
            // "al2") and the Text-* methods. The compiled parameter layout is
            // the only stable contract, so never filter on method names.
            val candidates = declared.filter { method ->
                java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE && method.parameterTypes.size >= 6
            }
            val contracts = candidates.mapNotNull { method ->
                val types = method.parameterTypes
                if (types[0].name != "java.lang.String") return@mapNotNull null
                val composerIndex = types.indexOfFirst { it.name == COMPOSER }
                if (composerIndex < 3) return@mapNotNull null
                // Color is an inline value class compiled to a primitive long;
                // it is the first long in every String overload.
                val colorIndex = types.indexOfFirst { it == longType }
                if (colorIndex < 0 || colorIndex >= composerIndex) return@mapNotNull null
                if (types.getOrNull(composerIndex + 1) != intType ||
                    types.getOrNull(composerIndex + 3) != intType) return@mapNotNull null
                TextContract(method, composerIndex, colorIndex, composerIndex + 1, composerIndex + 3)
            }
            if (contracts.isEmpty()) {
                declared.filter { it.parameterTypes.any { type -> type.name == COMPOSER } }
                    .take(3).forEach { method ->
                    }
                error("Material3 Text composable not found")
            }
            val primaryLoader = contracts.first().method
                .parameterTypes[contracts.first().composerIndex].classLoader ?: loader
            val palette = PaletteState(primaryLoader)
            val helpers = mutableMapOf<ClassLoader, ComposeHelpers>()
            val hits = AtomicInteger()
            var hooked = 0
            for (contract in contracts) {
                val composerClass = contract.method.parameterTypes[contract.composerIndex]
                val ownerLoader = composerClass.classLoader ?: loader
                val helper = helpers.getOrPut(ownerLoader) {
                    val localType = Class.forName(COMPOSITION_LOCAL, false, ownerLoader)
                    val localsClass = Class.forName(LOCAL_VIEW, false, ownerLoader)
                    // 9.19 renames this holder and its getLocalView accessor.
                    // The static CompositionLocal fields survive; pick the one
                    // whose consumed value is an android.view.View at runtime.
                    val locals = localsClass.declaredFields.filter { field ->
                        java.lang.reflect.Modifier.isStatic(field.modifiers) &&
                            localType.isAssignableFrom(field.type)
                    }.mapNotNull { field ->
                        runCatching { field.isAccessible = true; field.get(null) }.getOrNull()
                    }
                    ComposeHelpers(composerClass.getMethod("consume", localType), locals)
                }
                runCatching {
                    XposedBridge.hookMethod(contract.method, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val composer = param.args[contract.composerIndex]
                            val local = helper.resolved.get() ?: helper.locals.firstOrNull { candidate ->
                                runCatching { helper.consume.invoke(composer, candidate) }.getOrNull() is View
                            }?.also(helper.resolved::set) ?: return
                            val foreground = runCatching {
                                val view = helper.consume.invoke(composer, local) as? View ?: return
                                val id = view.biliId(HOME_ROW_ID)
                                if (id == View.NO_ID) return
                                val row = generateSequence(view) { it.parent as? View }
                                    .firstOrNull { it.id == id } ?: return
                                palette.get(row)
                            }.getOrNull() ?: return
                            // Compose sRGB colors store the ARGB value in the high word.
                            param.args[contract.colorIndex] = foreground.toLong() shl 32
                            // Let Text re-check the color when its caller's theme did
                            // not change. Both the compare bits and the caller's
                            // static marker must be cleared.
                            param.args[contract.changedIndex] =
                                (param.args[contract.changedIndex] as Int) and (7 shl 7).inv()
                            param.args[contract.staticIndex] =
                                (param.args[contract.staticIndex] as Int) and (1 shl 2).inv()
                        }
                    })
                    hooked++
                }.onFailure {
                }
            }
            if (hooked == 0) error("no Material3 Text overload hooked")
            installAttempts = 6
            state = palette
        }
    }

    private class PaletteState(loader: ClassLoader) {
        private val states = WeakHashMap<View, Any>()
        private val stateType = Class.forName(
            composeClass("androidx", "compose", "runtime", "MutableState"), false, loader,
        )
        private val policy = Class.forName(
            composeClass("androidx", "compose", "runtime", "SnapshotMutationPolicy"), false, loader,
        )
        private val snapshot = Class.forName(
            composeClass("androidx", "compose", "runtime", "SnapshotStateKt"), false, loader,
        )
        // Accessor names are obfuscated too; match the compiled signatures.
        private val create = snapshot.declaredMethods.firstOrNull { method ->
            val types = method.parameterTypes
            java.lang.reflect.Modifier.isStatic(method.modifiers) && types.size == 4 &&
                types[0] == Any::class.java && policy.isAssignableFrom(types[1]) &&
                types[2] == Int::class.javaPrimitiveType && types[3] == Any::class.java
        } ?: error("mutableStateOf default not found")
        private val read = stateType.methods.firstOrNull { method ->
            method.parameterTypes.isEmpty() && method.returnType == Any::class.java
        } ?: error("State.getValue not found")
        private val write = stateType.methods.firstOrNull { method ->
            method.parameterTypes.contentEquals(arrayOf(Any::class.java)) &&
                method.returnType == Void.TYPE
        } ?: error("MutableState.setValue not found")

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
