package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Supplies a local Garb to host renderers at their existing UI entry points. */
internal object BilibiliNativeSkinHooks {
    private const val GARB = "com.bilibili.lib.ui.garb.Garb"
    private const val WATCHER = "com.bilibili.lib.ui.garb.GarbWatcher"
    private const val FRAME = "tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment"
    private const val HOME = "tv.danmaku.bili.ui.main2.HomeFragmentV2"
    private const val FOLLOWING = "com.bilibili.bplus.following.home.ui.FollowingHomeFragment"
    private const val MINE = "tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment"
    private const val MINE_V2 = "tv.danmaku.bili.ui.main2.mineV2"
    private const val COMPOSE_OBSERVER = "com.bilibili.ctc.provider.GarbObserverImpl\$garbStateFlow\$1\$a"
    private const val HEADER = 1
    private const val NAVIGATION = 2
    private const val MINE_BACKGROUND = 4
    private const val REPLACE_HEADER = 8
    private const val COMPOSE = HEADER or NAVIGATION
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidTab-BilibiliGarb").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val pass = ThreadLocal<Pass>()
    private val requests = BilibiliGarbRequests()
    private var notifyHost: ((Context) -> Unit)? = null
    private var frameNavigation = false
    @Volatile private var active = Snapshot()

    private data class Selection(val key: String?, val parts: Set<String>) {
        companion object {
            fun read(context: Context) = Selection(
                BilibiliSkinLibrary.current(context), BilibiliSkinPartsStore.state(context),
            )
        }
    }

    private class Snapshot(
        val generation: Long = 0,
        assets: BilibiliNativeSkinCache.Assets? = null,
        parts: Set<String> = emptySet(),
        val extras: Map<String, String> = emptyMap(),
        val mineLoop: Boolean = false,
    ) {
        val paths = assets?.paths.orEmpty()
        val colors = assets?.colors.orEmpty()
        val headerPath: String? = (paths["head_bg"] ?: paths["head_tab_bg"])
            ?.takeIf { BilibiliSkinParts.HEADER in parts }
        val navigation: Boolean = BilibiliSkinParts.NAVIGATION in parts &&
            (colors["tail_icon_mode"] == "color" || paths.keys.containsAll(
                BilibiliSkinIcons.normalIcons + BilibiliSkinIcons.selectedIcons))
        val parsedColors: Map<String, Int> = colors.mapNotNull { (k, v) ->
            runCatching { k to Color.parseColor(v) }.getOrNull()
        }.toMap()
        val normalIcons = BilibiliSkinIcons.normalIcons.map { paths[it].orEmpty() }
        val selectedIcons = BilibiliSkinIcons.selectedIcons.map { paths[it].orEmpty() }
        val mineVideo = extras[BilibiliThemeExtras.MINE_VIDEO]
        private val mineImage = extras[BilibiliThemeExtras.MINE_BG]
        private val mineSquared = extras[BilibiliThemeExtras.MINE_SQUARED]
        private val mineFallback = (paths["head_bg"] ?: paths["head_tab_bg"])
            ?.takeIf { BilibiliSkinParts.MINE_STATIC in parts }
        val minePath = BilibiliMineBackground.staticPath(mineImage, mineSquared, mineFallback)
        val mineSquaredPath = BilibiliMineBackground.staticPath(mineSquared, mineImage, mineFallback)

        val mask = (if (headerPath != null) HEADER or REPLACE_HEADER else 0) or
            (if (navigation) NAVIGATION else 0) or
            (if (mineVideo != null || minePath != null) MINE_BACKGROUND else 0)
    }

    private class Pass(val skin: Snapshot, val night: Boolean) {
        val scopes = ArrayDeque<Int>()
        val variants = BilibiliGarbRenderPass(skin.mask)
        val foreground = if (night) 0xfff1f2f3.toInt() else 0xff18191c.toInt()
        // Native drawables and the mine video renderer are keyed by Garb ID.
        val garbId = Long.MIN_VALUE or (skin.generation shl 1) or if (night) 1L else 0L
    }

    private fun current(): Snapshot = pass.get()?.skin ?: active

    fun extras(): Map<String, String> = current().extras
    data class MineVideo(val uri: String?, val loop: Boolean)
    fun mineVideo(): MineVideo = current().let { MineVideo(it.mineVideo, it.mineLoop) }
    fun generation(): Long = current().generation

