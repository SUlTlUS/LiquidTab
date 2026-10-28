package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.util.WeakHashMap

/** 9.16.1 portrait detail tabs and the adjacent native Compose danmaku pill. */
internal object BilibiliPlaybackHeaderHooks {
    private val sessions = WeakHashMap<Activity, Session>()
    private val inputs = WeakHashMap<View, Boolean>()
    private val drawing = ThreadLocal<View?>()

    fun install(loader: ClassLoader) {
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name !in setOf(
                        "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity",
                        "com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity")) return
                if (activity.packageManager.getPackageInfo("tv.danmaku.bili", 0).longVersionCode != 9161100L) return
                sessions.getOrPut(activity) { Session(activity) }.start()
            }
        })
        for (method in listOf("onPause", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { sessions.remove(it)?.stop() }
                }
            })
        }
        // Scope only the known input's AndroidComposeView recording. Its text,
        // icons, switch state and semantics keep their native drawing paths.
        val owner = XposedHelpers.findClass("androidx.compose.ui.platform.AndroidComposeView", loader)
        val previous = WeakHashMap<XC_MethodHook.MethodHookParam, View?>()
        XposedBridge.hookAllMethods(owner, "dispatchDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                previous[param] = drawing.get()
                val view = param.thisObject as View
                drawing.set(generateSequence(view as View?) { it.parent as? View }
                    .firstOrNull { inputs[it] == true })
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                drawing.set(previous.remove(param))
            }
        })
    }

    fun suppressBackground(scope: Any): Boolean {
        val input = drawing.get() ?: return false
        val size = XposedHelpers.callMethod(scope, "getSize-NH-jbRc") as Long
        val width = Float.fromBits((size ushr 32).toInt())
        val height = Float.fromBits(size.toInt())
        val tolerance = 2f * input.resources.displayMetrics.density
        // Only the outer pill; keep the small danmaku switch's background.
        return width >= input.width - tolerance && height >= input.height - tolerance
    }

    private class Session(private val activity: Activity) : ViewTreeObserver.OnPreDrawListener {
        private val decor = activity.window.decorView as ViewGroup
        private var observer: ViewTreeObserver? = null
        private var config = HookConfigReader.read(activity, "tv.danmaku.bili")
        private var refreshAt = 0L
        private var scanAt = 0L
        private var chrome: Chrome? = null
        private var stopped = false
        private var failed = false

        fun start() {
            stopped = false
            if (observer === decor.viewTreeObserver) return
            observer = decor.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            decor.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (failed || stopped) return true
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (now >= refreshAt) {
                    refreshAt = now + 2_000L
                    HookConfigReader.readFreshAsync(activity, "tv.danmaku.bili") { value ->
                        if (!stopped && value != null) { config = value; decor.invalidate() }
                    }
                }
                if (!config.enabled || decor.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
                    chrome?.restore(); chrome = null
                    return@runCatching
                }
                if (chrome?.attached == false) { chrome?.restore(); chrome = null }
                if (chrome == null && now >= scanAt) {
                    scanAt = now + 250L
                    val page = decor.findViewById<ViewGroup>(0x7f090a66) ?: return@runCatching
                    val tabs = page.findViewById<ViewGroup>(0x7f092ffe) ?: return@runCatching
                    val input = page.findViewById<View>(0x7f090f4d) ?: return@runCatching
                    val pager = page.findViewById<ViewGroup>(0x7f0923f2) ?: return@runCatching
                    if (tabs.parent !== page || input.parent !== page || pager.parent !== page || tabs.height == 0) return@runCatching
                    chrome = Chrome(page, tabs, input, pager)
                }
                chrome?.update(config)
            }.onFailure {
                chrome?.restore(); chrome = null; failed = true
                report("native header retained: $it")
            }
            return true
        }

        fun stop() {
            stopped = true
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            chrome?.restore(); chrome = null
        }
    }

    private class Chrome(val page: ViewGroup, val tabs: ViewGroup, val input: View, val pager: ViewGroup) {
        private val params = pager.layoutParams
        private val topToTop = params.javaClass.getField("topToTop")
        private val topToBottom = params.javaClass.getField("topToBottom")
        private val originalTop = topToTop.getInt(params)
        private val originalBelow = topToBottom.getInt(params)
        private val ornaments = listOfNotNull<View>(page.findViewById(0x7f094553),
            page.findViewById(0x7f0940cb), page.findViewById(0x7f094557)).associateWith { it.alpha }
        private val fields = listOf(Surface(input))
        private val tabChrome = BilibiliPlaybackTabs(tabs)
        private val feeds = mutableMapOf<ViewGroup, Padding>()
        private val compose = mutableSetOf<View>()
        private var nextScan = 0L
        val attached: Boolean get() = page.isAttachedToWindow && tabs.isAttachedToWindow && input.isAttachedToWindow

        init {
            check(originalBelow == tabs.id) { "Unexpected playback pager constraint" }
            topToBottom.setInt(params, -1)
            topToTop.setInt(params, 0)
            pager.requestLayout()
            inputs[input] = true
            input.invalidate()
            BilibiliComposeInsets.requestContentMeasure(input)
            report("attached native tabs/danmaku pager overlay")
        }

        fun update(config: GlassConfig) {
            ornaments.keys.forEach { if (it.alpha != 0f) it.alpha = 0f }
            // Native page transitions may reapply the original constraints.
            if (topToBottom.getInt(params) == tabs.id) {
                topToBottom.setInt(params, -1); topToTop.setInt(params, 0); pager.requestLayout()
            }
            val inset = tabs.bottom
            val now = SystemClock.uptimeMillis()
            if (now >= nextScan) {
                nextScan = now + 250L
                val pending = ArrayDeque<View>(); pending.add(pager)
                var count = 0
                while (pending.isNotEmpty() && count++ < 4_000) {
                    val view = pending.removeFirst()
                    if (view !== pager && view.width >= pager.width * 0.8f && view.height >= pager.height * 0.6f) {
                        val recycler = generateSequence(view.javaClass as Class<*>?) { it.superclass }
                            .any { it.name == "androidx.recyclerview.widget.RecyclerView" }
                        if (recycler && view is ViewGroup) {
                            feeds.getOrPut(view) { Padding(view) }.apply(inset)
                            continue
                        }
                        if (view.javaClass.name == "androidx.compose.ui.platform.ComposeView") {
                            compose += view; BilibiliComposeInsets.set(view, inset)
                            continue
                        }
                    }
                    if (view is ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
                }
            }
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> page.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            fields.forEach { it.update(config, dark, pager) }
            tabChrome.update(config, dark, pager)
        }

        fun restore() {
            inputs.remove(input)
            topToTop.takeIf { it.getInt(params) == 0 }?.setInt(params, originalTop)
            topToBottom.takeIf { it.getInt(params) == -1 }?.setInt(params, originalBelow)
            ornaments.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
            feeds.values.forEach { it.restore() }
            compose.forEach { BilibiliComposeInsets.remove(it) }
            fields.forEach { it.restore() }
            tabChrome.restore()
            pager.requestLayout(); input.invalidate()
            BilibiliComposeInsets.requestContentMeasure(input)
        }
    }

    private class Surface(private val view: View) {
        private var native: Drawable? = view.background
        private val glass = BilibiliTopBarGlass(view).apply {
            cornerRadiusDp = 20f
            inputSurface = true
        }
        fun update(config: GlassConfig, dark: Boolean, source: View) {
            if (view.background !== glass) { native = view.background; view.background = glass }
            glass.backdropBaseColor = if (dark) 0xff17181a.toInt() else android.graphics.Color.WHITE
            glass.update(config, dark, source)
            if (source.isDirty) glass.refreshBackdrop()
        }
        fun restore() {
            if (view.background === glass) view.background = native
            glass.release()
        }
    }

    private class Padding(private val view: ViewGroup) {
        private val top = view.paddingTop
        private val clip = view.clipToPadding
        private var applied = -1
        fun apply(inset: Int) {
            applied = top + inset
            if (view.paddingTop != applied) view.setPadding(view.paddingLeft, applied, view.paddingRight, view.paddingBottom)
            view.clipToPadding = false
        }
        fun restore() {
            if (view.paddingTop == applied) view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
            view.clipToPadding = clip
        }
    }

    private fun report(message: String) {
        XposedBridge.log("[LiquidTab][PlaybackHeader] $message")
        android.util.Log.i("LiquidTabPlayback", message)
    }
}
