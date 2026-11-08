package io.github.offlineglass.hook.adapters.heybox

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.RadioButton
import android.widget.RelativeLayout
import com.better.heybox.liquidglass.LiquidGlassInstaller
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState

/** Native radio state, artwork and clicks; glass optics remain in the shared host. */
internal class HeyboxNavigationState : AppNavigationState {
    override fun meloXLabel(index: Int): String? =
        if (index == HeyboxSlots.PUBLISH) targetSpec.entryLabels.getOrNull(index)
        else (native?.control(index) as? RadioButton)?.text?.toString()
    override fun meloXAccentColor(index: Int): Int? =
        (native?.control(index) as? RadioButton)?.currentTextColor
    private var native: HeyboxNativeViews.Binding? = null
    private var chrome: HeyboxNativeChrome? = null
    private var scene: ViewGroup? = null
    private var pageContent: View? = null
    private var enabled = true
    private var active = false
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun prepare(source: ViewGroup?, schedule: (Long, () -> Unit) -> Unit) { bind(source) }

    private fun bind(source: ViewGroup?) {
        if (source === native?.row) return
        restore()
        val binding = source?.let(HeyboxNativeViews::bind) ?: return
        native = binding
        val root = binding.row.parent as? ViewGroup ?: return
        scene = root
        pageContent = HeyboxNativeViews.find(root, "fl_container")?.takeIf { it.parent === root }
        chrome = HeyboxAdapter.originalChrome(binding, root)
    }

    override fun onHostPreDraw(host: View, source: ViewGroup?, selected: () -> Int,
        enabled: Boolean, density: Float, barHeightPx: Int, surfaceColor: () -> Int) {
        bind(source)
        this.enabled = enabled
        val binding = native ?: return
        active = enabled && pageAllowsNavigation() && binding.row.isShown &&
            host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true
        LiquidGlassInstaller.setGlassBarActive(active)
        if (!active) { chrome?.restore(); return }
        chrome?.suppress(host, selected())
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        bind(source)
        return native?.selectedSlot()
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        bind(source)
        val target = native?.control(index) ?: return false
        if (!target.isShown || !target.isEnabled) return false
        // RadioButton.performClick also checks the native RadioGroup. Never
        // replace the app's listeners or optimistically change selectedIndex.
        val clicked = target.performClick()
        host.postInvalidateOnAnimation()
        host.postDelayed({ host.postInvalidateOnAnimation() }, 80L)
        return clicked
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        val binding = native ?: return
        with(frame) {
            if (slotCount != HeyboxSlots.COUNT || width <= 0 || height <= 0) return
            val iconSize = 26f * density * iconScale
            text.textSize = textSize * scaledDensity
            for ((visual, slot) in enabledIndices.withIndex()) {
                if (hideSelectedForOptics && slot == selectedIndex) continue
                val target = binding.control(slot) ?: continue
                if (target.visibility != View.VISIBLE) continue
                val centerX = 4f * density + (visual + .5f) * slotWidth
                val save = canvas.save()
                try {
                    canvas.scale(extraScale, extraScale, centerX, height / 2f)
                    if (slot == HeyboxSlots.PUBLISH) {
                        if (target.width <= 0 || target.height <= 0) continue
                        val size = 32f * density * iconScale
                        canvas.translate(centerX - size / 2f, (height - size) / 2f)
                        val scale = minOf(size / target.width, size / target.height)
                        canvas.scale(scale, scale)
                        target.draw(canvas)
                    } else {
                        val page = target as? RadioButton ?: continue
                        text.typeface = page.typeface
                        val labelHeight = if (iconOnly) 0f else text.fontMetrics.descent - text.fontMetrics.ascent + 3 * density
                        val iconTop = (height - iconSize - labelHeight) / 2f
                        val drawable = page.compoundDrawables[1] ?: continue
                        val bounds = drawable.bounds
                        if (bounds.width() <= 0 || bounds.height() <= 0) continue
                        val art = canvas.save()
                        try {
                            canvas.translate(centerX - iconSize / 2f, iconTop)
                            // The drawable still belongs to the native RadioButton.
                            // Mutating its bounds invalidates that view on every draw.
                            canvas.scale(iconSize / bounds.width(), iconSize / bounds.height())
                            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                            drawable.draw(canvas)
                        } finally { canvas.restoreToCount(art) }
                        if (!iconOnly) {
                            text.color = page.currentTextColor
                            canvas.drawText(page.text.toString(), centerX,
                                iconTop + iconSize + 3 * density - text.fontMetrics.ascent, text)
                        }
                        drawBadge(canvas, binding, page, centerX, slotWidth, height.toFloat())
                    }
                } finally { canvas.restoreToCount(save) }
            }
        }
    }

