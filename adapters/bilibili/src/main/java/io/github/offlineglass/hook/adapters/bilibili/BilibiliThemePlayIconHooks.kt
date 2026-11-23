package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.AbsSeekBar
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.Collections
import java.util.WeakHashMap
import java.lang.reflect.Method

/**
 * Player progress thumb. `middle_png` is the resting icon, `drag_left_png` is
 * the pressed/dragging variant; `static_icon_image` is the fallback preview.
 * Only player seek bars are touched, never settings or volume sliders.
 *
 * Every intercepted bar (both portrait/half-screen and fullscreen controllers) is
 * tracked weakly together with its stock thumb, so a skin switch or layout switch
 * can repaint bars that were mounted before or inflated after Activity resume.
 */
internal object BilibiliThemePlayIconHooks {
    private val lock = Any()
    private val refreshed = WeakHashMap<View, Long>()
    private val tracked = Collections.newSetFromMap(WeakHashMap<AbsSeekBar, Boolean>())
    private val originals = WeakHashMap<AbsSeekBar, Drawable>()
    private val appliedDrawables = Collections.newSetFromMap(WeakHashMap<Drawable, Boolean>())
    private val nativeWidgets = WeakHashMap<View, Method>()
    private var installed = false
    private var provider: () -> Context? = { null }
    @Volatile private var cachedKey: String? = null
    @Volatile private var cachedNormal: Bitmap? = null
    @Volatile private var cachedDragged: Bitmap? = null

