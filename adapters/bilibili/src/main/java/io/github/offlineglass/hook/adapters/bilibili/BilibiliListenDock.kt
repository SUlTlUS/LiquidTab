package io.github.offlineglass.hook.adapters.bilibili

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmapOrNull
import com.lladlam.melox.ui.player.MeloXIOSMiniPlayer
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.VerticalScrollGesture
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Projects the app's in-window listen panel into the existing bottom-bar player slot. */
internal object BilibiliListenDock {
    private val main = Handler(Looper.getMainLooper())
    private val attached = linkedSetOf<Panel>()
    private val visibleHosts = WeakHashMap<GlassHostLayout, Unit>()
    private val mounted = WeakHashMap<GlassHostLayout, Panel>()
    private val playButtons = WeakHashMap<View, WeakReference<Panel>>()
    @Volatile private var hasPlayButtons = false
    private val hiddenWindows = mutableMapOf<View, FloatWindow>()
    private var installed = false

    fun install() {
        if (installed) return
        // Preserve the controller's layout updates while the native window is hidden.
        val updateLayout = XposedHelpers.findClass("android.view.WindowManagerGlobal", null).getDeclaredMethod(
            "updateViewLayout", View::class.java, ViewGroup.LayoutParams::class.java,
        )
        XposedBridge.hookMethod(updateLayout, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (hiddenWindows.isEmpty() || Looper.myLooper() != Looper.getMainLooper()) return
                val window = hiddenWindows[param.args[0] as? View] ?: return
                val native = param.args[1] as? WindowManager.LayoutParams ?: return
                window.nativeParams = native.copy()
                param.args[1] = native.copy().apply {
                    alpha = 0f
                    flags = (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
                }
            }
        })
        val setVisibility = View::class.java.getMethod("setVisibility", Int::class.javaPrimitiveType)
        XposedBridge.hookMethod(setVisibility, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (hiddenWindows.isEmpty() || Looper.myLooper() != Looper.getMainLooper()) return
                val window = hiddenWindows[param.thisObject as View] ?: return
                val requested = param.args[0] as Int
                if (window.nativeVisibility != requested) {
                    window.nativeVisibility = requested
                    invalidateHosts()
                }
                if (requested == View.VISIBLE) param.args[0] = View.INVISIBLE
            }
        })
        val inflate = LayoutInflater::class.java.getMethod(
            "inflate", Int::class.javaPrimitiveType, ViewGroup::class.java, Boolean::class.javaPrimitiveType,
        )
        XposedBridge.hookMethod(inflate, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val panel = param.result as? View ?: return
                if (panel === param.args[1] || !BilibiliApkContract.isTarget(panel.context)) return
                val listenLayout = BilibiliApkContract.resource(panel.context, "player_listen_mode_panel", "layout")
                if (listenLayout != 0 && param.args[0] == listenLayout) Panel.bind(panel)
            }
        })
        val setPlayListener = View::class.java.getMethod("setOnClickListener", View.OnClickListener::class.java)
        XposedBridge.hookMethod(setPlayListener, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!hasPlayButtons) return
                val button = param.thisObject as? View ?: return
                val panel = synchronized(playButtons) {
                    hasPlayButtons = playButtons.isNotEmpty()
                    playButtons[button]?.get()
                } ?: return
                panel.bindPlayback(param.args[0] as? View.OnClickListener)
            }
        })
        installed = true
    }

    fun onChromeVisibilityChanged(host: GlassHostLayout, visible: Boolean) {
        if (visible) visibleHosts[host] = Unit else visibleHosts.remove(host)
        mounted[host]?.refresh()
        if (visible) host.postInvalidateOnAnimation()
    }

    private fun source(host: GlassHostLayout): Panel? {
        if (host !in visibleHosts || attached.isEmpty() ||
            !host.meloXConfig.enabled || !host.meloXConfig.pageHooks.listenPlayer) return null
        val decor = host.activityForAdapter()?.window?.peekDecorView() ?: return null
        return attached.lastOrNull { it.belongsTo(decor) }
    }

    fun hasPlayer(host: GlassHostLayout): Boolean = source(host) != null

    fun isMinimized(host: GlassHostLayout): Boolean = mounted[host]?.minimized == true

    fun expandIfMinimized(host: GlassHostLayout): Boolean = mounted[host]?.expandIfMinimized() == true

    fun onWindowTouch(host: GlassHostLayout, event: MotionEvent) {
        mounted[host]?.onWindowTouch(event)
    }

    @Composable
    fun MiniPlayer(host: GlassHostLayout, compactProgress: Float) {
        val panel = source(host) ?: return
        DisposableEffect(host, panel) {
            mounted[host] = panel
            panel.mount(host)
            onDispose {
                if (mounted[host] === panel) mounted.remove(host)
                panel.unmount(host)
            }
        }
        val ui = panel.ui.value
        val playback = remember(panel, ui) {
            MeloXPlaybackUiState(
                queue = ui.queue,
                currentIndex = ui.currentIndex,
                isPlaying = ui.playing,
                onNext = { panel.skip(next = true) },
                onPrevious = { panel.skip(next = false) },
                onTogglePlayPause = panel::togglePlayback,
            )
        }
        MeloXIOSMiniPlayer(
            state = playback,
            onExpand = panel::openPlayer,
            compactProgress = compactProgress,
            dynamicGlassEnabled = host.meloXConfig.liquidGlassEnabled,
            applyPlayerArtworkScale = false,
            showArtist = false,
            leadingControl = { SeekButton(panel, forward = false, hasSession = ui.hasSession) },
            trailingControl = { SeekButton(panel, forward = true, hasSession = ui.hasSession) },
        )
    }

    @Composable
    private fun SeekButton(panel: Panel, forward: Boolean, hasSession: Boolean) {
        val pixels = with(LocalDensity.current) { 22.dp.roundToPx() }
        val icon = remember(panel, forward, pixels) { panel.seekIcon(forward, pixels) }
        val enabled = hasSession && panel.canSeek(forward)
        val color = MaterialTheme.colorScheme.onSurface
        val tint = if (enabled) color else color.copy(alpha = 0.38f)
        val label = when {
            panel.minimized -> "展开底栏"
            forward -> "快进 15 秒"
            else -> "后退 15 秒"
        }
        Box(
            modifier = Modifier.size(36.dp).clip(CircleShape).semantics { contentDescription = label }
                .clickable(enabled = enabled || panel.minimized, role = Role.Button) { panel.seek(forward) },
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) Image(icon, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(tint))
            else Text(if (forward) "+15" else "−15", color = tint, fontSize = 12.sp)
        }
    }

    private class Panel(
        private val view: View,
        private val expandedCard: View,
        private val play: View,
        private val capsuleCover: View,
        private val rewind: View?,
        private val forward: View?,
    ) : View.OnAttachStateChangeListener {
        val ui = mutableStateOf(BilibiliListenPlayback.Snapshot())
        var minimized by mutableStateOf(false)
            private set
        private val gesture = VerticalScrollGesture(ViewConfiguration.get(view.context).scaledTouchSlop.toFloat())
        private var playback: BilibiliListenPlayback? = null
        private var host = WeakReference<GlassHostLayout>(null)
        private var window: FloatWindow? = null
        private var windowFailed = false
        private val poll = Runnable { refresh() }

        fun bindPlayback(listener: View.OnClickListener?) {
            playback = listener?.let { BilibiliListenPlayback.resolve(it, view) }
            invalidateHosts()
        }

        fun belongsTo(decor: View): Boolean {
            if (windowFailed || playback == null) return false
            val root = view.rootView
            if (root === decor) return false
            if (!(hiddenWindows[root]?.wouldShow(view) ?: view.isShown)) return false
            val attrs = root.layoutParams as? WindowManager.LayoutParams ?: return false
            if (attrs.type !in WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW until
                WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW) return false
            val token = attrs.token ?: return false
            return token == decor.windowToken || token == (decor.layoutParams as? WindowManager.LayoutParams)?.token
        }

        override fun onViewAttachedToWindow(v: View) {
            windowFailed = false
            attached.add(this)
            v.post { invalidateHosts() }
        }

        override fun onViewDetachedFromWindow(v: View) {
            attached.remove(this)
            release()
            ui.value = BilibiliListenPlayback.Snapshot()
            invalidateHosts()
        }

        fun mount(host: GlassHostLayout) {
            this.host = WeakReference(host)
            refresh()
        }

        fun unmount(host: GlassHostLayout) {
            if (this.host.get() !== host) return
            this.host.clear()
            release()
        }

        fun refresh() {
            main.removeCallbacks(poll)
            val host = host.get()
            if (host == null || source(host) !== this) {
                release()
                return
            }
            if (window == null) {
                val manager = host.activityForAdapter()?.windowManager ?: return
                val root = view.rootView
                val attrs = root.layoutParams as? WindowManager.LayoutParams ?: return
                window = FloatWindow(root, manager, attrs.copy())
                if (window?.hide() != true) {
                    window = null
                    windowFailed = true
                    host.postInvalidateOnAnimation()
                    return
                }
            }
            playback?.snapshot()?.let { ui.value = it }
            main.postDelayed(poll, 250L)
        }

        fun openPlayer() {
            if (!isActive() || expandIfMinimized()) return
            if (playback?.hasSession() == true) expandedCard.performClick() else capsuleCover.performClick()
            refresh()
        }

        fun onWindowTouch(event: MotionEvent) {
            if (event.pointerCount != 1 || window == null) {
                gesture.cancel()
                return
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isActive()) gesture.begin(event.rawX, event.rawY) else gesture.cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    val upward = gesture.move(event.rawX, event.rawY) ?: return
                    updateMinimized(upward)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gesture.cancel()
            }
        }

        fun togglePlayback() {
            if (!isActive() || expandIfMinimized()) return
            if (playback?.hasSession() == true) play.performClick() else capsuleCover.performClick()
            refresh()
        }

        fun skip(next: Boolean) {
            if (!isActive()) return
            playback?.skip(next)
            refresh()
        }

        fun canSeek(forward: Boolean): Boolean = seekControl(forward)?.hasOnClickListeners() == true

        fun seek(forward: Boolean) {
            if (!isActive() || expandIfMinimized()) return
            if (playback?.hasSession() == true) seekControl(forward)?.performClick()
        }

        fun expandIfMinimized(): Boolean {
            if (!minimized) return false
            updateMinimized(false)
            return true
        }

        private fun updateMinimized(value: Boolean) {
            if (minimized == value) return
            minimized = value
            host.get()?.postInvalidateOnAnimation()
        }

        fun seekIcon(forward: Boolean, sizePx: Int) = runCatching {
            val native = (seekControl(forward) as? ImageView)?.drawable
            val icon = native?.constantState?.newDrawable(view.resources) ?: native
            icon?.toBitmapOrNull(sizePx, sizePx)?.asImageBitmap()
        }.getOrNull()

        private fun seekControl(forward: Boolean) = if (forward) this.forward else rewind

        private fun isActive() = host.get()?.let { source(it) === this } == true

        private fun release() {
            main.removeCallbacks(poll)
            gesture.cancel()
            minimized = false
            window?.restore()
            window = null
        }

        companion object {
            fun bind(view: View) {
                val play = view.child<View>("listen_card_play_pause") ?: return
                val panel = Panel(
                    view,
                    view.child<View>("listen_expanded_card") ?: return,
                    play,
                    view.child<View>("listen_capsule_cover") ?: return,
                    view.child<View>("listen_card_rewind"),
                    view.child<View>("listen_card_forward"),
                )
                synchronized(playButtons) {
                    playButtons[play] = WeakReference(panel)
                    hasPlayButtons = true
                }
                view.addOnAttachStateChangeListener(panel)
                if (view.isAttachedToWindow) panel.onViewAttachedToWindow(view)
            }
        }
    }

    private class FloatWindow(
        private val root: View,
        private val manager: WindowManager,
        var nativeParams: WindowManager.LayoutParams,
    ) {
        var nativeVisibility = root.visibility

        fun wouldShow(panel: View): Boolean {
            if (!root.isAttachedToWindow || nativeVisibility != View.VISIBLE) return false
            var child = panel
            while (child !== root) {
                if (child.visibility != View.VISIBLE) return false
                child = child.parent as? View ?: return false
            }
            return true
        }

        fun hide(): Boolean {
            hiddenWindows[root] = this
            val hidden = runCatching {
                manager.updateViewLayout(root, nativeParams)
                // A transparent WindowManager surface still draws. Hiding its root
                // lets ViewRootImpl stop drawing without detaching the controller.
                root.visibility = nativeVisibility
                val attrs = root.layoutParams as WindowManager.LayoutParams
                root.visibility != View.VISIBLE && attrs.alpha == 0f &&
                    attrs.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
            }.getOrDefault(false)
            if (!hidden) restore()
            return hidden
        }

        fun restore() {
            if (hiddenWindows[root] !== this) return
            hiddenWindows.remove(root)
            if (root.isAttachedToWindow) runCatching { manager.updateViewLayout(root, nativeParams) }
            root.visibility = nativeVisibility
        }
    }

    private fun invalidateHosts() = visibleHosts.keys.toList().forEach { it.postInvalidateOnAnimation() }

    private inline fun <reified T : View> View.child(name: String): T? = findViewById<View>(biliId(name)) as? T

    private fun WindowManager.LayoutParams.copy() = WindowManager.LayoutParams().also { it.copyFrom(this) }
}
