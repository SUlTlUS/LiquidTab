package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * This module is shrunk with -adaptclassstrings: a literal that looks like a
 * Compose class name is rewritten to the module's own obfuscated name (e.g.
 * TextKt -> kr2, CompositionLocal -> nu, AndroidComposeView -> r3).
 * Build the names at runtime so the host's real classes are resolved instead of
 * a stub from the module dex.
 */
internal fun composeClass(vararg parts: String): String = parts.joinToString(".")

/** Applies the current glass palette to the home SearchBox's native Text. */
internal object BilibiliHomeKeywordContrast {
    private const val HOME_ROW_ID = "top_bar_collapsible"
    private val COMPOSER = composeClass("androidx", "compose", "runtime", "Composer")
    private val COMPOSITION_LOCAL = composeClass("androidx", "compose", "runtime", "CompositionLocal")
    private val LOCAL_VIEW = composeClass("androidx", "compose", "ui", "platform", "AndroidCompositionLocals_androidKt")
    private val ANNOTATED_STRING = composeClass("androidx", "compose", "ui", "text", "AnnotatedString")
    private data class RowCache(
        val version: Int,
        val parent: WeakReference<View>?,
        val row: WeakReference<View>?,
    )

    private val observedTexts = WeakHashMap<View, String>()
    private val resolvedRows = WeakHashMap<View, RowCache>()
    @Volatile var onKeywordChanged: ((View) -> Unit)? = null
    @Volatile private var state: PaletteState? = null
    private var installAttempts = 0

    val isReady: Boolean get() = state != null

    internal data class TextContract(
        val method: Method,
        val composerIndex: Int,
        val colorIndex: Int,
        val changedIndex: Int,
        val defaultIndex: Int,
    )

    private data class ComposeHelpers(
        val consume: Method,
        val locals: List<Any>,
        val resolved: java.util.concurrent.atomic.AtomicReference<Any?> =
            java.util.concurrent.atomic.AtomicReference(),
    )

    internal fun matchTextContract(
        method: Method,
        composerName: String = COMPOSER,
        annotatedStringName: String = ANNOTATED_STRING,
    ): TextContract? {
        if (!Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE) return null
        val types = method.parameterTypes
        if (types.size < 6) return null
        val firstName = types[0].name
        if (firstName != "java.lang.String" && firstName != annotatedStringName) return null
        val composerIndex = types.indexOfFirst { it.name == composerName }
        if (composerIndex < 3) return null
        // Color is an inline value class compiled to a primitive long at index 2;
        // overloads with a leading ColorProducer place fontSize: Long later instead.
        if (types[2] != Long::class.javaPrimitiveType) return null
        val colorIndex = 2
        if (types.lastIndex < composerIndex + 2) return null
        val intType = Int::class.javaPrimitiveType
        for (index in (composerIndex + 1)..types.lastIndex) {
            if (types[index] != intType) return null
        }
        return TextContract(method, composerIndex, colorIndex, composerIndex + 1, types.lastIndex)
    }

    internal fun resolveComposeTextColor(
        rawColor: Long,
        defaultMask: Int,
        colorIndex: Int,
        dark: Boolean,
    ): Long? {
        val usesDefault = (defaultMask and (1 shl colorIndex)) != 0
        val isUnspecified = rawColor == 16L
        if (!usesDefault && !isUnspecified && (rawColor and 0x3fL) == 0L) {
            val argb = (rawColor ushr 32).toInt()
            if ((argb ushr 24) == 0) return null
            val red = (argb ushr 16) and 0xff
            val green = (argb ushr 8) and 0xff
            val blue = argb and 0xff
            if (maxOf(red, green, blue) - minOf(red, green, blue) > 32) return null
        }
        val target = if (dark) BilibiliVisualPolicy.DARK_FOREGROUND else BilibiliVisualPolicy.LIGHT_FOREGROUND
        return (target.toLong() and 0xffffffffL) shl 32
    }

    fun update(row: View, dark: Boolean?) {
        if (dark == null) observedTexts.remove(row)
        // Installing at handleLoadPackage can lose a race with a lazily loaded
        // Compose dex. Retry from the first row that actually needs the palette.
        if (state == null && installAttempts < 6) {
            installAttempts++
            runCatching { row.context.classLoader?.let(::install) }
        }
        val palette = state ?: return
        runCatching { palette.set(row, dark) }
    }