    fun install(loader: ClassLoader, contextProvider: () -> Context?) {
        if (installed) return
        installed = true
        provider = contextProvider
        if (installNative(loader)) return
        runCatching {
            XposedBridge.hookAllMethods(AbsSeekBar::class.java, "setThumb", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val context = provider() ?: return
                    val view = param.thisObject as? AbsSeekBar ?: return
                    if (!isPlayerSeekBar(view, context)) return
                    val incoming = param.args[0] as? Drawable
                    synchronized(lock) {
                        tracked.add(view)
                        if (incoming != null && incoming !in appliedDrawables && !originals.containsKey(view)) {
                            originals[view] = incoming
                        }
                    }
                    if (incoming != null && incoming in appliedDrawables) return
                    param.args[0] = createThumbDrawable(context) ?: return
                }
            })
        }
        // Portrait / half-screen controllers often inflate SeekBars from XML
        // without calling setThumb() dynamically, or mount after onPostResume.
        runCatching {
            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? AbsSeekBar ?: return
                    val context = provider() ?: return
                    applyIfPlayerSeekBar(view, context)
                }
            })
        }
        runCatching {
            XposedBridge.hookAllMethods(View::class.java, "onVisibilityChanged", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? AbsSeekBar ?: return
                    if (!view.isShown) return
                    val context = provider() ?: return
                    applyIfPlayerSeekBar(view, context)
                }
            })
        }
        // Bars inflated in a different lifecycle still get a fresh pass.
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity)) return
                val context = provider() ?: return
                val decor = activity.window?.decorView ?: return
                refresh(decor, context)
                decor.postDelayed({ refresh(decor, context, force = true) }, 350L)
            }
        })
    }

    private fun installNative(loader: ClassLoader): Boolean {
        val params = runCatching {
            Class.forName("tv.danmaku.biliplayerv2.service.Video\$DisplayParams", false, loader)
        }.getOrNull() ?: return false
        val methods = mapOf(
            "getMiddleIcon" to BilibiliThemeExtras.PLAY_MIDDLE,
            "getDragLeftIcon" to BilibiliThemeExtras.PLAY_LEFT,
            "getDragRightIcon" to BilibiliThemeExtras.PLAY_RIGHT,
            "getSeekIconUrl1" to null,
            "getSeekIconUrl2" to null,
        ).map { (name, asset) ->
            val method = runCatching { params.getDeclaredMethod(name) }.getOrNull()
                ?.takeIf { it.returnType == String::class.java } ?: return false
            method to asset
        }
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            methods.forEach { (method, asset) ->
                hooks += XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val context = provider() ?: return
                        val middle = BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.PLAY_MIDDLE)
                            ?: BilibiliSkinExtrasStore.currentUri(context, BilibiliThemeExtras.PLAY_PREVIEW)
                            ?: return
                        param.result = when (asset) {
                            null -> ""
                            BilibiliThemeExtras.PLAY_MIDDLE -> middle
                            else -> BilibiliSkinExtrasStore.currentUri(context, asset) ?: middle
                        }
                    }
                })
            }
        }.onFailure {
            hooks.forEach { it.unhook() }
            return false
        }
        mapOf(
            "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3" to "M",
            "com.bilibili.playerbizcommon.widget.control.PlayerSeekWidget" to "B",
        ).forEach { (name, refresh) ->
            runCatching {
                val widget = Class.forName(name, false, loader).asSubclass(AbsSeekBar::class.java)
                val method = widget.getDeclaredMethod(refresh).apply { isAccessible = true }
                if (method.returnType == Void.TYPE) XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        synchronized(lock) { nativeWidgets[view] = method }
                    }
                })
            }
        }
        return true
    }

    /** Immediate repaint after a skin switch, including restoring the stock thumb. */
    fun refreshNow(context: Context) {
        val native = synchronized(lock) { nativeWidgets.toList() }
        native.forEach { (view, refresh) ->
            if (view.isAttachedToWindow) view.post { runCatching { refresh.invoke(view) } }
        }
        cachedKey = null
        cachedNormal = null
        cachedDragged = null
        val snapshot = synchronized(lock) { tracked.map { it to originals[it] } }
        snapshot.forEach { (view, stock) ->
            view.post {
                val target = createThumbDrawable(context) ?: stock
                if (target != null && view.thumb !== target) {
                    runCatching { view.thumb = target }
                }
            }
        }
    }

    private fun applyIfPlayerSeekBar(view: AbsSeekBar, context: Context) {
        if (!isPlayerSeekBar(view, context)) return
        val current = view.thumb
        synchronized(lock) {
            tracked.add(view)
            if (current != null && current !in appliedDrawables && !originals.containsKey(view)) {
                originals[view] = current
            }
        }
        val replacement = createThumbDrawable(context)
        val stock = synchronized(lock) { originals[view] }
        val target = replacement ?: stock ?: return
        if (current !== target && (replacement == null || current !in appliedDrawables)) {
            runCatching { view.thumb = target }
        }
    }

    private fun refresh(root: View?, context: Context, force: Boolean = false) {
        if (root == null) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - (refreshed[root] ?: 0L) < 250L) return
        refreshed[root] = now
        val pending = ArrayDeque<View>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val view = pending.removeFirst()
            if (view is AbsSeekBar) applyIfPlayerSeekBar(view, context)
            if (view is ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
        }
    }

    private fun isPlayerSeekBar(view: View, context: Context): Boolean {
        val ownName = entryName(view, context)
        if (EXCLUDED_KEYWORDS.any { ownName.contains(it, ignoreCase = true) }) return false
        if (ownName.contains("seek", ignoreCase = true) &&
            PLAYER_KEYWORDS.any { ownName.contains(it, ignoreCase = true) }
        ) {
            return true
        }
        val looksLikeProgressControl = ownName.isEmpty() ||
            PROGRESS_KEYWORDS.any { ownName.contains(it, ignoreCase = true) }
        if (!looksLikeProgressControl) return false
        var current = view.parent
        var depth = 0
        while (current is View && depth < 6) {
            val parentName = entryName(current, context)
            if (EXCLUDED_KEYWORDS.any { parentName.contains(it, ignoreCase = true) }) return false
            val className = current.javaClass.name
            if (PLAYER_KEYWORDS.any {
                parentName.contains(it, ignoreCase = true) || className.contains(it, ignoreCase = true)
            }) {
                return true
            }
            current = current.parent
            depth++
        }
        return false
    }

    private fun entryName(view: View, context: Context): String = runCatching {
        if (view.id == View.NO_ID) "" else context.resources.getResourceEntryName(view.id)
    }.getOrDefault("")

    private fun createThumbDrawable(context: Context): Drawable? {
        val key = listOf(
            BilibiliThemeExtras.PLAY_MIDDLE,
            BilibiliThemeExtras.PLAY_PREVIEW,
            BilibiliThemeExtras.PLAY_LEFT,
        ).mapNotNull { BilibiliSkinExtrasStore.currentUri(context, it) }.joinToString("|")
        if (key.isEmpty()) return null
        if (cachedKey != key || cachedNormal == null) {
            val rawNormal = bitmap(context, BilibiliThemeExtras.PLAY_MIDDLE)
                ?: bitmap(context, BilibiliThemeExtras.PLAY_PREVIEW) ?: return null
            val rawDragged = bitmap(context, BilibiliThemeExtras.PLAY_LEFT)
            val size = (28 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
            cachedNormal = Bitmap.createScaledBitmap(rawNormal, size, size, true)
            cachedDragged = rawDragged?.let { Bitmap.createScaledBitmap(it, size, size, true) }
            cachedKey = key
        }
        val normalBitmap = cachedNormal ?: return null
        val resting = BitmapDrawable(context.resources, normalBitmap)
        val draggedBitmap = cachedDragged
        val result: Drawable = if (draggedBitmap == null) {
            resting
        } else {
            StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), BitmapDrawable(context.resources, draggedBitmap))
                addState(intArrayOf(), resting)
            }
        }
        synchronized(lock) { appliedDrawables.add(result) }
        return result
    }

    private fun bitmap(context: Context, asset: String): Bitmap? {
        val uri = BilibiliSkinExtrasStore.currentUri(context, asset) ?: return null
        return runCatching { BitmapFactory.decodeFile(uri.removePrefix("file://")) }.getOrNull()
    }

    private val PLAYER_KEYWORDS = listOf("player", "controller", "bbplayer", "video", "playback")
    private val PROGRESS_KEYWORDS = listOf("seek", "progress", "timeline", "bar")
    private val EXCLUDED_KEYWORDS = listOf(
        "volume", "bright", "light", "danmaku", "danmu", "subtitle",
        "alpha", "scale", "speed", "font", "audio", "pitch", "voice", "setting",
    )
}
