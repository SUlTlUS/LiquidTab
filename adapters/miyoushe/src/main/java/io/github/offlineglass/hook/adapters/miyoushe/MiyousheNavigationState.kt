package io.github.offlineglass.hook.adapters.miyoushe

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState

/** Native navigation semantics plugged into the existing ordinary glass host. */
internal class MiyousheNavigationState : AppNavigationState {
    override fun meloXLabel(index: Int): String? =
        MiyousheSlots.pageIndex(index)?.let { native?.pages?.getOrNull(it)?.label?.text?.toString() }
    override fun meloXAccentColor(index: Int): Int? =
        MiyousheSlots.pageIndex(index)?.let { native?.pages?.getOrNull(it)?.label?.currentTextColor }
    private var native: MiyousheNativeViews.Binding? = null
    private var chrome: MiyousheNativeChrome? = null
    private var bottom: MiyousheBottomContent? = null
    private var scene: ViewGroup? = null
    private var enabled = true
    private var layoutAt = 0L
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { bind(source) }

    private fun bind(source: ViewGroup?) {
        if (source === native?.row) return
        restore()
        native = source?.let(MiyousheNativeViews::bind)
        val row = native?.row ?: return
        chrome = MiyousheAdapter.originalChrome(row)
        scene = row.parent as? ViewGroup
        bottom = scene?.let { MiyousheNativeViews.find(it, "mHomeAcContent") as? ViewGroup }
            ?.let(::MiyousheBottomContent)
    }

    override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int,
        enabled: Boolean, density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
        bind(source)
        this.enabled = enabled
        if (!enabled) { bottom?.restore(); chrome?.restore(source); return }
        val row = native?.row ?: return
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val now = SystemClock.uptimeMillis()
        if (now - layoutAt >= 500L) {
            layoutAt = now
            val hostParams = host.layoutParams as? ViewGroup.MarginLayoutParams
            val footer = barHeightPx + (hostParams?.bottomMargin ?: (12 * density).toInt())
            bottom?.update(row.isShown && host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true, footer)
        }
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        bind(source)
        val pages = native?.pages ?: return null
        val selected = pages.indices.filter { pages[it].selected() == true }
        return selected.singleOrNull()?.let(MiyousheSlots::slotIndex)
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        bind(source)
        val binding = native ?: return false
        val target = if (index == MiyousheSlots.PUBLISH) binding.post
            else MiyousheSlots.pageIndex(index)?.let { binding.pages[it].view } ?: return false
        if (!target.isShown || !target.isEnabled) return false
        // Publish may invoke login; selection always comes from the native getter.
        val clicked = target.performClick()
        host.postInvalidateOnAnimation()
        host.postDelayed({ host.postInvalidateOnAnimation() }, 80L)
        return clicked
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        val binding = native ?: return
        with(frame) {
            if (slotCount != MiyousheSlots.COUNT || width <= 0 || height <= 0) return
            val iconSize = 26f * density * iconScale
            text.textSize = textSize * scaledDensity
            for ((visual, slot) in enabledIndices.withIndex()) {
                if (hideSelectedForOptics && slot == selectedIndex) continue
                val centerX = 4f * density + (visual + .5f) * slotWidth
                val save = canvas.save()
                try {
                    canvas.scale(extraScale, extraScale, centerX, height / 2f)
                    if (slot == MiyousheSlots.PUBLISH) {
                        val post = binding.post
                        if (!post.isShown || post.width <= 0 || post.height <= 0) continue
                        val size = 36f * density * iconScale
                        canvas.translate(centerX - size / 2f, (height - size) / 2f)
                        canvas.scale(size / post.width, size / post.height)
                        post.draw(canvas)
                    } else {
                        val page = MiyousheSlots.pageIndex(slot)?.let { binding.pages[it] } ?: continue
                        text.typeface = page.label.typeface
                        val labelHeight = if (iconOnly) 0f else text.fontMetrics.descent - text.fontMetrics.ascent + 3 * density
                        val iconTop = (height - iconSize - labelHeight) / 2f
                        val art = canvas.save()
                        canvas.translate(centerX - iconSize / 2f, iconTop)
                        page.drawIcon(canvas, iconSize, iconSize)
                        canvas.restoreToCount(art)
                        if (!iconOnly) {
                            text.color = page.label.currentTextColor
                            canvas.drawText(page.label.text.toString(), centerX,
                                iconTop + iconSize + 3 * density - text.fontMetrics.ascent, text)
                        }
                    }
                } finally { canvas.restoreToCount(save) }
            }
        }
    }

    override fun resolveAutoDarkMode(host: View): Boolean =
        host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    override fun resolveBackdropScene(host: View): View? = scene
    override fun hostPageAllowsNavigation(host: io.github.offlineglass.hook.GlassHostLayout, root: View?): Boolean =
        enabled && native?.let { binding -> binding.ready() && binding.pages.count { it.selected() == true } == 1 } == true
    override fun suppressRedrawnSource(): Boolean = enabled
    override fun onHostDetached() { restore() }
    override fun dispose() { restore() }

    private fun restore() {
        bottom?.restore()
        bottom = null
        native?.row?.let { chrome?.restore(it); MiyousheAdapter.release(it) }
        native = null
        chrome = null
        scene = null
    }
}

internal class MiyousheNativeChrome(row: ViewGroup) {
    private val alpha = row.alpha
    private val background = row.background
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
