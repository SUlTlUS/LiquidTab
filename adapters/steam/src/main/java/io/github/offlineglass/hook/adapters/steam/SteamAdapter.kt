package io.github.offlineglass.hook.adapters.steam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.targets.TargetSpec
import kotlin.math.abs

/** RN stores selection/roles in tags and handles presses at its root JS touch dispatcher. */
internal object SteamAdapter : TargetAdapter {
    override val key = "steam"
    override val ownsNavigationFinding = true
    // This enables the host's resolveSelectedIndex callback as well as View selection.
    override val nativeSelectionReliable = true
    override val ownsNavigationTap = true
    override val ownsNavigationDrawing = true
    override val preserveMeloXNativeSlotContent = true
    override val selectionSettleMs = 180L

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val rootRect = Rect().also { if (!root.getGlobalVisibleRect(it)) return null }
        val density = root.resources.displayMetrics.density
        var best: NavigationCandidate? = null
        walk(root) { candidate ->
            if (candidate !is ViewGroup || !candidate.isShown || reactRoot(candidate) == null) return@walk
            if (candidate.width < root.width * .70f || candidate.height / density !in 36f..130f) return@walk
            val rect = Rect()
            if (!candidate.getGlobalVisibleRect(rect) || rect.bottom < rootRect.top + rootRect.height() * .72f) return@walk
            val tabs = tabs(candidate)
            if (tabs.size !in spec.preferredSlots || selected(tabs) == null) return@walk
            // The shared artwork projection indexes direct children. Do not accept
            // a decoration sibling or nested wrapper as an extra navigation slot.
            if (!directSlotContract(candidate, tabs)) return@walk
            val centers = tabs.map { center(it) }
            if (centers.any { abs(it.second - centers[0].second) > 14 * density }) return@walk
            if (centers.zipWithNext().any { (a, b) -> b.first - a.first < 30 * density }) return@walk
            if (best == null || candidate.width * candidate.height < best!!.view.width * best!!.view.height) {
                best = NavigationCandidate(candidate, tabs.size, 220)
            }
        }
        return best
    }

    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec): Int? =
        tabs(group).size.takeIf { it in spec.preferredSlots }

    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean =
        tabs(navigation).let { it.size in targetSpec.preferredSlots && directSlotContract(navigation, it) } &&
            reactRoot(navigation) != null

    override fun createNavigationState(context: Context): AppNavigationState = object : AppNavigationState {
        private var row: ViewGroup? = null
        override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { row = source }
        override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? =
            source?.let { selected(tabs(it)) }
        override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean =
            dispatchNavigationTap(source, index, slotCount)
        override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
            val source = row ?: return
            val items = tabs(source)
            val width = frame.width.toFloat() / frame.enabledIndices.size.coerceAtLeast(1)
            frame.enabledIndices.forEachIndexed { position, index ->
                val item = items.getOrNull(index) ?: return@forEachIndexed
                val artwork = if (frame.iconOnly) nativeIcon(item) ?: item else item
                if (artwork.width <= 0 || artwork.height <= 0) return@forEachIndexed
                val maxHeight = if (frame.iconOnly) frame.height.toFloat() else minOf(frame.height.toFloat(), 40f * frame.density)
                val scale = minOf(width / artwork.width, maxHeight / artwork.height)
                val saved = canvas.save()
                try {
                    canvas.translate(position * width + (width - artwork.width * scale) / 2f,
                        (frame.height - artwork.height * scale) / 2f)
                    canvas.scale(scale, scale)
                    artwork.draw(canvas)
                } finally { canvas.restoreToCount(saved) }
            }
        }
        override fun dispose() { row = null }
    }

    private fun nativeIcon(slot: View): View? {
        var result: View? = null
        walk(slot) { view ->
            if (result == null && view.isShown && view.javaClass.name in setOf(
                    "com.horcrux.svg.SvgView", "com.facebook.react.views.image.ReactImageView",
                    "expo.modules.image.ExpoImageView")) result = view
        }
        return result
    }

    override fun dispatchNavigationTap(source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        source ?: return false
        val items = tabs(source)
        if (items.size != slotCount) return false
        val item = items.getOrNull(index)?.takeIf { it.isEnabled } ?: return false
        val dispatcher = reactRoot(source) ?: return false
        val (x, y) = center(item)
        val origin = IntArray(2).also(dispatcher::getLocationOnScreen)
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x - origin[0], y - origin[1], 0)
        val up = MotionEvent.obtain(now, now + 32L, MotionEvent.ACTION_UP, x - origin[0], y - origin[1], 0)
        return try {
            val accepted = dispatcher.dispatchTouchEvent(down)
            dispatcher.dispatchTouchEvent(up)
            accepted
        } catch (_: RuntimeException) {
            false
        } finally { down.recycle(); up.recycle() }
    }

    private fun tabs(root: ViewGroup): List<View> {
        val result = ArrayList<View>()
        walk(root) { view ->
            if (view !== root && view.isShown && view.width > 0 && isTab(view)) result += view
        }
        return result.sortedBy { center(it).first }
    }

    private fun isTab(view: View): Boolean = listOf("role", "accessibility_role").any { name ->
        val id = view.resources.getIdentifier(name, "id", view.context.packageName)
        id != 0 && view.getTag(id)?.toString()?.equals("TAB", ignoreCase = true) == true
    }

    private fun directSlotContract(row: ViewGroup, items: List<View>): Boolean =
        row.childCount == items.size && items.indices.all { index ->
            var item: View? = items[index]
            while (item != null && item.parent !== row) item = item.parent as? View
            item === row.getChildAt(index)
        }

    @Suppress("DEPRECATION")
    private fun selected(tabs: List<View>): Int? {
        val states = tabs.map { view ->
            runCatching {
                val info = view.createAccessibilityNodeInfo()
                try { info.isSelected } finally { info.recycle() }
            }.getOrDefault(false)
        }
        return states.indexOf(true).takeIf { it >= 0 && states.count { value -> value } == 1 }
    }

    private fun center(view: View): Pair<Float, Float> {
        val p = IntArray(2).also(view::getLocationOnScreen)
        return p[0] + view.width / 2f to p[1] + view.height / 2f
    }

    private fun reactRoot(view: View): ViewGroup? {
        var node: View? = view
        while (node != null) {
            if (node is ViewGroup && node.javaClass.name in setOf(
                    "com.facebook.react.ReactRootView", "com.facebook.react.runtime.ReactSurfaceView")) return node
            node = node.parent as? View
        }
        return null
    }

    private fun walk(root: View, block: (View) -> Unit) {
        val pending = ArrayDeque<Pair<View, Int>>()
        pending.add(root to 0)
        var visits = 0
        while (pending.isNotEmpty() && visits++ < 3000) {
            val (view, depth) = pending.removeLast()
            if (view is io.github.offlineglass.hook.adapters.AdapterOwnedOverlay || view is io.github.offlineglass.hook.GlassHostLayout) continue
            block(view)
            if (view is ViewGroup && depth < 22) for (i in view.childCount - 1 downTo 0) pending.add(view.getChildAt(i) to depth + 1)
        }
    }
}
