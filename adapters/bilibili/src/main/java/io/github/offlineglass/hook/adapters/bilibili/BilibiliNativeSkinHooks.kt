package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Supplies a local Garb to host renderers at their existing UI entry points. */
internal object BilibiliNativeSkinHooks {
    private const val GARB = "com.bilibili.lib.ui.garb.Garb"
    private const val WATCHER = "com.bilibili.lib.ui.garb.GarbWatcher"
    private const val FRAME = "tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment"
    private const val FOLLOWING = "com.bilibili.bplus.following.home.ui.FollowingHomeFragment"
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidTab-BilibiliGarb").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val frameDepth = ThreadLocal<Int>()
    private val frameDrawables = WeakHashMap<Drawable, String>()
    private var revision = 0
    private var notifyHost: (() -> Unit)? = null
    private var frameHeader = false
    private var frameNavigation = false
    private var followingHeader = false
    private var composeHeader = false
    @Volatile private var active = Active()

    private data class Active(
        val assets: BilibiliNativeSkinCache.Assets? = null,
        val parts: Set<String> = emptySet(),
    ) {
        val headerPath: String? = assets?.paths?.let { it["head_bg"] ?: it["head_tab_bg"] }
            ?.takeIf { BilibiliSkinParts.HEADER in parts }
        val header: Boolean get() = headerPath != null
        val navigation: Boolean = BilibiliSkinParts.NAVIGATION in parts &&
            (assets?.colors?.get("tail_icon_mode") == "color" || assets?.paths?.keys?.containsAll(
                BilibiliSkinIcons.normalIcons + BilibiliSkinIcons.selectedIcons
            ) == true)
    }

    fun usesFrameHeader(view: View?): Boolean {
        val path = active.headerPath ?: return false
        val drawable = (view as? ImageView)?.drawable ?: return false
        val current = if (drawable is TransitionDrawable && drawable.numberOfLayers > 0) {
            drawable.getDrawable(drawable.numberOfLayers - 1)
        } else drawable
        return frameDrawables[current] == path
    }
    fun usesNavigation() = frameNavigation && active.navigation
    fun usesFollowingHeader() = followingHeader && active.header
    private fun usesComposeHeader() = composeHeader && active.header

