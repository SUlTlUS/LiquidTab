package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.ref.WeakReference

/** The stationary infinity placeholder sits BEHIND the loaded feed as a sibling.
 * Its rounded GradientDrawable leaks through transparent list rows after the
 * viewport is extended. Keep native layout/binding, hide only this loaded-feed
 * fallback, and restore it whenever actual feed data is absent.
 */
internal class NeteaseInfinityPlaceholder(activity: Activity) {
    private val activityRef = WeakReference(activity)
    private val states = mutableListOf<State>()
    private var lastScan = 0L
    private var logged = false

    private class State(val view: View, val recycler: View) {
        var alpha = view.alpha
        val accessibility = view.importantForAccessibility
        var hidden = false
        fun hide() {
            if (view.alpha != 0f) alpha = view.alpha
            view.alpha = 0f
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            hidden = true
        }
        fun restore() {
            if (!hidden) return
            view.alpha = alpha
            view.importantForAccessibility = accessibility
            hidden = false
        }
    }

    fun update(enabled: Boolean) {
        if (!enabled) {
            restore()
            return
        }
        val activity = activityRef.get() ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 350L) return
        lastScan = now
        states.removeAll {
            if (!it.view.isAttachedToWindow || !it.recycler.isAttachedToWindow) {
                it.restore()
                true
            } else false
        }
        val recyclerId = activity.resources.getIdentifier("mixContainerRecyclerView", "id", activity.packageName)
        if (recyclerId == 0) return
        fun discover(view: View) {
            if (view.javaClass.name == PLACEHOLDER && states.none { it.view === view }) {
                val parent = view.parent as? ViewGroup
                val recycler = parent?.findViewById<View>(recyclerId)
                if (recycler != null && recycler !== view) states += State(view, recycler)
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) discover(view.getChildAt(index))
        }
        activity.findViewById<View>(android.R.id.content)?.let(::discover)
        for (state in states) {
            val hasFeed = state.recycler.isShown && state.recycler.width > 0 && state.recycler.height > 0 &&
                runCatching {
                    val adapter = XposedHelpers.callMethod(state.recycler, "getAdapter")
                    adapter != null && (XposedHelpers.callMethod(adapter, "getItemCount") as Int) > 0
                }.getOrDefault(false)
            if (hasFeed) {
                state.hide()
                if (!logged) {
                    logged = true
                    XposedBridge.log("[LiquidTab][MeloX] hide stationary infinity placeholder behind loaded feed")
                }
            } else state.restore()
        }
    }

    fun suppressesTouch(view: View): Boolean = states.any { it.view === view && it.hidden }

    fun restore() {
        states.forEach(State::restore)
        states.clear()
        lastScan = 0L
    }

    companion object {
        private const val PLACEHOLDER = "com.netease.cloudmusic.discovery.view.module.infinity.view.HomePageInfinityPlaceholderView"
    }
}