    fun install(loader: ClassLoader, context: () -> Context?) {
        val garb = find(GARB, loader) ?: return
        val manager = find(BilibiliThemeRefreshContract.GARB_MANAGER, loader) ?: return
        val officialNight = method(find("com.bilibili.lib.ui.util.MultipleThemeUtils", loader),
            "isNightTheme", Context::class.java)?.takeIf {
            Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType
        }
        fun renderPass(c: Context?): Pass {
            val hostNight = runCatching { officialNight?.invoke(null, c) as? Boolean }.getOrNull()
            val night = hostNight ?: (c?.resources?.configuration?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES)
            return Pass(active, night)
        }
        val renderer = Renderer(garb)
        fun scoped(read: Int = 0, index: Int? = null, argument: () -> Int = { 0 }) = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val current = pass.get() ?: run {
                    if (active.mask == 0) return
                    renderPass(param.args.firstOrNull() as? Context ?: context()).also(pass::set)
                }
                current.scopes.addLast(read)
                if (index != null) param.args[index]?.let {
                    param.args[index] = renderer.copy(it, current, argument())
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val current = pass.get() ?: return
                current.scopes.removeLast()
                if (current.scopes.isEmpty()) pass.remove()
            }
        }

        val frame = find(FRAME, loader)
        val frameChanged = method(frame, "onSkinChange", garb)
        val frameRenderer = frame?.declaredMethods?.singleOrNull {
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(garb, Long::class.javaPrimitiveType))
        }
        val rendersDirectly = hook(frameRenderer, scoped(index = 0) { HEADER or REPLACE_HEADER })
        val nightGarb = method(manager, "getGarbWithNightMode", Context::class.java)
            ?.takeIf { it.returnType == garb }
        val home = find(HOME, loader)
        val homeChanged = method(home, "onSkinChange", garb)
        val homeRestore = home?.declaredMethods?.singleOrNull {
            val params = it.parameterTypes
            it.returnType == Void.TYPE && params.size == 2 &&
                params[0].name == "androidx.fragment.app.Fragment" && params[1] == Long::class.javaPrimitiveType
        }
        val nightGarbRead = hook(nightGarb, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val current = pass.get() ?: return
                val read = current.scopes.descendingIterator().asSequence().firstOrNull { it != 0 } ?: return
                val original = param.result ?: return
                val enabled = if (frameNavigation) read else read and NAVIGATION.inv()
                param.result = renderer.copy(original, current, enabled)
            }
        })
        // Compose's initial GarbHolder is built from getCurGarb(), before its
        // observer receives any later skin-change callback.
        val currentGarb = method(manager, "getCurGarb")
            ?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == garb }
        hook(currentGarb, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val current = pass.get() ?: return
                val read = current.scopes.descendingIterator().asSequence().firstOrNull { it != 0 } ?: return
                val original = param.result ?: return
                val enabled = if (frameNavigation) read else read and NAVIGATION.inv()
                param.result = renderer.copy(original, current, enabled)
            }
        })
        val frameHeader = hook(frameChanged, scoped(HEADER or NAVIGATION, 0) {
            if (rendersDirectly) HEADER or REPLACE_HEADER else HEADER
        })
        val homeHeader = hook(homeChanged, scoped(HEADER, 0) { HEADER or REPLACE_HEADER })
        if (homeHeader) hook(homeRestore, scoped(HEADER))
        if (frameHeader) {
            frame?.declaredMethods?.firstOrNull {
                it.name == "onViewCreated" && it.parameterTypes.firstOrNull() == View::class.java
            }?.let { hook(it, scoped(HEADER or NAVIGATION)) }
            hook(method(frame, "onStart"), scoped(HEADER or NAVIGATION))
            hook(method(frame, "onConfigurationChanged", Configuration::class.java), scoped(HEADER or NAVIGATION))
        }

        // Host resource refreshes rebuild slots directly, outside onViewCreated/onSkinChange.
        // The full bottom update also receives a Garb from configuration callbacks.
        val tabHost = find(BilibiliBottomGarbContract.TAB_HOST, loader)
        val bottomArgument = scoped(index = 0) { if (frameNavigation) NAVIGATION else 0 }
        val bottomUpdate = frame?.let { BilibiliBottomGarbContract.updateMethod(it, garb) }
        val slotUpdate = if (frame != null && tabHost != null) {
            runCatching { BilibiliBottomGarbContract.slotGarbMethod(frame, garb, tabHost) }.getOrNull()
        } else null
        val updatesBottom = hook(bottomUpdate, bottomArgument)
        val rebuildsSlots = hook(slotUpdate, bottomArgument)
        frameNavigation = frameHeader && nightGarbRead || updatesBottom && rebuildsSlots

        val following = find(FOLLOWING, loader)
        val followingChanged = method(following, "onSkinChange", garb)
        val followingHeader = hook(followingChanged, scoped(index = 0) { HEADER })
        // The legacy toolbar's initial layout and its skin observer share this drawable factory.
        val toolbarFactory = listOf("h5g0", "gmh0").firstNotNullOfOrNull { name ->
            method(find(name, loader), "b", Context::class.java, garb)?.takeIf {
                Modifier.isStatic(it.modifiers) &&
                    android.graphics.drawable.Drawable::class.java.isAssignableFrom(it.returnType)
            }
        }
        if (followingHeader && toolbarFactory != null) {
            hook(toolbarFactory, scoped(index = 1) { HEADER })
        }

        // The exhibition page owns the real following-header ImageView. Its
        // onSkinChange updates text; a separate lifecycle observer calls qg
        // to update the image through the host's drawable factory.
        val exhibition = find("com.bilibili.bplus.following.home.ui.exhibition.ExhibitionFragment", loader)
        val exhibitionChanged = method(exhibition, "onSkinChange", garb)
        val exhibitionImage = method(exhibition, "qg", garb)?.takeIf { it.returnType == Void.TYPE }
        val exhibitionHeader = hook(exhibitionImage, scoped(index = 0) { HEADER or REPLACE_HEADER })
        if (exhibitionHeader) {
            exhibition?.declaredMethods?.firstOrNull {
                it.name == "onViewCreated" && it.parameterTypes.firstOrNull() == View::class.java
            }?.let { hook(it, scoped(HEADER or REPLACE_HEADER)) }
        }

        val mine = find(MINE, loader)
        val mineChanged = method(mine, "onSkinChange", garb)
        val mineBackground = nightGarbRead && hook(mineChanged, scoped(MINE_BACKGROUND))
        if (mineBackground) {
            val flag = find("com.bilibili.lib.ui.mixin.Flag", loader)
            if (flag != null) hook(method(mine, "onFragmentShow", flag), scoped(MINE_BACKGROUND))
        }
        val mineV2Model = find("$MINE_V2.MineUserCenterViewModelV2", loader)
        val mineV2Observer = find("$MINE_V2.g", loader)
        val mineV2Changed = method(mineV2Observer, "onSkinChange", garb)?.takeIf {
            val fields = it.declaringClass.declaredFields
            mineV2Model != null && fields.any { field -> field.type == mineV2Model } &&
                fields.any { field -> field.type.name == "androidx.compose.runtime.MutableState" }
        }
        val mineV2Background = nightGarbRead && hook(mineV2Changed, scoped(MINE_BACKGROUND))
        if (mineBackground || mineV2Background) {
            // The native effects can outlive the callback that provided their Garb copy.
            // Both renderers skip player creation for an empty animator path.
            val animator = method(garb, "getHeadMineBgAnimatorPath")?.takeIf { it.returnType == String::class.java }
            hook(animator, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val source = param.result as? String ?: return
                    if (BilibiliMineLoopContract.isStaleMineSource(source, active.mineVideo)) param.result = ""
                }
            })
        }
        if (mineV2Background) {
            // Mine V2 provides a raw Garb via its own CompositionLocal. GarbInfo does not carry mine artwork.
            val mineV2Page = find("$MINE_V2.h", loader)?.declaredMethods?.singleOrNull {
                val types = it.parameterTypes
                Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && types.size == 6 &&
                    types[1] == mineV2Model && types[2].name == "androidx.fragment.app.FragmentManager" &&
                    types[3].name == "com.bilibili.lib.projection.ProjectionClient" &&
                    types[4].name == "androidx.compose.runtime.Composer" && types[5] == Int::class.javaPrimitiveType
            }
            hook(mineV2Page, scoped(MINE_BACKGROUND))
            val mineV2ThemeObserver = find("ond1", loader)?.takeIf { type ->
                type.interfaces.any { it.name == "com.bilibili.lib.ui.theme.ThemeWatcher\$Observer" } &&
                    type.declaredFields.any { it.type == mineV2Model } &&
                    type.declaredFields.any { it.type.name == "androidx.compose.runtime.MutableState" }
            }
            hook(method(mineV2ThemeObserver, "onThemeChanged"), scoped(MINE_BACKGROUND))
        }
        val garbInfo = find("com.bilibili.compose.theme.GarbInfo", loader)
        val toCompose = listOf("ntk0", "vgm0", "brn0").firstNotNullOfOrNull { name ->
            method(find(name, loader), "a", garb)?.takeIf {
                Modifier.isStatic(it.modifiers) && it.returnType == garbInfo
            }
        }
        val composeHeader = hook(toCompose, scoped(index = 0) { COMPOSE })
        val composeObserver = method(find(COMPOSE_OBSERVER, loader), "onSkinChange", garb)
        // The observer constructs the native StateFlow value. Feed it the local Garb
        // directly so live updates do not depend on a converter's obfuscated name.
        val composeUpdates = hook(composeObserver, scoped(COMPOSE, index = 0) { COMPOSE })
        val composeProvider = find("com.bilibili.ctc.provider.GarbObserverImpl", loader)
        val initialCompose = composeProvider?.declaredMethods?.singleOrNull { candidate ->
            candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0].name == "kotlinx.coroutines.CoroutineScope" &&
                candidate.returnType.name == "kotlinx.coroutines.flow.StateFlow"
        }
        hook(initialCompose, scoped(COMPOSE))
        // The official fallback converter is called with empty header paths
        // when the local Garb ID is not an embedded theme. Supply the paths
        // from that same Garb so the host can construct its own GarbInfo.
        val fallback = method(find("brn0", loader), "c", garb, Boolean::class.javaPrimitiveType!!,
            String::class.java, String::class.java, Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)
            ?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == garbInfo }
        hook(fallback, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val current = pass.get() ?: return
                val id = runCatching { XposedHelpers.callMethod(param.args[0], "getId") as Long }.getOrNull()
                val paths = BilibiliComposeSkinPolicy.fallbackPaths(
                    composeScope = current.scopes.any { it and COMPOSE == COMPOSE },
                    headerEnabled = current.skin.mask and HEADER != 0,
                    localGarb = id == current.garbId,
                    head = current.skin.paths["head_bg"],
                    tab = current.skin.paths["head_tab_bg"],
                ) ?: return
                param.args[2] = paths.first
                param.args[3] = paths.second
            }
        })
        val callbacks = listOfNotNull(frameChanged.takeIf { frameHeader }, homeChanged.takeIf { homeHeader },
            followingChanged.takeIf { followingHeader }, mineChanged.takeIf { mineBackground },
            mineV2Changed.takeIf { mineV2Background },
            composeObserver.takeIf { composeUpdates }, exhibitionChanged.takeIf { exhibitionHeader })
        notifyHost = visualNotifier(loader, manager, garb, callbacks, ::renderPass,
            exhibitionImage.takeIf { exhibitionHeader })
        BilibiliLog.i("native skin: home=$frameHeader, tabs=$homeHeader, navigation=$frameNavigation, rebuild=$rebuildsSlots, " +
            "bottomUpdate=$updatesBottom, following=$followingHeader, mine=$mineBackground, " +
            "mineV2=$mineV2Background, compose=$composeHeader, composeUpdates=$composeUpdates, " +
            "converter=${toCompose?.declaringClass?.name}, followingFactory=${toolbarFactory?.declaringClass?.name}, " +
            "exhibition=$exhibitionHeader")
    }

    fun reload(context: Context, after: () -> Unit = {}) {
        val request = requests.next()
        worker.execute {
            if (!requests.current(request)) return@execute
            val selection = Selection.read(context)
            val next = runCatching {
                val key = selection.key ?: return@runCatching Snapshot(request)
                val extras = BilibiliNativeSkinCache.readExtras(context, key, selection.parts)
                Snapshot(request, BilibiliNativeSkinCache.read(context, key), selection.parts, extras,
                    extras.containsKey(BilibiliThemeExtras.MINE_VIDEO) && BilibiliSkinExtrasStore.loop(context, key))
            }.onFailure { BilibiliLog.i("native skin cache: $it") }.getOrElse { Snapshot(request) }
            main.post {
                requests.publish(request) {
                    if (Selection.read(context) != selection) {
                        reload(context, after)
                        return@publish
                    }
                    val changed = next.mask != 0 || active.mask != 0
                    active = next
                    if (changed) runCatching { notifyHost?.invoke(context) }
                        .onFailure { BilibiliLog.i("native skin refresh: $it") }
                    if (changed) BilibiliTopBarHooks.onSkinChanged()
                    if (requests.current(request)) after()
                }
            }
        }
    }

    private fun visualNotifier(
        loader: ClassLoader, manager: Class<*>, garb: Class<*>, callbacks: List<Method>,
        createPass: (Context) -> Pass, exhibitionImage: Method?,
    ): ((Context) -> Unit)? {
        val watcher = find(WATCHER, loader) ?: return null
        val observer = find("$WATCHER\$Observer", loader)?.takeIf { it.isInterface } ?: return null
        val getCurrent = method(manager, "getCurGarb")
            ?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == garb } ?: return null
        val listenerField = watcher.declaredFields.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.type == CopyOnWriteArrayList::class.java
        }?.apply { isAccessible = true } ?: return null
        val allowed = callbacks.filter { callback ->
            callback.returnType == Void.TYPE && observer.isAssignableFrom(callback.declaringClass)
        }
        return notify@{ context ->
            val official = getCurrent.invoke(null) ?: return@notify
            val observers = listenerField.get(null) as? CopyOnWriteArrayList<*> ?: return@notify
            val previous = pass.get()
            pass.set(createPass(context).apply { scopes.addLast(0) })
            try {
                val refreshed = mutableListOf<String>()
                for (item in observers) {
                    // Only invoke the inspected implementation. Some observer subclasses override
                    // this method to sync WebViews or publish non-rendering state.
                    val callback = allowed.firstOrNull {
                        item != null && it.declaringClass.isInstance(item) &&
                            item.javaClass.getMethod("onSkinChange", garb) == it
                    } ?: continue
                    runCatching {
                        callback.invoke(item, official)
                        if (exhibitionImage != null && exhibitionImage.declaringClass.isInstance(item)) {
                            exhibitionImage.invoke(item, official)
                        }
                        refreshed += callback.declaringClass.simpleName
                    }
                        .onFailure { BilibiliLog.i("native skin observer ${callback.declaringClass.name}: $it") }
                }
                BilibiliLog.i("native skin refreshed generation=${active.generation}, observers=$refreshed")
            } finally {
                if (previous == null) pass.remove() else pass.set(previous)
            }
        }
    }

    private fun find(name: String, loader: ClassLoader): Class<*>? =
        runCatching { Class.forName(name, false, loader) }.getOrNull()

    private fun method(type: Class<*>?, name: String, vararg params: Class<*>): Method? =
        runCatching { type?.getDeclaredMethod(name, *params)?.apply { isAccessible = true } }.getOrNull()

    private fun hook(method: Method?, callback: XC_MethodHook): Boolean =
        method != null && runCatching { XposedBridge.hookMethod(method, callback) }.isSuccess

    private class Renderer(garb: Class<*>) {
        private val constructor = garb.getDeclaredConstructor().apply { isAccessible = true }
        private val fields = garb.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }
        private val setters = garb.methods.filter { it.name.startsWith("set") && it.parameterCount == 1 }
            .associateBy { it.name.removePrefix("set") }

        fun copy(value: Any, pass: Pass, requested: Int): Any = pass.variants.render(value, requested) { source, mask ->
            runCatching { create(source, pass, mask) }.getOrElse {
                BilibiliLog.i("native skin Garb: $it")
                source
            }
        }

        private fun create(original: Any, pass: Pass, mask: Int): Any {
            val skin = pass.skin
            val copy = constructor.newInstance()
            fields.forEach { field -> field.set(copy, field.get(original)) }
            fun set(name: String, value: Any) { checkNotNull(setters[name]) { name }.invoke(copy, value) }
            fun color(name: String, fallback: Int): Int =
                skin.parsedColors[name] ?: fallback
            fun path(name: String) = skin.paths[name].orEmpty()
            val foreground = pass.foreground
            set("Id", pass.garbId)
            set("ColorName", "")
            if (mask and HEADER != 0) {
                set("HeadBgPath", path("head_bg").ifEmpty { path("head_tab_bg") })
                set("HeadTabBgPath", path("head_tab_bg").ifEmpty { path("head_bg") })
                set("MainFontColor", color("color", foreground).takeUnless { it == 0 } ?: foreground)
                set("MainDarkMode", skin.colors["color_mode"]?.let { it == "light" } ?: !pass.night)
                skin.parsedColors["color_second_page"]?.let { set("SecondaryPageColor", it) }
                if (mask and REPLACE_HEADER != 0) set("Changeable", false)
            }
            if (mask and NAVIGATION != 0) {
                set("TailBgPath", path("tail_bg"))
                set("TailIconPath", skin.normalIcons)
                set("TailIconSelectedPath", skin.selectedIcons)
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
            if (mask and MINE_BACKGROUND != 0) {
                skin.minePath?.let { set("HeadMineBgPath", it) }
                skin.mineSquaredPath?.let { set("HeadMineSquaredBgPath", it) }
                set("HeadMineBgAnimatorPath", skin.mineVideo.orEmpty())
                set("MineAnimateLoop", skin.mineLoop)
                set("PrimaryOnly", false)
            }
            return copy
        }
    }
}
