package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RenderNode
import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** 9.16.1 CMP CommentInputBar: replace only its rounded background modifier. */
internal object BilibiliCommentCompose {
    private val roots = WeakHashMap<View, State>()
    private val fragments = WeakHashMap<Any, WeakReference<View>>()
    private class Scope(val state: State, var attached: Boolean = false)
    private val composing = ThreadLocal<Scope?>()
    private val inputPage = ThreadLocal<State?>()
    private class PageScope(val state: State, var firstColumn: Boolean = true,
        var awaitingList: Boolean = false, var listAttached: Boolean = false, var inHeader: Boolean = false)
    private val composingPage = ThreadLocal<PageScope?>()
    private val drawing = ThreadLocal<Boolean>()
    private var localView: Any? = null

    fun install(loader: ClassLoader) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val fragment = XposedHelpers.findClass("kntr.common.comment.entry.CommentSectionComposeFragment", loader)
            val input = XposedHelpers.findClass("kntr.common.comment.page.ui.b0", loader)
            val page = XposedHelpers.findClass("kntr.common.comment.page.ui.CommentPageKt", loader)
            val inputHost = BilibiliApkContract.resolveClass(loader, listOf(
                "kntr.common.comment.page.ui.R0", "kntr.common.comment.page.ui.S0")) { type ->
                type.declaredMethods.any { it.name == "a" && it.parameterTypes.size == 7 &&
                    it.parameterTypes[0].name == "kntr.common.comment.page.store.PageStore" &&
                    it.parameterTypes[5].name == "androidx.compose.runtime.Composer" }
            }
            val model = XposedHelpers.findClass("kntr.common.comment.page.viewmodel.b", loader)
            val pageStore = model.declaredFields.single {
                it.type.name == "kntr.common.comment.page.store.PageStore"
            }.apply { isAccessible = true }
            val column = XposedHelpers.findClass("androidx.compose.foundation.layout.ColumnKt", loader)
            val box = XposedHelpers.findClass("androidx.compose.foundation.layout.BoxKt", loader)
            val alignmentType = XposedHelpers.findClass("androidx.compose.ui.Alignment", loader)
            val alignment = alignmentType.getField("Companion").get(null)
            val boxPolicy = box.getDeclaredMethod("maybeCachedBoxMeasurePolicy", alignmentType, Boolean::class.javaPrimitiveType)
                .invoke(null, XposedHelpers.callMethod(alignment, "getBottomStart"), false)
            val policyType = XposedHelpers.findClass("androidx.compose.ui.layout.MeasurePolicy", loader)
            val constraintsType = XposedHelpers.findClass("androidx.compose.ui.unit.Constraints", loader)
            val maxWidth = constraintsType.getMethod("getMaxWidth-impl", java.lang.Long.TYPE)
            val maxHeight = constraintsType.getMethod("getMaxHeight-impl", java.lang.Long.TYPE)
            val compositeKey = XposedHelpers.findClass("androidx.compose.runtime.ComposablesKt", loader)
                .getMethod("getCurrentCompositeKeyHashCode", XposedHelpers.findClass("androidx.compose.runtime.Composer", loader), Integer.TYPE)
            val backgrounds = XposedHelpers.findClass("androidx.compose.foundation.BackgroundKt", loader)
            val drawKt = XposedHelpers.findClass("androidx.compose.ui.draw.DrawModifierKt", loader)
            val modifier = XposedHelpers.findClass("androidx.compose.ui.Modifier", loader)
            val function = XposedHelpers.findClass("kotlin.jvm.functions.Function1", loader)
            val function2 = XposedHelpers.findClass("kotlin.jvm.functions.Function2", loader)
            val replyLayout = runCatching { BilibiliReplyLayout(loader) }
                .onFailure { report("reply layout contract unavailable: $it") }.getOrNull()
            val drawWithContent = drawKt.getDeclaredMethod("drawWithContent", modifier, function)
            val emptyModifier = modifier.getField("Companion").get(null)
            val then = modifier.getMethod("then", modifier)
            val unit = XposedHelpers.findClass("kotlin.Unit", loader).getField("INSTANCE").get(null)
            fun drawModifier(native: Any, action: (Any) -> Unit): Any {
                val draw = Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, args ->
                    when (method.name) {
                        "invoke" -> { args?.firstOrNull()?.let(action); unit }
                        "equals" -> proxy === args?.firstOrNull()
                        "hashCode" -> System.identityHashCode(proxy)
                        "toString" -> "LiquidTab native comment drawing"
                        else -> null
                    }
                }
                return then.invoke(drawWithContent.invoke(null, emptyModifier, draw), native)
            }
            localView = XposedHelpers.findClass("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt", loader)
                .getDeclaredMethod("getLocalView").invoke(null)
            hooks += XposedBridge.hookAllMethods(fragment, "onCreateView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val root = param.getResult() as? View ?: return
                    if (!BilibiliApkContract.isTarget(root.context)) return
                    fragments.remove(param.thisObject)?.get()?.let { roots.remove(it)?.dispose() }
                    roots[root] = State(root)
                    fragments[param.thisObject] = WeakReference(root)
                }
            })
            hooks += XposedBridge.hookAllMethods(fragment, "onDestroyView", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    fragments.remove(param.thisObject)?.get()?.let { roots.remove(it)?.dispose() }
                }
            })
            val previous = WeakHashMap<XC_MethodHook.MethodHookParam, Scope?>()
            val previousPages = WeakHashMap<XC_MethodHook.MethodHookParam, PageScope?>()
            val composableLambdas = XposedHelpers.findClass("androidx.compose.runtime.internal.ComposableLambdaKt", loader)
            hooks += XposedBridge.hookAllMethods(composableLambdas, "rememberComposableLambda", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = composingPage.get()?.state ?: return
                    // CommentPage's actual body is independently restartable.
                    // Wrap the stored block, not the returned ComposableLambda:
                    // its own restart scopes would otherwise bypass our scope.
                    if (param.args.firstOrNull() != 1523574891) return
                    val block = param.args.getOrNull(2) ?: return
                    param.args[2] = Proxy.newProxyInstance(loader, arrayOf(function2)) { proxy, method, args ->
                        when (method.name) {
                            "invoke" -> {
                                val previousPage = composingPage.get()
                                composingPage.set(PageScope(state))
                                try { method.invoke(block, *(args ?: emptyArray())) }
                                catch (error: java.lang.reflect.InvocationTargetException) { throw error.targetException }
                                finally { composingPage.set(previousPage) }
                            }
                            "equals" -> proxy === args?.firstOrNull()
                            "hashCode" -> System.identityHashCode(proxy)
                            "toString" -> "LiquidTab restartable native comment page"
                            else -> null
                        }
                    }
                }
            })
            hooks += XposedBridge.hookAllMethods(page, "a", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    previousPages[param] = composingPage.get()
                    val owner = stateFor(param.args.getOrNull(12))
                    val store = param.args.firstOrNull()?.let { ownerModel ->
                        runCatching { pageStore.get(ownerModel) }.getOrNull()
                    }
                    val scope = if (store != null) owner?.pageFor(store)?.let { PageScope(it) } else null
                    scope?.state?.nativeOnly = param.args.getOrNull(3) != null && replyLayout == null
                    composingPage.set(scope?.takeUnless { it.state.nativeOnly })
                    val header = param.args.getOrNull(3)
                    if (scope != null && !scope.state.nativeOnly && header != null) param.args[3] = Proxy.newProxyInstance(loader, arrayOf(function2)) { proxy, method, args ->
                        when (method.name) {
                            "invoke" -> {
                                val current = composingPage.get() ?: scope
                                val wasHeader = current.inHeader
                                current.inHeader = true
                                try { method.invoke(header, *(args ?: emptyArray())) }
                                catch (error: java.lang.reflect.InvocationTargetException) { throw error.targetException }
                                finally { current.inHeader = wasHeader }
                            }
                            "equals" -> proxy === args?.firstOrNull()
                            "hashCode" -> System.identityHashCode(proxy)
                            "toString" -> "LiquidTab original reply header"
                            else -> null
                        }
                    }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    composingPage.set(previousPages.remove(param))
                }
            })
            // R0 receives the same PageStore as CommentPageKt's view model.
            // It can recompose independently of the enclosing page function.
            val previousInputHosts = WeakHashMap<XC_MethodHook.MethodHookParam, State?>()
            hooks += XposedBridge.hookAllMethods(inputHost, "a", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    previousInputHosts[param] = inputPage.get()
                    val owner = stateFor(param.args.getOrNull(5))
                    val store = param.args.firstOrNull()
                    val state = if (store != null) owner?.pageFor(store) else null
                    inputPage.set(state)
                    if (state != null) owner?.activatePage(state)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    inputPage.set(previousInputHosts.remove(param))
                }
            })
            hooks += XposedBridge.hookAllMethods(column, "columnMeasurePolicy", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val scope = composingPage.get()?.takeIf { it.firstColumn && !it.inHeader } ?: return
                    scope.firstColumn = false
                    val native = param.getResult() ?: return
                    // Delegate all measurement and placement to native policies.
                    param.setResult(Proxy.newProxyInstance(loader, arrayOf(policyType)) { proxy, method, args ->
                        when (method.name) {
                            "equals" -> proxy === args?.firstOrNull()
                            "hashCode" -> System.identityHashCode(proxy)
                            "toString" -> "LiquidTab comment list/input overlay"
                            else -> {
                                val children = args?.getOrNull(1) as? List<*>
                                val pageMeasure = method.name.startsWith("measure-") &&
                                    !children.isNullOrEmpty() && scope.state.isPageViewport(
                                        maxWidth.invoke(null, args!![2]) as Int, maxHeight.invoke(null, args[2]) as Int)
                                if (pageMeasure) {
                                    scope.state.nativeOnly = children?.size != 2 && children?.size != 3
                                    if (children?.size == 3 && scope.state.enabled) {
                                        val result = replyLayout?.measure(args[0]!!, children, args[2] as Long)
                                        scope.state.nativeOnly = result == null
                                        if (result != null) return@newProxyInstance result
                                    }
                                }
                                val overlay = pageMeasure && scope.state.enabled && children?.size == 2
                                if (overlay) scope.state.overlayApplied()
                                try { BilibiliComposeInsets.withNativePadding(false) {
                                    method.invoke(if (overlay) boxPolicy else native, *(args ?: emptyArray()))
                                } }
                                catch (error: java.lang.reflect.InvocationTargetException) { throw error.targetException }
                            }
                        }
                    })
                }
            })
            hooks += XposedBridge.hookAllMethods(box, "maybeCachedBoxMeasurePolicy", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val scope = composingPage.get() ?: return
                    if (!scope.firstColumn && !scope.listAttached && !scope.inHeader) scope.awaitingList = true
                }
            })
            val materialize = XposedHelpers.findClass("androidx.compose.ui.ComposedModifierKt", loader)
            hooks += XposedBridge.hookAllMethods(materialize, "materializeModifier", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val scope = composingPage.get()?.takeIf { it.awaitingList && !it.listAttached && !it.inHeader } ?: return
                    val native = param.args.getOrNull(1) ?: return
                    scope.awaitingList = false
                    scope.listAttached = true
                    param.args[1] = drawModifier(native) { scope.state.drawList(it) }
                }
            })
            val dividers = XposedHelpers.findClass("androidx.compose.material3.DividerKt", loader)
            hooks += XposedBridge.hookAllMethods(dividers, "HorizontalDivider-9IZ8Weo", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = composing.get()?.state ?: return
                    param.args[0] = drawModifier(param.args[0] ?: emptyModifier) {
                        if (!state.enabled) XposedHelpers.callMethod(it, "drawContent")
                    }
                    // Native caller sets the default-modifier bit. Clear it so
                    // DividerKt does not replace our modifier with Companion.
                    if (param.args.size > 5) param.args[5] = (param.args[5] as Int) and 1.inv()
                }
            })
            val icons = XposedHelpers.findClass("androidx.compose.material3.IconKt", loader)
            hooks += XposedBridge.hookAllMethods(icons, "Icon-ww6aTOc", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = composing.get()?.state ?: return
                    // CommentInputBar contains exactly one Icon: its native
                    // emoji button. Keep its 44dp Box and original callback.
                    param.args[2] = drawModifier(param.args[2] ?: emptyModifier) { state.draw(it, true, true) }
                }
            })
            hooks += XposedBridge.hookAllMethods(input, "a", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    previous[param] = composing.get()
                    // Raw a(String, nh1.j, boolean, Function1, Modifier, Function0,
                    // boolean, WindowInsets, Composer, int).
                    val composer = param.args.getOrNull(8)
                    val owner = stateFor(composer)
                    val key = runCatching { compositeKey.invoke(null, composer, 0) as Long }.getOrNull()
                    val pageState = inputPage.get() ?: composingPage.get()?.state
                    if (key != null && pageState != null) owner?.inputPages?.set(key, WeakReference(pageState))
                    val state = pageState ?: key?.let { owner?.inputPages?.get(it)?.get() }
                    // Keep modifiers attached while the page is hidden or its
                    // layout is temporarily native; drawing decides per frame.
                    composing.set(state?.let { Scope(it) })
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    composing.set(previous.remove(param))
                }
            })
            hooks += XposedBridge.hookAllMethods(backgrounds, "background-bw27NRU", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val scope = composing.get()?.takeUnless { it.attached } ?: return
                    val shape = param.args.getOrNull(2) ?: return
                    // The outer SECTION_BACKGROUND belongs only to this input
                    // bar; preserve the comment page's own background.
                    val capsule = shape.javaClass.name.contains("RoundedCornerShape")
                    if (!capsule && !shape.javaClass.name.contains("RectangleShape")) return
                    val native = param.getResult() ?: return
                    val draw = Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, args ->
                        when (method.name) {
                            "invoke" -> {
                                args?.firstOrNull()?.let { scope.state.draw(it, capsule) }
                                unit
                            }
                            "equals" -> proxy === args?.firstOrNull()
                            "hashCode" -> System.identityHashCode(proxy)
                            "toString" -> "LiquidTab comment capsule background"
                            else -> null
                        }
                    }
                    val outer = drawWithContent.invoke(null, emptyModifier, draw)
                    param.setResult(then.invoke(outer, native))
                    if (capsule) scope.attached = true
                    report("CMP native input modifier attached capsule=$capsule")
                }
            })
            report("CMP hooks ready")
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            report("CMP contract unavailable: $it")
        }
    }

    private fun stateFor(composer: Any?): State? = runCatching {
        if (composer == null) return@runCatching null
        val view = XposedHelpers.callMethod(composer, "consume", localView) as? View ?: return@runCatching null
        generateSequence(view as View?) { it.parent as? View }.mapNotNull { roots[it] }.firstOrNull()
            ?.takeIf { BilibiliCommentInputHooks.isPortraitPlayback(view) }?.also { it.bind(view) }
    }.getOrNull()

    fun suppressBackground(): Boolean = drawing.get() == true

    private class State(root: View, private val owner: State? = null) {
        var nativeOnly = true
        private val root = WeakReference(root)
        private val pages = WeakHashMap<Any, State>()
        val inputPages = mutableMapOf<Long, WeakReference<State>>()
        private var host = WeakReference<View>(null)
        private var config = HookConfigReader.read(root.context, "tv.danmaku.bili")
        private val canvasMatrix = Matrix()
        private val canvasMatrixValues = FloatArray(9)
        private var glass: BilibiliTopBarGlass? = null
        private var emojiGlass: BilibiliTopBarGlass? = null
        private var emojiLogged = false
        private var disposed = false
        private var logged = false
        private var refreshAt = 0L
        private val recording = RenderNode("BilibiliCommentsWithoutInput")
        private var overlayLogged = false
        private var listX = 0f
        private var listY = 0f
        private var lastDrawGate = ""
        private var activePage = WeakReference<State>(null)
        val enabled: Boolean get() = !nativeOnly && !disposed && config.enabled && config.pageHooks.playback && host.get()?.let {
            BilibiliCommentInputHooks.isPortraitPlayback(it)
        } == true

        fun pageFor(store: Any): State? {
            val rootView = root.get() ?: return null
            val view = host.get() ?: return null
            return pages.getOrPut(store) { State(rootView, this) }.also { it.bind(view) }
        }

        fun activatePage(state: State) {
            if (activePage.get() === state || disposed) return
            activePage = WeakReference(state)
            host.get()?.post {
                if (!disposed && activePage.get() === state) host.get()?.let {
                    BilibiliComposeInsets.requestContentMeasure(it)
                    report("CMP page reactivated page=${System.identityHashCode(state)}")
                }
            }
        }

        fun isPageViewport(width: Int, height: Int): Boolean = host.get()?.let {
            width != Int.MAX_VALUE && height != Int.MAX_VALUE &&
                width >= it.width * 0.9f && height >= it.height * 0.9f
        } == true

        fun overlayApplied() {
            if (!overlayLogged) { overlayLogged = true; report("CMP list/input native overlay measured") }
        }

        fun bind(view: View) {
            if (host.get() === view) return
            glass?.release()
            emojiGlass?.release()
            host = WeakReference(view)
            glass = BilibiliTopBarGlass(view).apply { cornerRadiusDp = 16f; inputSurface = true; canvasContentMotion = true }
            emojiGlass = BilibiliTopBarGlass(view).apply { cornerRadiusDp = 20f; inputSurface = true; canvasContentMotion = true }
        }

        private fun canvasField(scope: Any): Pair<Any, java.lang.reflect.Field> {
            return BilibiliCanvasAccess.resolve(scope)
        }

        private fun position(canvas: Canvas): FloatArray {
            canvas.getMatrix(canvasMatrix)
            canvasMatrix.getValues(canvasMatrixValues)
            return canvasMatrixValues
        }

        fun drawList(scope: Any) {
            if (!enabled) { XposedHelpers.callMethod(scope, "drawContent"); return }
            var drawn = false
            runCatching {
                val (owner, field) = canvasField(scope)
                val output = field.get(owner) as Canvas
                if (!output.isHardwareAccelerated) return@runCatching
                val values = position(output)
                listX = values[Matrix.MTRANS_X]
                listY = values[Matrix.MTRANS_Y]
                val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
                val width = Float.fromBits((size ushr 32).toInt()).roundToInt()
                val height = Float.fromBits(size.toInt()).roundToInt()
                if (width <= 0 || height <= 0) return@runCatching
                val view = host.get() ?: return@runCatching
                // Partial recomposition may first visit a card's Box/Column.
                // It must not replace the page-wide independent recording.
                if (width < view.width * 0.8f || height < view.height * 0.65f) return@runCatching
                recording.setPosition(0, 0, width, height)
                val capture = recording.beginRecording()
                try {
                    field.set(owner, capture)
                    XposedHelpers.callMethod(scope, "drawContent")
                } finally {
                    field.set(owner, output)
                    recording.endRecording()
                }
                output.drawRenderNode(recording)
                drawn = true
            }.onFailure { report("CMP backdrop recording failed: $it") }
            if (!drawn) XposedHelpers.callMethod(scope, "drawContent")
        }

        fun draw(scope: Any, capsule: Boolean, emoji: Boolean = false) {
            val view = host.get()
            if (view == null || disposed) {
                XposedHelpers.callMethod(scope, "drawContent")
                return
            }
            var adapted = false
            var contentCanvas: Canvas? = null
            var contentGlass: BilibiliTopBarGlass? = null
            runCatching {
                if (capsule && !emoji && enabled) owner?.activatePage(this)
                val gate = "page=${System.identityHashCode(this)} native=$nativeOnly enabled=$enabled recording=${recording.hasDisplayList()}"
                if (capsule && !emoji && gate != lastDrawGate) { lastDrawGate = gate; report("CMP draw gate $gate") }
                val now = android.os.SystemClock.uptimeMillis()
                if (now >= refreshAt) {
                    refreshAt = now + 2_000L
                    BilibiliConfigSync.refresh(view.context) { value ->
                        if (value != null && !disposed && config != value) {
                            val layoutChanged = config.enabled != value.enabled || config.pageHooks.playback != value.pageHooks.playback
                            config = value
                            if (layoutChanged) BilibiliComposeInsets.requestContentMeasure(view)
                            view.invalidate()
                        }
                    }
                }
                val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
                val width = Float.fromBits((size ushr 32).toInt()).roundToInt()
                val height = Float.fromBits(size.toInt()).roundToInt()
                val (canvasOwner, field) = canvasField(scope)
                val canvas = field.get(canvasOwner) as Canvas
                val dark = when (config.themeMode) {
                    GlassConfig.THEME_LIGHT -> false
                    GlassConfig.THEME_DARK -> true
                    else -> view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                }
                if (enabled && recording.hasDisplayList()) {
                    if (capsule) (if (emoji) emojiGlass else glass)?.apply {
                        updateRecorded(config, dark, view, recording)
                        val values = position(canvas)
                        motionOriginX = values[Matrix.MTRANS_X]
                        motionOriginY = values[Matrix.MTRANS_Y]
                        recordedOffsetX = values[Matrix.MTRANS_X] - listX
                        recordedOffsetY = values[Matrix.MTRANS_Y] - listY
                        val inset = if (emoji) (5f * view.resources.displayMetrics.density).roundToInt() else 0
                        setBounds(-inset, -inset, width + inset, height + inset)
                        draw(canvas)
                        contentCanvas = canvas
                        contentGlass = this
                    }
                    adapted = true
                }
                if (!logged && capsule) { logged = true; report("CMP input drawn size=${width}x$height enabled=${config.enabled} outer-background=removed") }
                if (!emojiLogged && emoji) { emojiLogged = true; report("CMP native emoji glass drawn") }
            }.onFailure { if (!logged) { logged = true; report("CMP draw failed: $it") } }
            val old = drawing.get()
            drawing.set(adapted)
            try {
                val canvas = contentCanvas
                val surface = contentGlass
                if (canvas != null && surface != null) surface.drawContent(canvas) { XposedHelpers.callMethod(scope, "drawContent") }
                else XposedHelpers.callMethod(scope, "drawContent")
            }
            finally { drawing.set(old) }
        }

        fun dispose() {
            disposed = true
            pages.values.forEach { it.dispose() }
            pages.clear()
            inputPages.clear()
            recording.discardDisplayList()
            glass?.release()
            emojiGlass?.release()
            root.clear()
            host.clear()
        }
    }

    private fun report(value: String) {
        XposedBridge.log("[LiquidTab][CommentInput] $value")
        android.util.Log.i("LiquidTabComment", value)
    }
}