    fun install(loader: ClassLoader, context: () -> Context?) {
        val garb = find(GARB, loader) ?: return
        val manager = find(BilibiliThemeRefreshContract.GARB_MANAGER, loader) ?: return
        val watcher = find(WATCHER, loader) ?: return
        val getCurrent = method(manager, "getCurGarb")?.takeIf { it.returnType == garb } ?: return
        val onChanged = method(watcher, "onChanged", garb) ?: return
        val observer = runCatching { watcher.getField("INSTANCE").get(null) }.getOrNull() ?: return
        val renderer = Renderer(garb, context)
        notifyHost = { getCurrent.invoke(null)?.let { onChanged.invoke(observer, it) } }

        val frame = find(FRAME, loader)
        val frameChanged = method(frame, "onSkinChange", garb)
        val frameRenderer = frame?.declaredMethods?.singleOrNull {
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(garb, Long::class.javaPrimitiveType))
        }
        val frameLoader = frame?.declaredMethods?.singleOrNull {
            it.returnType == BitmapDrawable::class.java &&
                it.parameterTypes.contentEquals(arrayOf(Context::class.java, String::class.java))
        }
        val rendersDirectly = hook(frameRenderer, headerArgument(renderer) { active.header })
        hook(frameLoader, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val path = active.headerPath ?: return
                if (param.args[1] != path) return
                val drawable = param.result as? BitmapDrawable ?: return
                if (drawable.bitmap != null) frameDrawables[drawable] = path
            }
        })
        val nightGarb = method(manager, "getGarbWithNightMode", Context::class.java)
            ?.takeIf { it.returnType == garb }
        val scope = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                frameDepth.set((frameDepth.get() ?: 0) + 1)
                if (param.method == frameChanged && active.header) {
                    param.args[0]?.let {
                        // The home callback can skip rendering while a page-specific skin owns the header.
                        param.args[0] = renderer.copy(it, header = true, navigation = false,
                            replaceFrameHeader = rendersDirectly)
                    }
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val depth = frameDepth.get() ?: return
                if (depth <= 1) frameDepth.remove() else frameDepth.set(depth - 1)
            }
        }
        frameHeader = hook(frameChanged, scope)
        val scopedNavigation = if (frameHeader) {
            frame?.declaredMethods?.firstOrNull {
                it.name == "onViewCreated" && it.parameterTypes.firstOrNull() == View::class.java
            }?.let { hook(it, scope) }
            hook(nightGarb, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if ((frameDepth.get() ?: 0) == 0) return
                    val original = param.result ?: return
                    val header = active.header
                    val navigation = usesNavigation()
                    if (header || navigation) param.result = renderer.copy(original, header, navigation)
                }
            })
        } else false

        // Host resource refreshes rebuild slots directly, outside onViewCreated/onSkinChange.
        // The full bottom update also receives a Garb from configuration callbacks.
        val tabHost = find(BilibiliBottomGarbContract.TAB_HOST, loader)
        val bottomArgument = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!usesNavigation()) return
                param.args[0]?.let { param.args[0] = renderer.copy(it, header = false, navigation = true) }
            }
        }
        val bottomUpdate = frame?.let { BilibiliBottomGarbContract.updateMethod(it, garb) }
        val slotUpdate = if (frame != null && tabHost != null) {
            runCatching { BilibiliBottomGarbContract.slotGarbMethod(frame, garb, tabHost) }.getOrNull()
        } else null
        val updatesBottom = hook(bottomUpdate, bottomArgument)
        val rebuildsSlots = hook(slotUpdate, bottomArgument)
        frameNavigation = scopedNavigation || updatesBottom && rebuildsSlots

        val following = find(FOLLOWING, loader)
        val followingChanged = method(following, "onSkinChange", garb)
        followingHeader = hook(followingChanged, headerArgument(renderer) { usesFollowingHeader() })
        // The legacy toolbar's initial layout and its skin observer share this drawable factory.
        val toolbarFactory = method(find("h5g0", loader), "b", Context::class.java, garb)
            ?.takeIf { android.graphics.drawable.Drawable::class.java.isAssignableFrom(it.returnType) }
        if (followingHeader && toolbarFactory != null) {
            hook(toolbarFactory, headerArgument(renderer, 1) { usesFollowingHeader() })
        }

        val garbInfo = find("com.bilibili.compose.theme.GarbInfo", loader)
        val toCompose = method(find("ntk0", loader), "a", garb)?.takeIf { it.returnType == garbInfo }
        composeHeader = hook(toCompose, headerArgument(renderer) { usesComposeHeader() })
        BilibiliLog.i("native skin: home=$frameHeader, navigation=$frameNavigation, rebuild=$rebuildsSlots, " +
            "bottomUpdate=$updatesBottom, following=$followingHeader, compose=$composeHeader")
    }

    fun reload(context: Context, after: () -> Unit = {}) {
        val request = ++revision
        worker.execute {
            val next = runCatching {
                Active(BilibiliNativeSkinCache.readCurrent(context), BilibiliSkinPartsStore.state(context))
            }.onFailure { BilibiliLog.i("native skin cache: $it") }.getOrDefault(Active())
            main.post {
                if (request != revision) return@post
                val changed = next.assets != null || active.assets != null
                active = next
                if (changed) runCatching { notifyHost?.invoke() }
                    .onFailure { BilibiliLog.i("native skin refresh: $it") }
                after()
            }
        }
    }

    private fun headerArgument(renderer: Renderer, index: Int = 0, enabled: () -> Boolean) =
        object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                param.args[index]?.let { param.args[index] = renderer.copy(it, header = true, navigation = false) }
            }
        }

    private fun find(name: String, loader: ClassLoader): Class<*>? =
        runCatching { Class.forName(name, false, loader) }.getOrNull()

    private fun method(type: Class<*>?, name: String, vararg params: Class<*>): Method? =
        runCatching { type?.getDeclaredMethod(name, *params)?.apply { isAccessible = true } }.getOrNull()

    private fun hook(method: Method?, callback: XC_MethodHook): Boolean =
        method != null && runCatching { XposedBridge.hookMethod(method, callback) }.isSuccess

    private class Renderer(garb: Class<*>, private val context: () -> Context?) {
        private val constructor = garb.getDeclaredConstructor().apply { isAccessible = true }
        private val fields = garb.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }
        private val setters = garb.methods.filter { it.name.startsWith("set") && it.parameterCount == 1 }
            .associateBy { it.name.removePrefix("set") }

        fun copy(
            original: Any, header: Boolean, navigation: Boolean, replaceFrameHeader: Boolean = false,
        ): Any = runCatching {
            val skin = active.assets ?: return original
            val paths = skin.paths
            val app = context() ?: return original
            val night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            val foreground = if (night) 0xfff1f2f3.toInt() else 0xff18191c.toInt()
            val copy = constructor.newInstance()
            fields.forEach { field -> field.set(copy, field.get(original)) }
            fun set(name: String, value: Any) { setters[name]?.invoke(copy, value) }
            fun color(name: String, fallback: Int): Int =
                skin.colors[name]?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: fallback
            fun path(name: String) = paths[name].orEmpty()
            // This identity belongs only to a renderer copy and invalidates native drawable caches.
            set("Id", Long.MIN_VALUE + (paths.hashCode().toLong() and 0xffff_ffffL))
            set("ColorName", "")
            if (header) {
                set("HeadBgPath", path("head_bg").ifEmpty { path("head_tab_bg") })
                set("HeadTabBgPath", path("head_tab_bg").ifEmpty { path("head_bg") })
                set("MainFontColor", color("color", foreground).takeUnless { it == 0 } ?: foreground)
                set("MainDarkMode", skin.colors["color_mode"]?.let { it == "light" } ?: !night)
                if (replaceFrameHeader) set("Changeable", false)
            }
            if (navigation) {
                set("TailBgPath", path("tail_bg"))
                set("TailIconPath", BilibiliSkinIcons.normalIcons.map(::path))
                set("TailIconSelectedPath", BilibiliSkinIcons.selectedIcons.map(::path))
                set("BtnIconPath", path(BilibiliSkinIcons.PUBLISH))
                set("BtnIconSelectedPath", path(BilibiliSkinIcons.PUBLISH_SELECTED))
                set("TailColorModel", skin.colors["tail_icon_mode"] == "color")
                set("TailColor", color("tail_color", foreground))
                set("TailSelectedColor", color("tail_color_selected", foreground))
                set("TailIconColor", color("tail_icon_color", foreground))
                set("TailIconColorNight", color("tail_icon_color_dark", foreground))
                set("TailIconColorSelected", color("tail_icon_color_selected", foreground))
                set("TailIconColorSelectedNight", color("tail_icon_color_selected_dark", foreground))
                set("BtnIconColor", color("pub_btn_plus_color", foreground))
                set("BtnBgStartColor", color("pub_btn_shade_color_top", Color.TRANSPARENT))
                set("BtnBgEndColor", color("pub_btn_shade_color_bottom", Color.TRANSPARENT))
                set("HasAnimate", skin.colors["tail_icon_ani"] in setOf("true", "1"))
                set("AnimateLoop", skin.colors["tail_icon_ani_mode"] == "cycle")
            }
            copy
        }.getOrElse {
            BilibiliLog.i("native skin Garb: $it")
            original
        }
    }
}
