package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Playback collapsed comment bar: one shared glass canvas, native controls untouched. */
internal object BilibiliCommentInputHooks {
    private val sessions = WeakHashMap<View, WeakReference<Session>>()

    fun install(param: XC_LoadPackage.LoadPackageParam) {
        BilibiliCommentCompose.install(param.classLoader)
        XposedBridge.hookAllMethods(LayoutInflater::class.java, "inflate", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val result = param.getResult() as? View ?: return
                if (!BilibiliApkContract.isTarget(result.context)) return
                val row = result.findViewById<View>(result.biliId("fake_input_layout"))
                if (row != null) register(row)
            }
        })
        // Also catch reused/preinflated rows independently of inflater overloads.
        XposedBridge.hookAllMethods(View::class.java, "dispatchAttachedToWindow", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                if (view.id != View.NO_ID && view.id == view.biliId("fake_input_layout")) register(view)
            }
        })
        // Actual comment3 attachment: dl.c / hl.c, c(ViewGroup). The host is reused by
        // both the main list and the reply-detail layer.
        val host = runCatching { BilibiliApkContract.resolveClass(param.classLoader, listOf("dl.c", "hl.c")) { type ->
            View::class.java.isAssignableFrom(type) && type.declaredMethods.any { it.name == "c" &&
                it.parameterTypes.toList() == listOf(ViewGroup::class.java) }
        } }.getOrNull()
        if (host != null && host.declaredMethods.any { it.name == "c" &&
                it.parameterTypes.toList() == listOf(ViewGroup::class.java) }) {
            XposedBridge.hookAllMethods(host, "c", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject as? View ?: return
                    owner.findViewById<View>(owner.biliId("fake_input_layout"))?.let { register(it) }
                }
            })
        }
        for (name in listOf(
            "com.bilibili.app.comment3.ui.view.CommentMainLayer",
            "com.bilibili.app.comment3.ui.view.CommentDetailLayer")) {
            val layer = runCatching { XposedHelpers.findClass(name, param.classLoader) }.getOrNull() ?: continue
            val getter = layer.declaredMethods.singleOrNull { it.parameterCount == 0 && it.returnType == host } ?: continue
            XposedBridge.hookAllMethods(layer, getter.name, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = param.getResult() as? View ?: return
                    owner.findViewById<View>(owner.biliId("fake_input_layout"))?.let { register(it) }
                }
            })
        }
    }

    private fun register(root: View) {
        runCatching {
            if (!BilibiliApkContract.isTarget(root.context)) return
            sessions[root]?.get()?.let { it.ensureObserver(); return }
            val input = root.findViewById<View>(root.biliId("input"))
            val expected = root.biliId("fake_input_layout")
            if (root.id != expected || input == null) return
            // Widget factories changed across 9.16 -> 9.19 (TextView/ImageView
            // subclasses were replaced). The resource structure is the contract;
            // requiring exact widget classes silently dropped the whole row.
            sessions[root] = WeakReference(Session(root).also { it.start() })
        }
    }

    private class Session(private val root: View) :
        ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private var config = HookConfigReader.read(root.context, "tv.danmaku.bili")
        private var nextConfig = 0L
        private var nextScan = 0L
        private var observing = false
        private var observer: ViewTreeObserver? = null
        private var failed = false
        private var source: View? = null
        private var storyChrome: BilibiliStoryCommentChrome? = null
        private var barGlass: BilibiliCommentBarGlass? = null
        private var fieldView: View? = null
        private var emojiView: View? = null
        private val backgrounds = mutableMapOf<View, Background>()
        private var clipToOutline = false
        private var clipToOutlineTaken = false

        fun start() {
            root.addOnAttachStateChangeListener(this)
            if (root.isAttachedToWindow) onViewAttachedToWindow(root)
        }

        override fun onViewAttachedToWindow(v: View) {
            observing = true
            ensureObserver()
            root.invalidate()
        }

        fun ensureObserver() {
            if (!root.isAttachedToWindow) return
            val current = root.viewTreeObserver
            if (observer === current && current.isAlive) return
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            current.addOnPreDrawListener(this)
            observer = current
            observing = true
            root.invalidate()
        }

        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            observing = false
            restore()
            // A fragment may reattach its same View without reinflating it.
            nextScan = 0L
        }

        override fun onPreDraw(): Boolean {
            if (failed) return true
            runCatching { update() }.onFailure {
                failed = true
                restore()
            }
            return true
        }

        private fun update() {
            val now = SystemClock.uptimeMillis()
            if (now >= nextConfig) {
                nextConfig = now + 2_000L
                BilibiliConfigSync.refresh(root.context) { value ->
                    if (value != null && config != value) {
                        config = value
                        if (observing) root.invalidate()
                    }
                }
            }
            val playback = isPortraitPlayback(root)
            if (!config.enabled || !config.pageHooks.playback || !playback) { restore(); return }
            if (!root.isShown || root.width <= 0 || root.height <= 0) return
            if (now >= nextScan) {
                nextScan = now + 250L
                scan()
                if (storyChrome == null) {
                    // A late Story attach clears the row background. Put the
                    // native plate back first so it records the real original
                    // instead of our shared drawable.
                    backgrounds[root]?.restore()
                    storyChrome = BilibiliStoryCommentChrome.attach(root)
                }
                storyChrome?.update()
                source = storyChrome?.source ?: findSource(root)
            }
            val field = fieldView ?: return
            val dark = when (config.themeMode) {
                GlassConfig.THEME_LIGHT -> false
                GlassConfig.THEME_DARK -> true
                else -> root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            val glass = barGlass ?: BilibiliCommentBarGlass(root).also { barGlass = it }
            glass.bindNativeContent(field, emojiView)
            glass.setGeometry(
                BilibiliCommentBarGlass.rectIn(root, field),
                emojiView?.let { BilibiliCommentBarGlass.rectIn(root, it) },
            )
            glass.update(config, dark, source, BilibiliCommentBarGlass.baseColor(source, dark))
            // One shared canvas on the row; child backgrounds would otherwise
            // paint over the two fused surfaces.
            backgrounds.getOrPut(root) { Background(root) }.apply(glass)
            listOfNotNull(field, emojiView).forEach { child ->
                backgrounds.getOrPut(child) { Background(child) }.apply(null)
            }
            if (!clipToOutlineTaken) {
                clipToOutlineTaken = true
                clipToOutline = root.clipToOutline
                root.clipToOutline = false
            }
        }

        private fun scan() {
            val input = root.findViewById<View>(root.biliId("input"))
            val emoji = root.findViewById<View>(root.biliId("emotion"))?.takeIf { it.isAttachedToWindow }
            fieldView = input?.takeIf { it.isAttachedToWindow }
            emojiView = emoji
            backgrounds.keys.filter { it !== root && it !== fieldView && it !== emojiView }.toList()
                .forEach { backgrounds.remove(it)?.restore() }
        }

        private fun restore() {
            // Release our backgrounds first, then let the story chrome restore
            // the plates it cleared on the same row.
            backgrounds.values.forEach { it.restore() }
            backgrounds.clear()
            barGlass?.release()
            barGlass = null
            fieldView = null
            emojiView = null
            if (clipToOutlineTaken) {
                root.clipToOutline = clipToOutline
                clipToOutlineTaken = false
            }
            storyChrome?.restore()
            storyChrome = null
            source = null
            nextScan = 0L
        }
    }

    private class Background(private val view: View) {
        private var original = view.background
        private var applied: Drawable? = original
        private var active = false
        fun apply(value: Drawable?) {
            if (!active || view.background !== applied) original = view.background
            if (view.background !== value) setBackground(view, value)
            applied = value
            active = true
        }
        fun restore() {
            if (active && view.background === applied) setBackground(view, original)
            active = false
        }
    }

    private fun setBackground(view: View, drawable: Drawable?) {
        // Drawable replacement must not change measured text or IME geometry.
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        val bottom = view.paddingBottom
        view.background = drawable
        if (view.paddingLeft != left || view.paddingTop != top || view.paddingRight != right || view.paddingBottom != bottom) {
            view.setPadding(left, top, right, bottom)
        }
    }

    private fun descendants(root: View): List<View> {
        val result = mutableListOf<View>()
        val pending = ArrayDeque<View>()
        pending.add(root)
        while (pending.isNotEmpty() && result.size < 4_000) {
            val view = pending.removeFirst()
            result += view
            if (view is ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
        }
        return result
    }

    private fun findSource(target: View): View? {
        val ancestors = generateSequence(target as View?) { it.parent as? View }.toSet()
        // Start at this strip's owner, not the whole window. A reply layer can
        // coexist with a larger main list underneath (or in another window).
        for (owner in generateSequence(target.parent as? View) { it.parent as? View }) {
            val candidates = descendants(owner).filter { view ->
                view !in ancestors && view.isShown && view.width >= target.width * 0.6f &&
                    view.height > 0 && generateSequence(view.javaClass as Class<*>?) { it.superclass }.any {
                        it.name == "androidx.recyclerview.widget.RecyclerView"
                    } && generateSequence(view as View?) { it.parent as? View }.none { it === target }
            }
            if (candidates.isNotEmpty()) return candidates.firstOrNull { it.id == target.biliId("cmt3_recycler") }
                ?: candidates.maxByOrNull { it.width.toLong() * it.height }
            // Do not escape a recognized comment layer and sample a different page.
            if (owner.findViewById<View>(target.biliId("cmt3_fake_input_bar_container")) != null &&
                owner.findViewById<View>(target.biliId("cmt3_swipe_refresh")) != null) return null
        }
        return null
    }

    private fun activityFor(view: View): Activity? = generateSequence(view.context) { context ->
        (context as? ContextWrapper)?.baseContext?.takeUnless { it === context }
    }.take(12).filterIsInstance<Activity>().firstOrNull()

    internal fun isPortraitPlayback(view: View): Boolean {
        if (view.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return false
        val activity = activityFor(view) ?: return false
        return generateSequence(activity.javaClass as Class<*>?) { it.superclass }.any {
            it.name == "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity" ||
                it.name == "com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity" ||
                it.name == "com.bilibili.video.story.StoryVideoActivity"
        }
    }

}
