package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * Themed pull-to-refresh animation through Bilibili's own load-equip channel.
 *
 * Verified on 9.17: `SwipeRefreshLayout.i()` calls the static
 * `GarbManager.getLoadEquipFile()`, then `Uri.fromFile(file)` is passed to
 * `swiperefresh/b.setCustomImageStyle()`, which loads it with
 * `BiliImageLoader ... enableAutoPlayAnimation(true)` and lets the layout
 * start/stop the Animatable. Injecting the file at that getter is immediate:
 * the very first inflation already renders the themed animation, and the host
 * keeps owning the whole refresh lifecycle.
 *
 * A View-tree scanner is installed only as a fallback for clients whose
 * GarbManager contract has changed; it must not run together with the data
 * layer hooks, or it would overwrite the host's own BiliImageView content.
 */
internal object BilibiliThemeRefreshHooks {
    private var installed = false
    @Volatile private var dataLayerInstalled = false

    private val tracked = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val trackedLock = Any()
    @Volatile private var equipStyle = BilibiliThemeRefreshContract.FALLBACK_EQUIP_STYLE
    @Volatile private var setStyleMethod: Method? = null
    @Volatile private var equipFileGetter: Method? = null
    @Volatile private var circleField: Field? = null
    @Volatile private var lastLoadEquipPath: String? = null

