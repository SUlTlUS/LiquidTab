package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** APK 9.16.1 CMP dynamic page. All controls, semantics and scroll state stay native. */
internal object BilibiliDynamicCompose {
    private val states = WeakHashMap<ViewGroup, State>()
    private val fragmentRoots = WeakHashMap<Any, WeakReference<ViewGroup>>()
    private class Scope(val state: State, var first: Boolean = true)
    private val composingPage = ThreadLocal<Scope?>()
    private val composingHeader = ThreadLocal<State?>()
    private val drawingHeader = ThreadLocal<HeaderDraw?>()
    private data class HeaderDraw(val width: Float, val height: Float)
    private var localView: Any? = null

    fun onSkinChanged() {
        states.keys.toList().forEach { it.postInvalidateOnAnimation() }
    }

    fun install(loader: ClassLoader) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val fragment = XposedHelpers.findClass("com.bilibili.bplus.followinglist.home.FollowingListCmpRootFragment", loader)
            val page = XposedHelpers.findClass("kntr.app.following.followinglist.ui.FollowingListPageKt", loader)
            val pageContent = BilibiliApkContract.resolveClass(loader, listOf(
                "kntr.app.following.followinglist.ui.x", "kntr.app.following.followinglist.ui.D")) { type ->
                type.declaredMethods.any { it.name == "invoke" && it.parameterCount == 2 }
            }
            val columns = XposedHelpers.findClass("androidx.compose.foundation.layout.ColumnKt", loader)
            val boxes = XposedHelpers.findClass("androidx.compose.foundation.layout.BoxWithConstraintsKt", loader)
            val boxKt = XposedHelpers.findClass("androidx.compose.foundation.layout.BoxKt", loader)
            val alignment = XposedHelpers.findClass("androidx.compose.ui.Alignment", loader).getField("Companion").get(null)
            val boxPolicy = boxKt.getDeclaredMethod("maybeCachedBoxMeasurePolicy",
                XposedHelpers.findClass("androidx.compose.ui.Alignment", loader), java.lang.Boolean.TYPE)
                .invoke(null, XposedHelpers.callMethod(alignment, "getTopStart"), false)
            val policyType = XposedHelpers.findClass("androidx.compose.ui.layout.MeasurePolicy", loader)
            val drawKt = XposedHelpers.findClass("androidx.compose.ui.draw.DrawModifierKt", loader)
            val zKt = XposedHelpers.findClass("androidx.compose.ui.ZIndexModifierKt", loader)
            val function1 = XposedHelpers.findClass("kotlin.jvm.functions.Function1", loader)
            val modifierType = XposedHelpers.findClass("androidx.compose.ui.Modifier", loader)
            val emptyModifier = modifierType.getField("Companion").get(null)
            val then = modifierType.getMethod("then", modifierType)
            val raise = zKt.getDeclaredMethod("zIndex", modifierType, java.lang.Float.TYPE)
            val drawWithContent = drawKt.getDeclaredMethod("drawWithContent", modifierType, function1)
            val unit = XposedHelpers.findClass("kotlin.Unit", loader).getField("INSTANCE").get(null)
            localView = XposedHelpers.findClass("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt", loader)
                .getDeclaredMethod("getLocalView").invoke(null)
            hooks += XposedBridge.hookAllMethods(fragment, "onCreateView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val root = param.getResult() as? ViewGroup ?: return
                    if (BilibiliApkContract.isTarget(root.context)) {
                        fragmentRoots.remove(param.thisObject)?.get()?.let { states.remove(it)?.dispose() }
                        states[root] = State(root, HookConfigReader.read(root.context, root.context.packageName))
                        fragmentRoots[param.thisObject] = WeakReference(root)
                    }
                }
            })
            hooks += XposedBridge.hookAllMethods(fragment, "onDestroy", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    fragmentRoots.remove(param.thisObject)?.get()?.let {
                        states.remove(it)?.dispose()
                    }
                }
            })
            val oldPages = WeakHashMap<XC_MethodHook.MethodHookParam, Scope?>()
            hooks += XposedBridge.hookAllMethods(pageContent, "invoke", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    oldPages[param] = composingPage.get()
                    composingPage.set(stateForComposer(param.args.firstOrNull())?.let { Scope(it) })
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    composingPage.set(oldPages.remove(param))
                }
            })
            hooks += XposedBridge.hookAllMethods(columns, "columnMeasurePolicy", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val scope = composingPage.get()?.takeIf { it.first } ?: return
                    scope.first = false
                    val native = param.getResult() ?: return
                    // The root native Column contains the header and the list.
                    // Overlay them with a native Box policy; list contentPadding
                    // supplies scrolling space. A proxy restores Column when off.
                    param.setResult(Proxy.newProxyInstance(loader, arrayOf(policyType)) { proxy, method, args ->
                        when (method.name) {
                            "equals" -> proxy === args?.firstOrNull()
                            "hashCode" -> System.identityHashCode(proxy)
                            else -> invoke(method, if (scope.state.enabled) boxPolicy!! else native, args)
                        }
                    })
                }
            })
            val oldHeaders = WeakHashMap<XC_MethodHook.MethodHookParam, State?>()
            hooks += XposedBridge.hookAllMethods(page, "e", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    oldHeaders[param] = composingHeader.get()
                    composingHeader.set(stateForComposer(param.args.getOrNull(6)))
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    composingHeader.set(oldHeaders.remove(param))
                }
            })
            hooks += XposedBridge.hookAllMethods(boxes, "BoxWithConstraints", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val state = composingHeader.get() ?: return
                    val modifier = param.args.firstOrNull() ?: return
                    val draw = Proxy.newProxyInstance(loader, arrayOf(function1)) { proxy, method, args ->
                        if (method.name == "invoke") {
                            val scope = args?.firstOrNull() ?: return@newProxyInstance unit
                            runCatching { state.draw(scope) }.onFailure {
                                state.fail(it)
                                XposedHelpers.callMethod(scope, "drawContent")
                            }
                            unit
                        } else when (method.name) {
                            "toString" -> "LiquidTab native dynamic header draw"
                            "hashCode" -> System.identityHashCode(proxy)
                            "equals" -> proxy === args?.firstOrNull()
                            else -> null
                        }
                    }
                    val raised = raise.invoke(null, modifier, 1f)
                    // Prefix the drawing scope so it surrounds the original
                    // background as well as the native header's children.
                    val outer = drawWithContent.invoke(null, emptyModifier, draw)
                    param.args[0] = then.invoke(outer, raised)
                    state.attachHeader()
                }
            })
            val painterDraw = runCatching {
                XposedHelpers.findClass("androidx.compose.ui.graphics.painter.Painter", loader)
                    .declaredMethods.singleOrNull { method ->
                        val types = method.parameterTypes
                        method.name == "draw-x_KDEd0" && method.returnType == Void.TYPE && types.size == 4 &&
                            types[0].name == "androidx.compose.ui.graphics.drawscope.DrawScope" &&
                            types[1] == Long::class.javaPrimitiveType && types[2] == Float::class.javaPrimitiveType &&
                            types[3].name == "androidx.compose.ui.graphics.ColorFilter"
                    }
            }.getOrNull()
            if (painterDraw != null) {
                hooks += XposedBridge.hookMethod(painterDraw, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val frame = drawingHeader.get() ?: return
                        val size = param.args[1] as Long
                        val width = Float.fromBits((size ushr 32).toInt())
                        val height = Float.fromBits(size.toInt())
                        if (frame.width <= 0f || frame.height <= 0f ||
                            !(width >= frame.width - 1f && height >= frame.height - 1f)) return
                        // Use the native painter's alpha so glass remains visible beneath the match-parent skin.
                        param.args[2] = (param.args[2] as Float) * (96f / 255f)
                    }
                })
            }
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            android.util.Log.w("LiquidTabTopBar", "CMP dynamic contract unavailable", it)
            XposedBridge.log("[LiquidTab][Dynamic] CMP install failed: ${it.javaClass.name}: ${it.message}")
        }
    }

    private fun invoke(method: java.lang.reflect.Method, target: Any, args: Array<out Any?>?): Any? =
        try { method.invoke(target, *(args ?: emptyArray())) }
        catch (error: InvocationTargetException) { throw error.targetException }

    private fun stateForComposer(composer: Any?): State? = runCatching {
        if (composer == null) return@runCatching null
        val view = XposedHelpers.callMethod(composer, "consume", localView) as? View ?: return@runCatching null
        val state = generateSequence(view as View?) { it.parent as? View }
            .filterIsInstance<ViewGroup>().mapNotNull { states[it] }.firstOrNull() ?: return@runCatching null
        state.bind(view)
        state
    }.getOrNull()

    fun suppressBackground(scope: Any): Boolean {
        val frame = drawingHeader.get() ?: return false
        val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
        val width = Float.fromBits((size ushr 32).toInt())
        val height = Float.fromBits(size.toInt())
        return width >= frame.width - 1f && (height >= frame.height - 1f || height <= 2f)
    }

    fun update(root: ViewGroup, config: GlassConfig): Boolean {
        val state = states.entries.firstOrNull { (view, _) ->
            generateSequence(view as View?) { it.parent as? View }.any { it === root }
        }?.value ?: return false
        if (!state.hasHeader) return false
        state.update(config)
        return state.enabled
    }

    fun deactivate(root: ViewGroup) {
        states.entries.filter { (view, _) ->
            generateSequence(view as View?) { it.parent as? View }.any { it === root }
        }.forEach { it.value.deactivate() }
    }

    private class State(root: ViewGroup, var config: GlassConfig) {
        private val root = WeakReference(root)
        private var host = WeakReference<View>(null)
        private var glass: BilibiliTopBarGlass? = null
        private var blur: BilibiliProgressiveBlur? = null
        private val recording = RenderNode("BilibiliDynamicContentWithoutHeader")
        private val opticalBackdrop = RenderNode("BilibiliDynamicBlurredBackdrop")
        private var capturing = false
        private var headerHeight = 0
        private var disposed = false
        private var failed = false
        private var active = config.enabled && config.pageHooks.followingTopBarEnabled
        private var dark = false
        private var recordedConfig: GlassConfig? = null
        private var recordedDark = false
        private var recordedWidth = 0
        private var recordedHeight = 0
        private var recordedHeaderHeight = 0
        private var recordedSkinGeneration = -1L
        private val canvasMatrix = android.graphics.Matrix()
        private val canvasMatrixValues = FloatArray(9)
        var hasHeader = false
            private set
        val enabled: Boolean get() = hasHeader && active && !disposed && !failed

        fun attachHeader() {
            if (hasHeader) return
            hasHeader = true
            host.get()?.let { view ->
                if (enabled) BilibiliComposeInsets.set(view, headerHeight)
                // The Activity's top-bar owner listens on the decor pre-draw.
                // Compose can attach this modifier after that traversal, so
                // explicitly request the next host frame instead of waiting
                // for an unrelated page animation or invalidation.
                view.postInvalidateOnAnimation()
                view.rootView.postInvalidateOnAnimation()
            }
            root.get()?.rootView?.postInvalidateOnAnimation()
            XposedBridge.log("[LiquidTab][Dynamic] CMP native header modifier attached")
        }

        fun bind(view: View) {
            if (host.get() === view) return
            host.get()?.let { BilibiliComposeInsets.remove(it) }
            glass?.release()
            blur?.release()
            recording.discardDisplayList()
            opticalBackdrop.discardDisplayList()
            host = WeakReference(view)
            glass = BilibiliTopBarGlass(view).apply { canvasContentMotion = true }
            blur = BilibiliProgressiveBlur(view.context, "following-compose")
            val density = view.resources.displayMetrics.density
            val status = view.resources.getIdentifier("status_bar_height", "dimen", "android")
                .takeIf { it != 0 }?.let { view.resources.getDimensionPixelSize(it) } ?: 0
            headerHeight = status + (56f * density).roundToInt()
            if (enabled) BilibiliComposeInsets.set(view, headerHeight)
        }

        fun update(value: GlassConfig) {
            val wasEnabled = enabled
            config = value
            active = value.enabled && value.pageHooks.followingTopBarEnabled
            val view = host.get() ?: return
            if (wasEnabled != enabled) {
                if (enabled) BilibiliComposeInsets.set(view, headerHeight) else BilibiliComposeInsets.remove(view)
                BilibiliComposeInsets.requestContentMeasure(view)
            }
            if (!enabled || !view.isShown || view.width <= 0 || view.height <= 0) return
            dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            val skinGeneration = BilibiliNativeSkinHooks.generation()
            if (recordedSkinGeneration == skinGeneration && recording.hasDisplayList() && !view.isDirty && recordedConfig == config && recordedDark == dark &&
                recordedWidth == view.width && recordedHeight == view.height && recordedHeaderHeight == headerHeight) return
            blur?.applyTopBlurConfig(config.searchBlur, dark)
            runCatching {
                recording.setPosition(0, 0, view.width, view.height)
                val canvas = recording.beginRecording()
                capturing = true
                try { view.draw(canvas) } finally { capturing = false; recording.endRecording() }
                val bandHeight = headerHeight.coerceAtMost(view.height)
                val blurredBackdrop = blur
                val sample = if (config.backdropCapture && !config.solidBarEnabled &&
                    config.searchBlur.strength > 0f && bandHeight > 0 && blurredBackdrop != null) {
                    opticalBackdrop.setPosition(0, 0, view.width, bandHeight)
                    val backdropCanvas = opticalBackdrop.beginRecording()
                    try {
                        backdropCanvas.drawRenderNode(recording)
                        blurredBackdrop.drawRecordedBlur(backdropCanvas, recording, view.width, bandHeight)
                    } finally { opticalBackdrop.endRecording() }
                    opticalBackdrop
                } else {
                    opticalBackdrop.discardDisplayList()
                    recording
                }
                glass?.updateRecorded(config, dark, view, sample)
                recordedConfig = config
                recordedDark = dark
                recordedWidth = view.width
                recordedHeight = view.height
                recordedHeaderHeight = headerHeight
                recordedSkinGeneration = skinGeneration
            }.onFailure {
                failed = true
                BilibiliComposeInsets.remove(view)
                android.util.Log.w("LiquidTabTopBar", "CMP dynamic capture disabled", it)
                XposedBridge.log("[LiquidTab][Dynamic] CMP capture failed: ${it.javaClass.name}: ${it.message}")
            }
        }

        fun draw(scope: Any) {
            if (enabled && capturing) return // omit the whole header from its backdrop
            if (!enabled) { XposedHelpers.callMethod(scope, "drawContent"); return }
            val view = host.get() ?: run { XposedHelpers.callMethod(scope, "drawContent"); return }
            val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
            val width = Float.fromBits((size ushr 32).toInt())
            val height = Float.fromBits(size.toInt())
            val nextHeight = height.roundToInt()
            if (nextHeight > 0 && nextHeight != headerHeight) {
                headerHeight = nextHeight
                view.post {
                    if (enabled) {
                        BilibiliComposeInsets.set(view, headerHeight)
                        view.invalidate()
                    }
                }
            }
            val (nativeCanvas, field) = BilibiliCanvasAccess.resolve(scope)
            val canvas = field.get(nativeCanvas) as Canvas
            val density = view.resources.displayMetrics.density
            val status = root.get()?.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            // This header draws inside Compose, where the recorded backdrop can
            // be replayed behind its native ink without a separate window overlay.
            val bandHeight = nextHeight.coerceAtMost(view.height)
            blur?.drawRecordedBlur(canvas, recording, view.width, bandHeight)
            glass?.apply {
                canvas.getMatrix(canvasMatrix)
                val values = canvasMatrixValues.also(canvasMatrix::getValues)
                motionOriginX = values[android.graphics.Matrix.MTRANS_X]
                motionOriginY = values[android.graphics.Matrix.MTRANS_Y]
                contentTopInset = 0
                setBounds((12f * density).roundToInt(), status + (4f * density).roundToInt(),
                    (width - 12f * density).roundToInt(), (height - 4f * density).roundToInt())
                draw(canvas)
            }
            val previous = drawingHeader.get()
            drawingHeader.set(HeaderDraw(width, height))
            try {
                BilibiliTopBarContrast.withPalette(dark, view) {
                    val surface = glass
                    if (surface != null) surface.drawContent(canvas) { XposedHelpers.callMethod(scope, "drawContent") }
                    else XposedHelpers.callMethod(scope, "drawContent")
                }
            }
            finally { drawingHeader.set(previous) }
        }

        fun deactivate() {
            if (!active) return
            active = false
            host.get()?.let { BilibiliComposeInsets.remove(it); BilibiliComposeInsets.requestContentMeasure(it) }
            recording.discardDisplayList()
            opticalBackdrop.discardDisplayList()
        }
        fun fail(error: Throwable) {
            failed = true
            host.get()?.let { BilibiliComposeInsets.remove(it); BilibiliComposeInsets.requestContentMeasure(it) }
            android.util.Log.w("LiquidTabTopBar", "CMP header reverted to native drawing", error)
            XposedBridge.log("[LiquidTab][Dynamic] CMP draw failed: ${error.javaClass.name}: ${error.message}")
        }
        fun dispose() {
            deactivate()
            disposed = true
            glass?.release()
            blur?.release()
            recording.discardDisplayList()
            opticalBackdrop.discardDisplayList()
        }
    }
}
