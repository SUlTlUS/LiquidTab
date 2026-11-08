package io.github.offlineglass.hook.adapters.taptap

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.ScrollView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import java.util.WeakHashMap

internal class TaptapNavigationState : AppNavigationState {
    override fun meloXLabel(index: Int): String? = native?.labels?.getOrNull(index)?.text?.toString()
    override fun meloXAccentColor(index: Int): Int? = native?.labels?.getOrNull(index)?.currentTextColor
    private var native: TaptapNativeViews.Binding? = null
    private var source: ViewGroup? = null
    private var chrome: TaptapChrome? = null
    private var content: TaptapContent? = null
    private var enabled = true
    private var compatible = true
    private var layoutAt = 0L
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { bind(source) }

    private fun bind(row: ViewGroup?) {
        if (row === source && native?.matches() == true) return
        if (row !== source) {
            restore()
            source = row
            chrome = row?.let(TaptapAdapter::originalChrome)
        }
        native = row?.let(TaptapNativeViews::bind)
        if (content == null) native?.let { content = TaptapContent(it.scene, it.row) }
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        bind(source)
        compatible = native?.routes?.size == slotCount
        return native?.selected()?.takeIf { compatible }
    }

    override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int,
        enabled: Boolean, density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
        bind(source)
        this.enabled = enabled
        val binding = native
        if (!enabled || !compatible || binding?.ready() != true) {
            content?.restore()
            chrome?.restore(source)
            return
        }
        binding.row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val now = SystemClock.uptimeMillis()
        if (now - layoutAt >= 500L) {
            layoutAt = now
            val margin = (host.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
            content?.update(binding.row.isShown, barHeightPx + margin)
        }
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        bind(source)
        val binding = native?.takeIf { it.routes.size == slotCount && it.ready() } ?: return false
        // Use the currently attached child: TapTap replaces forum/my-game controls at runtime.
        val item = binding.items.getOrNull(index)?.takeIf { it.isShown && it.isEnabled } ?: return false
        val clicked = item.performClick()
        host.postInvalidateOnAnimation()
        host.postDelayed({ host.postInvalidateOnAnimation() }, 80L)
        return clicked
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        val binding = native?.takeIf { it.matches() && it.routes.size == frame.slotCount } ?: return
        with(frame) {
            text.textSize = textSize * scaledDensity
            for ((visual, slot) in enabledIndices.withIndex()) {
                if (hideSelectedForOptics && slot == selectedIndex) continue
                val item = binding.items.getOrNull(slot) ?: continue
                val label = binding.labels[slot]
                if (item.width <= 0 || item.height <= 0 || label.top <= 0) continue
                val centerX = 4 * density + (visual + .5f) * slotWidth
                if (iconOnly) {
                    val bounds = TaptapNativeViews.artworkBounds(item, label.top) ?: continue
                    val size = minOf(26f * density * iconScale, height.toFloat(), slotWidth + 8f * density)
                    val projection = taptapIconProjection(bounds.left, bounds.top, bounds.right, bounds.bottom,
                        centerX, height / 2f, size) ?: continue
                    val save = canvas.save()
                    try {
                        canvas.scale(extraScale, extraScale, centerX, height / 2f)
                        canvas.translate(projection.dx, projection.dy)
                        canvas.scale(projection.scale, projection.scale)
                        // Keep native animation and badges; exclude the separately rendered title.
                        canvas.clipRect(0f, 0f, item.width.toFloat(), label.top.toFloat())
                        item.draw(canvas)
                    } finally { canvas.restoreToCount(save) }
                    continue
                }
                text.typeface = label.typeface
                text.color = label.currentTextColor
                val labelHeight = if (iconOnly) 0f else text.fontMetrics.descent - text.fontMetrics.ascent + 2 * density
                val artHeight = (36 * density * iconScale).coerceAtMost((height - labelHeight).coerceAtLeast(1f))
                val artScale = (artHeight / label.top).coerceAtMost((slotWidth - 4 * density) / item.width)
                val top = (height - artHeight - labelHeight) / 2f
                val save = canvas.save()
                try {
                    canvas.scale(extraScale, extraScale, centerX, height / 2f)
                    val art = canvas.save()
                    canvas.translate(centerX - item.width * artScale / 2f, top)
                    canvas.scale(artScale, artScale)
                    // Draw the live icon/Lottie/badge subtree without changing native label state.
                    canvas.clipRect(0f, 0f, item.width.toFloat(), label.top.toFloat())
                    item.draw(canvas)
                    canvas.restoreToCount(art)
                    if (!iconOnly) canvas.drawText(label.text.toString(), centerX,
                        top + artHeight + 2 * density - text.fontMetrics.ascent, text)
                } finally { canvas.restoreToCount(save) }
            }
        }
    }

    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?): Boolean =
        enabled && compatible && native?.ready() == true
    override fun suppressRedrawnSource(): Boolean = enabled && compatible && native?.ready() == true
    override fun resolveBackdropScene(host: View): View? = native?.scene
    override fun resolveAutoDarkMode(host: View): Boolean =
        host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    override fun onHostDetached() { restore() }
    override fun dispose() { restore() }

    private fun restore() {
        content?.restore()
        content = null
        source?.let { chrome?.restore(it); TaptapAdapter.release(it) }
        source = null
        native = null
        chrome = null
    }
}

