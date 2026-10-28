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

    fun install(loader: ClassLoader) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            val fragment = XposedHelpers.findClass("com.bilibili.bplus.followinglist.home.FollowingListCmpRootFragment", loader)
            val page = XposedHelpers.findClass("kntr.app.following.followinglist.ui.FollowingListPageKt", loader)
            val pageContent = XposedHelpers.findClass("kntr.app.following.followinglist.ui.x", loader)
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
                    val version = root.context.packageManager.getPackageInfo(root.context.packageName, 0).longVersionCode
                    if (version == 9161100L) {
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
            val painters = XposedHelpers.findClass("androidx.compose.ui.graphics.painter.Painter", loader)
            hooks += XposedBridge.hookAllMethods(painters, "draw-x_KDEd0", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val frame = drawingHeader.get() ?: return
                    val size = param.args.getOrNull(1) as? Long ?: return
                    val width = Float.fromBits((size ushr 32).toInt())
                    val height = Float.fromBits(size.toInt())
                    // Only the match-parent skin image, never native icons.
                    if (width >= frame.width - 1f && height >= frame.height - 1f) param.setResult(null)
                }
            })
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
        private val recording = RenderNode("BilibiliDynamicContentWithoutHeader")
        private var capturing = false
        private var headerHeight = 0
        private var disposed = false
        private var failed = false
        private var active = config.enabled
        var hasHeader = false
            private set
        val enabled: Boolean get() = hasHeader && active && !disposed && !failed

        fun attachHeader() {
            if (hasHeader) return
            hasHeader = true
            host.get()?.let { if (enabled) BilibiliComposeInsets.set(it, headerHeight) }
            XposedBridge.log("[LiquidTab][Dynamic] CMP native header modifier attached")
        }

        fun bind(view: View) {
            if (host.get() === view) return
            host.get()?.let { BilibiliComposeInsets.remove(it) }
            glass?.release()
            host = WeakReference(view)
            glass = BilibiliTopBarGlass(view)
            val density = view.resources.displayMetrics.density
            val status = view.resources.getIdentifier("status_bar_height", "dimen", "android")
                .takeIf { it != 0 }?.let { view.resources.getDimensionPixelSize(it) } ?: 0
            headerHeight = status + (56f * density).roundToInt()
            if (enabled) BilibiliComposeInsets.set(view, headerHeight)
        }

        fun update(value: GlassConfig) {
            val wasEnabled = enabled
            config = value
            active = value.enabled
            val view = host.get() ?: return
            if (wasEnabled != enabled) {
                if (enabled) BilibiliComposeInsets.set(view, headerHeight) else BilibiliComposeInsets.remove(view)
                BilibiliComposeInsets.requestContentMeasure(view)
            }
            if (!enabled || !view.isShown || view.width <= 0 || view.height <= 0) return
            runCatching {
                recording.setPosition(0, 0, view.width, view.height)
                val canvas = recording.beginRecording()
                capturing = true
                try { view.draw(canvas) } finally { capturing = false; recording.endRecording() }
                val dark = when (config.themeMode) {
                    GlassConfig.THEME_LIGHT -> false
                    GlassConfig.THEME_DARK -> true
                    else -> view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                }
                glass?.updateRecorded(config, dark, view, recording)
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
                view.post { if (enabled) BilibiliComposeInsets.set(view, headerHeight) }
            }
            val context = XposedHelpers.callMethod(scope, "getDrawContext")
            val nativeCanvas = XposedHelpers.callMethod(context, "getCanvas")
            val field = nativeCanvas.javaClass.declaredFields.first {
                !java.lang.reflect.Modifier.isStatic(it.modifiers) && Canvas::class.java.isAssignableFrom(it.type)
            }
                .apply { isAccessible = true }
            val canvas = field.get(nativeCanvas) as Canvas
            val density = view.resources.displayMetrics.density
            val status = root.get()?.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            glass?.apply {
                contentTopInset = 0
                setBounds((12f * density).roundToInt(), status + (4f * density).roundToInt(),
                    (width - 12f * density).roundToInt(), (height - 4f * density).roundToInt())
                draw(canvas)
            }
            val previous = drawingHeader.get()
            drawingHeader.set(HeaderDraw(width, height))
            try { XposedHelpers.callMethod(scope, "drawContent") }
            finally { drawingHeader.set(previous) }
        }

        fun deactivate() {
            if (!active) return
            active = false
            host.get()?.let { BilibiliComposeInsets.remove(it); BilibiliComposeInsets.requestContentMeasure(it) }
            recording.discardDisplayList()
        }
        fun fail(error: Throwable) {
            failed = true
            host.get()?.let { BilibiliComposeInsets.remove(it); BilibiliComposeInsets.requestContentMeasure(it) }
            android.util.Log.w("LiquidTabTopBar", "CMP header reverted to native drawing", error)
            XposedBridge.log("[LiquidTab][Dynamic] CMP draw failed: ${error.javaClass.name}: ${error.message}")
        }
        fun dispose() { deactivate(); disposed = true; glass?.release(); recording.discardDisplayList() }
    }
}