    private fun drawBadge(canvas: Canvas, binding: HeyboxNativeViews.Binding, page: RadioButton,
        centerX: Float, width: Float, height: Float) {
        val tips = binding.tips ?: return
        if (tips.visibility != View.VISIBLE || tips.height <= 0 || page.width <= 0) return
        val save = canvas.save()
        try {
            val scale = minOf(width / page.width, height / tips.height)
            canvas.translate(centerX - page.width * scale / 2, (height - tips.height * scale) / 2)
            canvas.scale(scale, scale)
            canvas.clipRect(0, 0, page.width, tips.height)
            canvas.translate(-page.left.toFloat(), 0f)
            tips.draw(canvas)
        } finally { canvas.restoreToCount(save) }
    }

    override fun resolveAutoDarkMode(host: View): Boolean =
        chrome?.surfaceColor(host)?.let { Color.luminance(it) < .5f }
            ?: (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    // The root also draws the legacy footer and its opaque window/background.
    // Capture only the actual page subtree, extended behind the floating bar.
    // This prevents those footer pixels from becoming the glass input.
    override fun resolveBackdropScene(host: View): View? = pageContent ?: scene
    override fun backdropSceneBaseColor(scene: View, fallback: Int): Int =
        chrome?.surfaceColor(scene) ?: (fallback or 0xff000000.toInt())
    private fun pageAllowsNavigation(): Boolean = enabled && native?.let {
        it.ready() && it.selectedSlot() != null &&
            scene?.let { root -> HeyboxNativeViews.find(root, "vg_fullscreen_video_container")?.isShown } != true
    } == true
    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?): Boolean = pageAllowsNavigation()
    override fun suppressRedrawnSource(): Boolean = active
    override fun onHostDetached() { restore() }
    override fun onHostFocusLost() { active = false; chrome?.restore(); LiquidGlassInstaller.setGlassBarActive(false) }
    override fun dispose() { restore() }

    private fun restore() {
        active = false
        chrome?.restore()
        native?.row?.let(HeyboxAdapter::release)
        LiquidGlassInstaller.setGlassBarActive(false)
        native = null
        chrome = null
        scene = null
        pageContent = null
    }
}

internal class HeyboxNativeChrome(private val native: HeyboxNativeViews.Binding, private val scene: ViewGroup) {
    val binding: HeyboxNativeViews.Binding get() = native
    private val alpha = native.row.alpha
    private val background = native.row.background
    private val content = HeyboxNativeViews.find(scene, "fl_container")
    private var themeMode = Int.MIN_VALUE
    private var themeColor: Int? = null
    private val backdropContent = (content as? ViewGroup)?.let { HeyboxBackdropContent(scene, native.row, it) }
    private val accessibility = native.row.importantForAccessibility
    private val decorations = (0 until scene.childCount).map(scene::getChildAt).filter {
        it === native.post || it === native.tips ||
            (it !== native.row && it !is ViewGroup &&
                (it.layoutParams as? RelativeLayout.LayoutParams)?.getRule(RelativeLayout.ABOVE) == native.row.id)
    }.associateWith { Pair(it.alpha, it.importantForAccessibility) }

    fun surfaceColor(host: View): Int {
        val mode = host.resources.configuration.uiMode
        if (themeMode != mode) {
            val value = TypedValue()
            themeColor = if (host.context.theme.resolveAttribute(android.R.attr.colorBackground, value, true) &&
                value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) value.data else null
            themeMode = mode
        }
        return HeyboxSurfaceColors.resolve(
            (content?.background as? ColorDrawable)?.color,
            (background as? ColorDrawable)?.color,
            themeColor,
            mode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
        )
    }

    fun suppress(host: View, selectedIndex: Int) {
        // The glass must sample page content, not the old bottom-row reservation.
        val footer = host.height + ((host.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0)
        backdropContent?.update(footer, selectedIndex)
        native.row.alpha = 0f
        native.row.background = null
        native.row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        decorations.keys.forEach { it.alpha = 0f; it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    }
    fun restore() {
        backdropContent?.restore()
        native.row.alpha = alpha
        native.row.background = background
        native.row.importantForAccessibility = accessibility
        decorations.forEach { (view, saved) -> view.alpha = saved.first; view.importantForAccessibility = saved.second }
    }
}