    fun install(loader: ClassLoader) {
        if (state != null) return
        runCatching {
            val textClasses = listOfNotNull(
                Class.forName(
                    composeClass("androidx", "compose", "material3", "TextKt"),
                    false,
                    loader,
                ),
                runCatching {
                    Class.forName(
                        composeClass("androidx", "compose", "material", "TextKt"),
                        false,
                        loader,
                    )
                }.getOrNull(),
            )
            // R8 can rename both the file class (e.g. TextKt) and Text-* methods.
            // Match the compiled parameter layout instead of filtering method names.
            val contracts = textClasses.flatMap { textClass ->
                textClass.declaredMethods.mapNotNull { method -> matchTextContract(method) }
            }
            if (contracts.isEmpty()) error("Material Text composable not found")
            val primaryLoader = contracts.first().method
                .parameterTypes[contracts.first().composerIndex].classLoader ?: loader
            val palette = PaletteState(primaryLoader)
            val helpers = mutableMapOf<ClassLoader, ComposeHelpers>()
            var hooked = 0
            for (contract in contracts) {
                val composerClass = contract.method.parameterTypes[contract.composerIndex]
                val ownerLoader = composerClass.classLoader ?: loader
                val helper = helpers.getOrPut(ownerLoader) {
                    val localType = Class.forName(COMPOSITION_LOCAL, false, ownerLoader)
                    val localsClass = Class.forName(LOCAL_VIEW, false, ownerLoader)
                    val consume = runCatching {
                        composerClass.getMethod("consume", localType)
                    }.getOrNull() ?: composerClass.methods.firstOrNull { method ->
                        method.parameterTypes.size == 1 &&
                            localType.isAssignableFrom(method.parameterTypes[0]) &&
                            method.returnType == Any::class.java
                    } ?: error("Composer.consume not found")
                    // Prefer the public getLocalView accessor so Compose doesn't
                    // subscribe Text to unrelated CompositionLocals; fall back
                    // to static fields on obfuscated builds where accessors vary.
                    val directLocal = runCatching {
                        localsClass.getDeclaredMethod("getLocalView").apply { isAccessible = true }.invoke(null)
                    }.getOrNull()
                    val fieldLocals = localsClass.declaredFields.filter { field ->
                        Modifier.isStatic(field.modifiers) &&
                            localType.isAssignableFrom(field.type)
                    }.mapNotNull { field ->
                        runCatching { field.isAccessible = true; field.get(null) }.getOrNull()
                    }
                    val locals = buildList {
                        if (directLocal != null) add(directLocal)
                        for (candidate in fieldLocals) {
                            if (none { it === candidate }) add(candidate)
                        }
                    }
                    ComposeHelpers(consume, locals)
                }
                runCatching {
                    XposedBridge.hookMethod(contract.method, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (palette.isEmpty()) return
                            val composer = param.args[contract.composerIndex]
                            val local = helper.resolved.get() ?: helper.locals.firstOrNull { candidate ->
                                runCatching { helper.consume.invoke(composer, candidate) }.getOrNull() is View
                            }?.also(helper.resolved::set) ?: return
                            val (row, dark) = runCatching {
                                val view = helper.consume.invoke(composer, local) as? View ?: return
                                val parent = view.parent as? View
                                val cached = resolvedRows[view]
                                val version = palette.version
                                val resolvedRow = if (cached != null && cached.version == version && cached.parent?.get() === parent) {
                                    cached.row?.get()?.takeIf { palette.hasRow(it) } ?: return
                                } else {
                                    val id = view.biliId(HOME_ROW_ID)
                                    var cur: View? = view
                                    var found: View? = null
                                    while (cur != null) {
                                        if (palette.hasRow(cur) || (id != View.NO_ID && cur.id == id)) {
                                            found = cur
                                            break
                                        }
                                        cur = cur.parent as? View
                                    }
                                    resolvedRows[view] = RowCache(
                                        version,
                                        parent?.let(::WeakReference),
                                        found?.let(::WeakReference),
                                    )
                                    found ?: return
                                }
                                palette.get(resolvedRow)?.let { resolvedRow to it }
                            }.getOrNull() ?: return
                            val rawText = param.args.getOrNull(0)?.toString()?.trim()
                            if (!rawText.isNullOrEmpty() && observedTexts.put(row, rawText) != rawText) {
                                onKeywordChanged?.invoke(row)
                            }
                            val rawColor = param.args[contract.colorIndex] as? Long ?: return
                            val defaultMask = param.args[contract.defaultIndex] as? Int ?: return
                            val nextColor = resolveComposeTextColor(
                                rawColor = rawColor,
                                defaultMask = defaultMask,
                                colorIndex = contract.colorIndex,
                                dark = dark,
                            ) ?: return
                            param.args[contract.colorIndex] = nextColor
                            // Let Text re-check the color when its caller's theme did
                            // not change. Both the $changed bits and the caller's
                            // $default bit for colorIndex must be cleared.
                            val changed = param.args[contract.changedIndex] as? Int ?: return
                            param.args[contract.changedIndex] =
                                changed and (7 shl (contract.colorIndex * 3 + 1)).inv()
                            param.args[contract.defaultIndex] =
                                defaultMask and (1 shl contract.colorIndex).inv()
                        }
                    })
                    hooked++
                }.onFailure {
                    XposedBridge.log("[LiquidTab][TopBar] hook Text overload failed (${contract.method}): $it")
                }
            }
            if (hooked == 0) error("no Material Text overload hooked")
            installAttempts = 6
            state = palette
            XposedBridge.log("[LiquidTab][TopBar] home keyword contrast ready: hooked=$hooked")
        }.onFailure {
            XposedBridge.log("[LiquidTab][TopBar] home keyword contrast unavailable: $it")
        }
    }

    private class PaletteState(loader: ClassLoader) {
        private val states = WeakHashMap<View, Any>()
        @Volatile var version = 0
            private set
        private val stateType = Class.forName(
            composeClass("androidx", "compose", "runtime", "MutableState"), false, loader,
        )
        private val policy = Class.forName(
            composeClass("androidx", "compose", "runtime", "SnapshotMutationPolicy"), false, loader,
        )
        private val create = findMutableStateDefault(loader)
        private val read = stateType.methods.firstOrNull { method ->
            method.name == "getValue" && method.parameterTypes.isEmpty()
        } ?: stateType.methods.firstOrNull { method ->
            method.parameterTypes.isEmpty() && method.returnType == Any::class.java
        } ?: error("State.getValue not found")
        private val write = stateType.methods.firstOrNull { method ->
            method.parameterTypes.contentEquals(arrayOf(Any::class.java)) &&
                method.returnType == Void.TYPE
        } ?: error("MutableState.setValue not found")

        private fun findMutableStateDefault(loader: ClassLoader): Method {
            val candidates = listOfNotNull(
                runCatching {
                    Class.forName(
                        composeClass("androidx", "compose", "runtime", "SnapshotStateKt"),
                        false,
                        loader,
                    )
                }.getOrNull(),
                runCatching {
                    Class.forName(
                        composeClass("androidx", "compose", "runtime", "SnapshotStateKt__SnapshotStateKt"),
                        false,
                        loader,
                    )
                }.getOrNull(),
            )
            for (snapshot in candidates) {
                val match = snapshot.declaredMethods.firstOrNull { method ->
                    val types = method.parameterTypes
                    Modifier.isStatic(method.modifiers) && types.size == 4 &&
                        types[0] == Any::class.java && policy.isAssignableFrom(types[1]) &&
                        types[2] == Int::class.javaPrimitiveType && types[3] == Any::class.java
                }
                if (match != null) return match
            }
            error("mutableStateOf default not found")
        }

        private fun forRow(row: View): Any = states.getOrPut(row) {
            version++
            checkNotNull(create.invoke(null, null, null, 2, null))
        }

        fun isEmpty(): Boolean = states.isEmpty()

        fun hasRow(row: View): Boolean = states.containsKey(row)

        // Reading the host's state from the keyword composition schedules a
        // recompose on module palette changes, even when the keyword is static.
        fun get(row: View): Boolean? = read.invoke(forRow(row)) as? Boolean

        fun set(row: View, dark: Boolean?) {
            val entry = if (dark == null) states[row] ?: return else forRow(row)
            write.invoke(entry, dark)
        }
    }
}
