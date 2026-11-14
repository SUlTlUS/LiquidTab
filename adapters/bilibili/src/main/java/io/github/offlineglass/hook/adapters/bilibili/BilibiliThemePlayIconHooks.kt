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

/**
 * Player progress thumb. `middle_png` is the resting icon, `drag_left_png` is
 * the pressed/dragging variant; `static_icon_image` is the fallback preview.
 * Only player seek bars are touched, never settings or volume sliders.
 *
 * Every intercepted bar is tracked weakly together with its stock thumb, so a
 * skin switch can repaint bars that were mounted long before the switch --
 * without waiting for an Activity resume or a polling scan.
 */
internal object BilibiliThemePlayIconHooks {
    private val lock = Any()
    private val refreshed = WeakHashMap<View, Long>()
    private val tracked = Collections.newSetFromMap(WeakHashMap<AbsSeekBar, Boolean>())
    private val originals = WeakHashMap<AbsSeekBar, Drawable>()
    private var installed = false
    private var provider: () -> Context? = { null }
    @Volatile private var cachedKey: String? = null
    @Volatile private var cachedThumb: Drawable? = null

    fun install(loader: ClassLoader, contextProvider: () -> Context?) {
        if (installed) return
        installed = true
        provider = contextProvider
        runCatching {
            XposedBridge.hookAllMethods(AbsSeekBar::class.java, "setThumb", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val context = provider() ?: return
                    val view = param.thisObject as? AbsSeekBar ?: return
                    if (!isPlayerSeekBar(view, context)) return
                    val stock = param.args[0] as? Drawable
                    synchronized(lock) {
                        tracked.add(view)
                        if (stock != null && !originals.containsKey(view)) originals[view] = stock
                    }
                    param.args[0] = thumb(context) ?: return
                }
            })
        }
        // Bars inflated in a different lifecycle still get a fresh pass.
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (!BilibiliApkContract.isTarget(activity)) return
                val context = provider() ?: return
                refresh(activity.window?.decorView, context)
            }
        })
    }

    /** Immediate repaint after a skin switch, including restoring the stock thumb. */
    fun refreshNow(context: Context) {
        cachedKey = null
        cachedThumb = null
        val replacement = thumb(context)
        val snapshot = synchronized(lock) { tracked.map { it to originals[it] } }
        snapshot.forEach { (view, stock) ->
            view.post { runCatching { view.thumb = replacement ?: stock } }
        }
    }

    private fun refresh(root: View?, context: Context) {
        if (root == null) return
        val now = SystemClock.uptimeMillis()
        if (now - (refreshed[root] ?: 0L) < 250L) return
        refreshed[root] = now
        val replacement = thumb(context)
        val pending = ArrayDeque<View>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val view = pending.removeFirst()
            if (view is AbsSeekBar && isPlayerSeekBar(view, context)) {
                val stock = synchronized(lock) { originals[view] }
                runCatching { view.thumb = replacement ?: stock }
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
        }
    }

    private fun isPlayerSeekBar(view: View, context: Context): Boolean {
        val name = runCatching {
            if (view.id == View.NO_ID) "" else context.resources.getResourceEntryName(view.id)
        }.getOrDefault("")
        return name.contains("seek", ignoreCase = true) &&
            listOf("player", "controller", "bbplayer").any { name.contains(it, ignoreCase = true) }
    }

    private fun thumb(context: Context): Drawable? {
        val key = listOf(BilibiliThemeExtras.PLAY_MIDDLE, BilibiliThemeExtras.PLAY_PREVIEW,
            BilibiliThemeExtras.PLAY_LEFT).mapNotNull { BilibiliSkinExtrasStore.currentUri(context, it) }
            .joinToString("|")
        if (key.isEmpty()) return null
        cachedThumb?.takeIf { cachedKey == key }?.let { return it }
        val normal = bitmap(context, BilibiliThemeExtras.PLAY_MIDDLE)
            ?: bitmap(context, BilibiliThemeExtras.PLAY_PREVIEW) ?: return null
        val dragged = bitmap(context, BilibiliThemeExtras.PLAY_LEFT)
        val size = (28 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        fun scaled(source: Bitmap) = BitmapDrawable(context.resources,
            Bitmap.createScaledBitmap(source, size, size, true))
        val resting = scaled(normal)
        val result: Drawable = if (dragged == null) resting else StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), scaled(dragged))
            addState(intArrayOf(), resting)
        }
        cachedKey = key
        cachedThumb = result
        return result
    }

    private fun bitmap(context: Context, asset: String): Bitmap? {
        val uri = BilibiliSkinExtrasStore.currentUri(context, asset) ?: return null
        return runCatching { BitmapFactory.decodeFile(uri.removePrefix("file://")) }.getOrNull()
    }
}
