package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.graphics.drawable.Drawable
import android.view.View
import java.lang.ref.WeakReference
import de.robv.android.xposed.XposedBridge

/** Only known native navigation/mini-player chrome is cleared. Page cards keep
 * their backgrounds; the pager must be allowed to draw behind the new glass.
 */
internal class NeteaseBottomChrome(activity: Activity) {
    private val activityRef = WeakReference(activity)
    private var header: View? = null
    private var nativeHeaderBottom = 0
    private var headerOwned = false
    private var loggedViewport = false
    private val surfaces = mutableListOf<Surface>()
    private var lastDiscovery = 0L

    private class Surface(val view: View, val hide: Boolean) {
        var background: Drawable? = view.background
        var foreground: Drawable? = view.foreground
        var alpha: Float = view.alpha
        fun clear() {
            // Preserve a new native skin if it is rebound while we own the view.
            view.background?.let { background = it; view.background = null }
            view.foreground?.let { foreground = it; view.foreground = null }
            if (hide && view.alpha != 0f) {
                alpha = view.alpha
                view.alpha = 0f
            }
        }
        fun restore() {
            view.background = background
            view.foreground = foreground
            if (hide) view.alpha = alpha
        }
    }

    /** Returns true if a new native layout pass is needed before capture. */
    fun apply(enabled: Boolean, hasMedia: Boolean): Boolean {
        if (!enabled) return restore()
        val activity = activityRef.get() ?: return false
        val now = android.os.SystemClock.uptimeMillis()
        if (header?.isAttachedToWindow != true || now - lastDiscovery >= 1_000L) {
            lastDiscovery = now
            fun find(name: String): View? {
                val id = activity.resources.getIdentifier(name, "id", activity.packageName)
                return if (id != 0) activity.findViewById(id) else null
            }
            val current = find("top_header")
            if (current !== header) {
                restoreHeader()
                header = current
                headerOwned = false
            }
            val nativeLayers = listOf(
                "navigationBarBackground", "navigationBarBackgroundPadLand",
                "navCenterBackground", "bottomNavDividerLine",
            )
            val playerSurfaces = listOf("minPlayerBarContainer")
            surfaces.removeAll { !it.view.isAttachedToWindow }
            for (name in nativeLayers + if (hasMedia) playerSurfaces else emptyList()) {
                val view = find(name) ?: continue
                if (surfaces.none { it.view === view }) surfaces += Surface(view, name in nativeLayers)
            }
        }
        var layoutChanged = false
        header?.let { view ->
            if (!headerOwned) {
                nativeHeaderBottom = view.paddingBottom
                headerOwned = true
            }
            if (view.paddingBottom != 0) {
                nativeHeaderBottom = view.paddingBottom
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, 0)
                layoutChanged = true
                if (!loggedViewport) {
                    loggedViewport = true
                    XposedBridge.log("[LiquidTab][MeloX] released native viewport bottom=$nativeHeaderBottom header=${view.javaClass.name}")
                }
            }
        }
        for (surface in surfaces) {
            if (surface.hide || hasMedia) surface.clear() else surface.restore()
        }
        return layoutChanged
    }

    private fun restoreHeader(): Boolean {
        val view = header ?: return false
        if (!headerOwned) return false
        headerOwned = false
        if (view.paddingBottom == nativeHeaderBottom) return false
        view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, nativeHeaderBottom)
        return true
    }

    fun restore(): Boolean {
        val changed = restoreHeader()
        surfaces.forEach(Surface::restore)
        surfaces.clear()
        return changed
    }
}
