package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType

/** Add a native service item to the Mine page's More Services group. */
internal object BilibiliMineThemeEntry {
    private const val TITLE = "主题皮肤"
    private const val ROUTE = "activity://liquidtab/mine-theme"
    private const val ITEM_ID = 0x4C54534BL
    private const val LEGACY_FRAGMENT = "tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment"
    private const val GROUP = "com.bilibili.lib.homepage.mine.MenuGroup"
    private const val ROUTER_PACKAGE = "com.bilibili.lib.blrouter"
    @Volatile private var composeIcon = 0
    private val composeViews = java.util.WeakHashMap<View, WeakReference<Activity>>()
    private var searchPage: WeakReference<BilibiliThemeSearchPage>? = null

    fun install(loader: ClassLoader) {
        installRoute(loader)
        runCatching { installLegacyItem(loader) }.onFailure {
            XposedBridge.log("[LiquidTab][Bilibili] legacy More Services item unavailable: $it")
        }
        runCatching { installComposeItem(loader) }.onFailure {
            XposedBridge.log("[LiquidTab][Bilibili] Compose More Services item unavailable: $it")
        }
    }

    private fun installLegacyItem(loader: ClassLoader) {
        val fragment = loader.loadClass(LEGACY_FRAGMENT)
        val account = loader.loadClass("tv.danmaku.bili.ui.main2.api.AccountMine")
        val group = loader.loadClass(GROUP)
        val item = NativeItem(loader.loadClass("$GROUP\$Item"))
        val groups = fragment.declaredFields.single { field ->
            (field.genericType as? ParameterizedType)?.actualTypeArguments?.singleOrNull() == group
        }.apply { isAccessible = true }
        // 9.17 used static update(Fragment, AccountMine); 9.19 builds the same
        // list from instance methods taking only AccountMine. Support both.
        val updates = fragment.declaredMethods.filter { method ->
            method.returnType == Void.TYPE && when {
                Modifier.isStatic(method.modifiers) ->
                    method.parameterTypes.contentEquals(arrayOf(fragment, account))
                else -> method.parameterTypes.contentEquals(arrayOf(account))
            }
        }
        require(updates.isNotEmpty()) { "No legacy menu update signature" }
        val register = fragment.declaredMethods.single { method ->
            !Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(arrayOf(item.type, Boolean::class.javaPrimitiveType))
        }.apply { isAccessible = true }
        val title = group.getField("title")
        val items = group.getField("itemList")
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = if (Modifier.isStatic(param.method.modifiers)) {
                    param.args[0]
                } else {
                    param.thisObject
                } ?: return
                val context = XposedHelpers.callMethod(owner, "getContext") as? Context ?: return
                val sections = groups.get(owner) as? List<*> ?: return
                val section = sections.filterNotNull().firstOrNull { isMoreServices(title.get(it) as? String) } ?: return
                val list = (items.get(section) as? List<*>).orEmpty()
                if (item.contains(list)) return
                val entry = item.create(icon(context))
                register.invoke(owner, entry, true)
                items.set(section, list + entry)
            }
        }
        updates.forEach { XposedBridge.hookMethod(it, hook) }
    }

    private fun installComposeItem(loader: ClassLoader) {
        val group = loader.loadClass("${GROUP}V2")
        val item = NativeItem(loader.loadClass("${GROUP}V2\$Item"))
        val items = group.getDeclaredField("itemList").apply { isAccessible = true }
        val getItems = group.getMethod("getItemList")
        val getTitle = group.getMethod("getTitle")
        val fragments = listOf("tv.danmaku.bili.ui.main2.mineV2.HomeUserCenterFragmentV2",
            "tv.danmaku.bili.ui.main2.mineV3.HomeUserCenterFragmentV3")
        fragments.forEach { name ->
            val fragment = runCatching { loader.loadClass(name) }.getOrNull() ?: return@forEach
            val createView = runCatching { fragment.getDeclaredMethod("onCreateView", LayoutInflater::class.java,
                ViewGroup::class.java, Bundle::class.java) }.getOrNull() ?: return@forEach
            XposedBridge.hookMethod(createView, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.result as? View ?: return
                    composeIcon = icon(view.context)
                    val owner = XposedHelpers.callMethod(param.thisObject, "getActivity") as? Activity ?: return
                    synchronized(composeViews) { composeViews[view] = WeakReference(owner) }
                }
            })
        }
        XposedBridge.hookMethod(getItems, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val section = param.thisObject ?: return
                if (composeIcon == 0 || !isMoreServices(getTitle.invoke(section) as? String)) return
                synchronized(section) {
                    val list = (items.get(section) as? List<*>).orEmpty()
                    if (item.contains(list)) {
                        param.result = list
                        return
                    }
                    // The native state reducer and UI share this list, which the reducer may update.
                    val updated = ArrayList(list).apply { add(item.create(composeIcon)) }
                    items.set(section, updated)
                    param.result = updated
                }
            }
        })
    }

    private class NativeItem(val type: Class<*>) {
        private val constructor = type.getConstructor()
        private val title = field("title", String::class.java)
        private val uri = field("uri", String::class.java)
        private val id = field("id", Long::class.javaPrimitiveType)
        private val visible = field("visible", Int::class.javaPrimitiveType)
        private val iconRes = field("iconResId", Int::class.javaPrimitiveType)
        private val localDefault = field("localDefault", Boolean::class.javaPrimitiveType)

        fun contains(items: List<*>) = items.any { type.isInstance(it) && uri.get(it) == ROUTE }

        fun create(icon: Int): Any = constructor.newInstance().also { entry ->
            title.set(entry, TITLE)
            uri.set(entry, ROUTE)
            id.setLong(entry, ITEM_ID)
            visible.setInt(entry, 1)
            iconRes.setInt(entry, icon)
            localDefault.setBoolean(entry, true)
        }

        private fun field(name: String, expected: Class<*>?): Field = type.getDeclaredField(name).apply {
            require(this.type == expected)
            isAccessible = true
        }
    }

    private fun installRoute(loader: ClassLoader) {
        val router = loader.loadClass("$ROUTER_PACKAGE.BLRouter")
        val request = loader.loadClass("$ROUTER_PACKAGE.RouteRequest")
        val response = loader.loadClass("$ROUTER_PACKAGE.RouteResponse")
        val code = loader.loadClass("$ROUTER_PACKAGE.RouteResponse\$Code")
        val ok = code.getField("OK").get(null)
        val makeResponse = response.getConstructor(code, request)
        val getUri = request.getMethod("getTargetUri")
        val routes = router.declaredMethods.filter { method ->
            method.name == "routeTo" && method.returnType == response && method.parameterCount == 2 &&
                method.parameterTypes[0] == request
        }
        require(routes.any { it.parameterTypes[1] == Context::class.java })
        for (route in routes) XposedBridge.hookMethod(route, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val requestArg = param.args[0] ?: return
                val uri = getUri.invoke(requestArg) as? Uri ?: return
                if (uri.scheme != "activity" || uri.authority != "liquidtab" || uri.path != "/mine-theme") return
                val source = param.args[1]
                val owner = when (source) {
                    is Context -> activity(source)
                    null -> null
                    else -> XposedHelpers.callMethod(source, "getActivity") as? Activity
                } ?: visibleComposeActivity() ?: return
                if (owner.isFinishing || owner.isDestroyed) return
                param.result = makeResponse.newInstance(ok, requestArg)
                owner.runOnUiThread { open(owner) }
            }
        })
    }

    private fun visibleComposeActivity(): Activity? = synchronized(composeViews) {
        composeViews.entries.firstNotNullOfOrNull { (view, owner) ->
            owner.get()?.takeIf { view.isAttachedToWindow && view.isShown && it.hasWindowFocus() }
        }
    }

    private fun open(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || searchPage?.get()?.isShowing == true) return
        BilibiliLocalSkin.request(activity.window.decorView)
        val page = BilibiliThemeSearchPage(activity)
        searchPage = WeakReference(page)
        page.show()
    }

    private fun activity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> context.baseContext?.let(::activity)
        else -> null
    }

    private fun icon(context: Context) = context.resources.getIdentifier("ic_mine_theme", "drawable", context.packageName)
        .takeIf { it != 0 } ?: android.R.drawable.ic_menu_gallery

    private fun isMoreServices(title: String?) = title?.trim()?.let {
        it == "更多服务" || it == "更多服務" || it.equals("More services", ignoreCase = true)
    } == true
}
