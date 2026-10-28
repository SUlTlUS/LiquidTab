package io.github.liquidtab.cainiao

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Draw leaves directly: hidden native ancestors and their clipping cannot erase artwork. */
internal object CainiaoArtworkCapture {
    private const val ENLARGEMENT = 1.2f
    private val labelIds = setOf("home_page_nav_tv_name", "tv_name")
    // Home's selected artwork is a translated sprite inside a 25dp clip.
    // Keep the native clip/transform but omit the separate opaque blue backdrop:
    // LiquidBottomTabs tints the foreground alpha mask for its selected lens.
    private val iconIds = listOf("tabbar_container", "nav_tab_icon_static", "home_page_nav_nav_tab_icon_biz",
        "home_page_nav_nav_tab_icon_animation_v81012", "home_page_nav_nav_tab_icon_animation",
        "home_page_nav_nav_tab_icon", "nav_tab_icon")
    private val badgeIds = setOf("number_red_dots_textView", "redpoint_imageView")

    private data class Tab(val icon: View, val label: TextView, val badges: List<View>)

    private fun descendants(root: View): List<View> {
        val result = ArrayList<View>()
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE) return
            result += view
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(root)
        return result
    }

    fun capture(source: ViewGroup, target: Bitmap): Boolean {
        val all = descendants(source)
        val labels = all.filterIsInstance<TextView>().filter { it.resourceName() in labelIds }
        if (labels.size !in 2..7) return false
        val tabs = labels.map { label ->
            var parent = label.parent as? ViewGroup
            var tab: Tab? = null
            while (parent != null && parent !== source) {
                val children = descendants(parent)
                if (children.count { it is TextView && it.resourceName() in labelIds } != 1) break
                val icon = iconIds.firstNotNullOfOrNull { id -> children.firstOrNull {
                    it.resourceName() == id && it.width > 0 && it.height > 0
                } }
                if (icon != null) {
                    tab = Tab(icon, label, children.filter { it.resourceName() in badgeIds })
                    break
                }
                parent = parent.parent as? ViewGroup
            }
            tab ?: return false
        }.sortedBy { it.label.screenPosition()[0] }
        if (tabs.any { it.label.width <= 0 || it.label.height <= 0 }) return false
        val canvas = Canvas(target)
        canvas.drawColor(android.graphics.Color.TRANSPARENT, BlendMode.CLEAR)
        val slotWidth = target.width / tabs.size.toFloat()
        val origin = source.screenPosition()
        val sourceTop = origin[1]
        tabs.forEachIndexed { index, tab ->
            val icon = tab.icon
            val label = tab.label
            val oldIcon = icon.screenPosition()
            val oldLabel = label.screenPosition()
            val baseIconHeight = icon.height * icon.scaleY
            val baseLabelHeight = label.height * label.scaleY
            val gap = (oldLabel[1] - oldIcon[1] - baseIconHeight).coerceAtLeast(0f)
            // The component scales its hidden reference by another 1.2 on press.
            // Leave transparent margins so enlarged glyphs never reach/clamp to
            // the texture edge and smear into the bottom of the liquid lens.
            val artworkScale = minOf(ENLARGEMENT,
                (target.height * 0.78f - gap) / (baseIconHeight + baseLabelHeight)).coerceAtLeast(0.1f)
            val iconHeight = baseIconHeight * artworkScale
            val labelHeight = baseLabelHeight * artworkScale
            val center = (index + 0.5f) * slotWidth
            val top = (target.height - iconHeight - gap - labelHeight) / 2f
            canvas.save()
            canvas.clipRect(index * slotWidth, 0f, (index + 1) * slotWidth, target.height.toFloat())
            drawIcon(canvas, icon, center, top, artworkScale)
            drawLeaf(canvas, label, center, top + iconHeight + gap, artworkScale)
            // Badge size and colour stay native; anchor follows the enlarged icon's top/right.
            val newIconRight = center + icon.width * icon.scaleX * artworkScale / 2f
            val dx = newIconRight - (oldIcon[0] - origin[0] + icon.width * icon.scaleX)
            val dy = top - (oldIcon[1] - sourceTop)
            tab.badges.forEach { badge ->
                val pos = badge.screenPosition()
                drawLeaf(canvas, badge, pos[0] - origin[0] + dx + badge.width * badge.scaleX / 2f,
                    pos[1] - sourceTop + dy, 1f)
            }
            canvas.restore()
        }
        return true
    }

    private fun View.screenPosition(): IntArray = IntArray(2).also(::getLocationOnScreen)

    private fun drawIcon(canvas: Canvas, icon: View, centerX: Float, top: Float, scale: Float) {
        if (icon !is ViewGroup || icon.resourceName() != "tabbar_container") {
            drawLeaf(canvas, icon, centerX, top, scale)
            return
        }
        // Draw the existing children in their original coordinates, without
        // ViewGroup.draw() compositing the opaque parent background first.
        val save = canvas.save()
        canvas.translate(centerX - icon.width * icon.scaleX * scale / 2f, top)
        canvas.scale(icon.scaleX * scale, icon.scaleY * scale)
        canvas.clipRect(0, 0, icon.width, icon.height)
        for (index in 0 until icon.childCount) {
            val child = icon.getChildAt(index)
            if (child.visibility != View.VISIBLE || child.alpha <= 0f) continue
            val childSave = canvas.save()
            canvas.translate((child.left - icon.scrollX).toFloat(), (child.top - icon.scrollY).toFloat())
            canvas.concat(child.matrix)
            val layer = canvas.saveLayerAlpha(0f, 0f, child.width.toFloat(), child.height.toFloat(),
                (child.alpha * icon.alpha * 255).toInt().coerceIn(0, 255))
            child.draw(canvas)
            canvas.restoreToCount(layer)
            canvas.restoreToCount(childSave)
        }
        canvas.restoreToCount(save)
    }

    private fun drawLeaf(canvas: Canvas, view: View, centerX: Float, top: Float, scale: Float) {
        if (view.alpha <= 0f || view.width <= 0 || view.height <= 0) return
        canvas.save()
        canvas.translate(centerX - view.width * view.scaleX * scale / 2f, top)
        canvas.scale(view.scaleX * scale, view.scaleY * scale)
        val layer = canvas.saveLayerAlpha(0f, 0f, view.width.toFloat(), view.height.toFloat(),
            (view.alpha * 255).toInt().coerceIn(0, 255))
        view.draw(canvas)
        canvas.restoreToCount(layer)
        canvas.restore()
    }
}