/** Captured before the common installer suppresses the native source pixels. */
internal class TaptapChrome(row: ViewGroup) {
    private val alpha = row.alpha
    private val background: Drawable? = row.background
    private val accessibility = row.importantForAccessibility
    private val bottomPadding = row.paddingBottom
    fun restore(row: ViewGroup?) {
        row ?: return
        row.alpha = alpha
        row.background = background
        row.importantForAccessibility = accessibility
        row.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight, bottomPadding)
    }
}

/** Release only the observed ABOVE-row constraints; preserve native indices and row geometry. */
private class TaptapContent(private val scene: RelativeLayout, private val row: ViewGroup) {
    private data class Above(val params: RelativeLayout.LayoutParams, val anchor: Int)
    private data class Padding(val original: Int, val clip: Boolean, var applied: Int = original)
    private val constraints = WeakHashMap<View, Above>()
    private val shadows = WeakHashMap<View, Float>()
    private val paddings = WeakHashMap<ViewGroup, Padding>()

    fun update(active: Boolean, footer: Int) {
        if (!active) { restore(); return }
        val density = row.resources.displayMetrics.density
        for (i in 0 until scene.childCount) {
            val child = scene.getChildAt(i)
            if (child === row) continue
            val params = child.layoutParams as? RelativeLayout.LayoutParams ?: continue
            if (params.getRule(RelativeLayout.ABOVE) == row.id) {
                if (child.javaClass == View::class.java && params.height in 1..(96 * density).toInt()) {
                    shadows.getOrPut(child) { child.alpha }
                    child.alpha = 0f
                } else if (params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                    constraints[child] = Above(params, row.id)
                    params.removeRule(RelativeLayout.ABOVE)
                    child.layoutParams = params
                }
            }
        }
        // Each outer vertical scroller owns its footer, avoiding nested double padding.
        val stack = ArrayDeque<View>()
        constraints.keys.forEach { stack += it }
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 2_500) {
            val view = stack.removeLast()
            if (!view.isShown || view !is ViewGroup) continue
            if (verticalScroller(view)) {
                var lease = paddings[view]
                if (lease == null || view.paddingBottom != lease.applied) {
                    lease = Padding(view.paddingBottom, view.clipToPadding)
                    paddings[view] = lease
                }
                val desired = lease.original + footer
                if (view.paddingBottom != desired) {
                    lease.applied = desired
                    view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, desired)
                    view.clipToPadding = false
                }
            } else for (i in 0 until view.childCount) stack += view.getChildAt(i)
        }
    }

    fun restore() {
        constraints.forEach { (view, lease) ->
            if (view.layoutParams === lease.params && lease.params.getRule(RelativeLayout.ABOVE) == 0) {
                lease.params.addRule(RelativeLayout.ABOVE, lease.anchor)
                view.layoutParams = lease.params
            }
        }
        constraints.clear()
        shadows.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
        shadows.clear()
        paddings.forEach { (view, lease) ->
            if (view.paddingBottom == lease.applied) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, lease.original)
                view.clipToPadding = lease.clip
            }
        }
        paddings.clear()
    }

    private fun verticalScroller(view: ViewGroup): Boolean {
        if (view is ScrollView) return true
        val names = generateSequence(view.javaClass as Class<*>?) { it.superclass }.map { it.name }.toSet()
        if ("androidx.core.widget.NestedScrollView" in names) return true
        if ("androidx.recyclerview.widget.RecyclerView" !in names) return false
        return runCatching {
            val manager = view.javaClass.getMethod("getLayoutManager").invoke(view) ?: return false
            manager.javaClass.getMethod("canScrollVertically").invoke(manager) == true
        }.getOrDefault(false)
    }
}