    private data class Applied(val path: String, val theme: Drawable, val stock: Drawable?)
    private val applied = WeakHashMap<View, Applied>()
    private val observers = WeakHashMap<Activity, ViewTreeObserver.OnPreDrawListener>()
    private val lastScan = WeakHashMap<View, Long>()

    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        dataLayerInstalled = installDataLayer(loader)
        // Keep the scanner for refresh widgets outside the official contract,
        // but never let it overwrite the host's own BiliImageView content.
        if (!dataLayerInstalled) installViewFallback()
        XposedBridge.log("[LiquidTab][Bilibili] refresh channel: official=$dataLayerInstalled")
    }

    /** Returns false when the official getter is unavailable on this version. */
    private fun installDataLayer(loader: ClassLoader): Boolean {
        val manager = find(BilibiliThemeRefreshContract.GARB_MANAGER, loader) ?: return false
        val getter = runCatching { manager.getDeclaredMethod("getLoadEquipFile") }.getOrNull()
            ?.takeIf { it.returnType == File::class.java } ?: return false
        var hooked = false
        runCatching {
            XposedBridge.hookMethod(getter, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val file = loadEquipFile() ?: return
                    param.result = file
                    if (lastLoadEquipPath != file.absolutePath) {
                        lastLoadEquipPath = file.absolutePath
                        XposedBridge.log("[LiquidTab][Bilibili] loadEquipFile -> ${file.absolutePath}")
                    }
                }
            })
            equipFileGetter = getter
            hooked = true
        }
        if (!hooked) return false

        val swipe = find(BilibiliThemeRefreshContract.SWIPE_REFRESH_LAYOUT, loader) ?: return true
        val equip = BilibiliThemeRefreshContract.equipStyle(runCatching {
            swipe.getDeclaredField("EQUIP").apply { isAccessible = true }.getInt(null)
        }.getOrNull())
        val field = styleField(swipe)
        circleField = runCatching {
            swipe.getDeclaredField("mCircleView").apply { isAccessible = true }
        }.getOrNull()
        val setter = runCatching {
            swipe.getDeclaredMethod("setStyle", Int::class.javaPrimitiveType)
        }.getOrNull()
        equipStyle = equip
        setStyleMethod = setter

        // Track mounted layouts so a skin switch can rebuild them directly,
        // without depending on the (possibly renamed) broadcast receiver.
        if (setter != null) runCatching {
            XposedBridge.hookAllMethods(swipe, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    synchronized(trackedLock) { tracked.add(view) }
                }
            })
        }

        // i() only takes the custom branch when the style field is nonzero.
        // Rewriting it here covers every trigger (inflate, setRefreshing,
        // broadcast) and, when the skin is cleared, restores the stock circle.
        runCatching {
            XposedBridge.hookAllMethods(swipe, "i", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val hasAsset = loadEquipFile() != null || hasHostEquip()
                    if (field != null) runCatching {
                        field.setInt(param.thisObject,
                            BilibiliThemeRefreshContract.styleFor(hasAsset, equip))
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    applySearchOffset(param.thisObject as? View ?: return)
                }
            })
        }

        // Belt and braces for versions where i() was renamed/inlined.
        runCatching {
            XposedBridge.hookAllMethods(swipe, "setStyle", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (loadEquipFile() == null) return
                    val current = param.args[0] as? Int ?: return
                    if (current == BilibiliThemeRefreshContract.DEFAULT_STYLE) param.args[0] = equip
                }
            })
        }

        hookEquipReceiver(loader, equip, setter)
        XposedBridge.log("[LiquidTab][Bilibili] refresh data layer: " +
            "styleField=${field != null}, setter=${setter != null}, equip=$equip")
        return true
    }

    /**
     * Rebuild every mounted refresh layout right after a skin switch. This is
     * deliberately independent of the host broadcast receiver, whose obfuscated
     * inner-class name may differ between client versions.
     */
    fun refreshNow() {
        val setter = setStyleMethod ?: run {
            if (!dataLayerInstalled) observers.keys.toList().forEach { activity ->
                activity.window?.decorView?.let(::scan)
            }
            return
        }
        val generation = BilibiliNativeSkinHooks.generation()
        val hasAsset = loadEquipFile() != null || hasHostEquip()
        val style = BilibiliThemeRefreshContract.styleFor(hasAsset, equipStyle)
        val views = synchronized(trackedLock) { tracked.toList() }
        XposedBridge.log("[LiquidTab][Bilibili] refresh rebuild: " +
            "mounted=${views.size}, style=$style, asset=$hasAsset")
        views.forEach { view ->
            view.post {
                if (generation != BilibiliNativeSkinHooks.generation()) return@post
                runCatching { setter.invoke(view, style) }
                applySearchOffset(view)
            }
        }
    }

    /** The stock receiver only sets G=true; force an immediate rebuild. */
    private fun hookEquipReceiver(loader: ClassLoader, equip: Int, setter: Method?) {
        val receiver = find(BilibiliThemeRefreshContract.EQUIP_RECEIVER, loader) ?: return
        val layoutField = runCatching {
            receiver.getDeclaredField("a").apply { isAccessible = true }
        }.getOrNull() ?: return
        val setStyle = setter ?: return
        runCatching {
            XposedBridge.hookAllMethods(receiver, "onReceive", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val hasAsset = loadEquipFile() != null || hasHostEquip()
                    val layout = runCatching { layoutField.get(param.thisObject) }.getOrNull() ?: return
                    runCatching {
                        setStyle.invoke(layout, BilibiliThemeRefreshContract.styleFor(hasAsset, equip))
                    }
                }
            })
        }
    }

    private fun loadEquipFile(): File? {
        val extras = BilibiliNativeSkinHooks.extras()
        val animated = extras[BilibiliThemeExtras.LOADING]
        val still = extras[BilibiliThemeExtras.LOADING_FRAME]
        val uri = BilibiliThemeRefreshContract.preferredAsset(animated, still) ?: return null
        return File(BilibiliThemeRefreshContract.localPath(uri))
            .takeIf { it.isFile && it.length() > 0L }
    }

    private fun hasHostEquip(): Boolean {
        val getter = equipFileGetter ?: return false
        return runCatching {
            (XposedBridge.invokeOriginalMethod(getter, null, emptyArray()) as? File)?.isFile == true
        }.getOrDefault(false)
    }

    /** On the search page the stock indicator sits inside the glass header band. */
    private fun applySearchOffset(layout: View) {
        val inset = BilibiliSearchPage.headerInsetPx
        if (inset <= 0) return
        val activity = activityOf(layout) ?: return
        if (!BilibiliTopBarHooks.isBiliSearchActivity(activity.javaClass.name)) return
        val circle = circleField?.let { f ->
            runCatching { f.get(layout) as? View }.getOrNull()
        } ?: return
        val target = BilibiliThemeRefreshContract.searchIndicatorOffset(inset, true)
        if (circle.translationY != target) circle.translationY = target
    }

    private fun activityOf(view: View): Activity? {
        var current: Context? = view.context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    private fun find(name: String, loader: ClassLoader): Class<*>? =
        runCatching { XposedHelpers.findClass(name, loader) }.getOrNull()

    private fun styleField(swipe: Class<*>): Field? {
        for (name in listOf("F", "mStyle")) {
            val field = runCatching {
                swipe.getDeclaredField(name).apply { isAccessible = true }
            }.getOrNull() ?: continue
            if (field.type == Int::class.javaPrimitiveType) return field
        }
        return null
    }

    // ---- Legacy fallback: only used when GarbManager is missing ----

    private fun installViewFallback() {
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity)) return
                val decor = activity.window?.decorView ?: return
                if (observers.containsKey(activity)) return
                val listener = ViewTreeObserver.OnPreDrawListener {
                    val now = SystemClock.uptimeMillis()
                    if (now - (lastScan[decor] ?: 0L) > 400L) {
                        lastScan[decor] = now
                        scan(decor)
                    }
                    true
                }
                observers[activity] = listener
                decor.viewTreeObserver.addOnPreDrawListener(listener)
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onDestroy", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                observers.remove(activity)?.let { listener ->
                    runCatching { activity.window?.decorView?.viewTreeObserver?.removeOnPreDrawListener(listener) }
                }
            }
        })
    }

    private fun scan(root: View) {
        val extras = BilibiliNativeSkinHooks.extras()
        val animated = extras[BilibiliThemeExtras.LOADING]
        val still = extras[BilibiliThemeExtras.LOADING_FRAME]
        val uri = BilibiliThemeRefreshContract.preferredAsset(animated, still)
        if (uri == null && applied.isEmpty()) return
        val pending = ArrayDeque<View>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val view = pending.removeFirst()
            if (isRefreshContainer(view)) {
                val indicator = indicatorOf(view as ViewGroup)
                if (indicator != null) {
                    val prior = applied[indicator]
                    val current = if (indicator is ImageView) indicator.drawable else indicator.background
                    if (uri == null) {
                        applied.remove(indicator)
                        if (prior != null && current === prior.theme) {
                            (current as? Animatable2)?.stop()
                            if (indicator is ImageView) indicator.setImageDrawable(prior.stock)
                            else indicator.background = prior.stock
                        }
                    } else if (prior?.path != uri || current !== prior.theme) {
                        val drawable = decode(animated) ?: decode(still)
                        if (drawable != null) {
                            val stock = if (prior != null && current === prior.theme) prior.stock else current
                            if (indicator is ImageView) indicator.setImageDrawable(drawable)
                            else indicator.background = drawable
                            applied[indicator] = Applied(uri, drawable, stock)
                            if (drawable is Animatable2) drawable.start()
                        }
                    }
                }
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
        }
    }

    private fun isRefreshContainer(view: View): Boolean = view is ViewGroup &&
        generateSequence(view.javaClass as Class<*>?) { it.superclass }.any {
            it.name == BilibiliThemeRefreshContract.SWIPE_REFRESH_LAYOUT ||
                it.name == "androidx.swiperefreshlayout.widget.SwipeRefreshLayout"
        }

    private const val OFFICIAL_INDICATOR = "tv.danmaku.bili.widget.swiperefresh.b"

    private val indicatorClasses = setOf(
        OFFICIAL_INDICATOR,
        "androidx.swiperefreshlayout.widget.a",
        "androidx.swiperefreshlayout.widget.CircleImageView",
    )

    private fun indicatorOf(container: ViewGroup): View? {
        // The official indicator is driven by GarbManager now; repainting it
        // here would replace the host's own animated BiliImageView drawable.
        val children = (0 until container.childCount).map(container::getChildAt)
            .filter { child -> !(dataLayerInstalled && child.javaClass.name == OFFICIAL_INDICATOR) }
        children.firstOrNull { it.javaClass.name in indicatorClasses }?.let { return it }
        return children.firstOrNull { child ->
            val chain = generateSequence(child.javaClass as Class<*>?) { it.superclass }
                .map { it.name }.toList()
            val content = chain.any { name ->
                listOf("RecyclerView", "ViewPager", "ComposeView", "NestedScrollView", "WebView",
                    "ScrollView", "ListView").any { name.contains(it) }
            }
            !content && child.width in 1..container.width / 2 && child.height in 1..container.height / 2
        }
    }

    private fun decode(uri: String?): Drawable? {
        if (uri == null) return null
        return runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(File(uri.removePrefix("file://"))))
        }.getOrNull()
    }
}
