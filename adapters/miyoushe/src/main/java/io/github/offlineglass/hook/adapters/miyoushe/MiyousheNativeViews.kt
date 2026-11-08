package io.github.offlineglass.hook.adapters.miyoushe

import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import java.lang.reflect.Method

/** The resource and state contract observed in the supplied 2.117.0 APK. */
internal object MiyousheNativeViews {
    const val MAIN_ACTIVITY = "com.mihoyo.hyperion.main.HyperionMainActivity"
    const val ROW_CLASS = "com.mihoyo.hyperion.main.views.HomeBottomContainerLayout"
    val tabIds = listOf("mHomePageRbHome", "mHomePageRbDynamic", "mHomePageRbMessage", "mHomePageRbMe")
    fun name(view: View): String? = AdapterNavigationSearch.resourceEntryName(view)

    fun find(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", "com.mihoyo.hyperion")
        return if (id != 0) root.findViewById(id) else null
    }

    fun bind(row: ViewGroup): Binding? = runCatching {
        check(row.javaClass.name == ROW_CLASS && name(row) == "ll_bottom_button")
        val pages = tabIds.map { id ->
            val view = find(row, id) as? ViewGroup ?: return null
            check(view.parent === row)
            val getter = view.javaClass.getMethod("getMSelectedStatus")
            check(getter.returnType == Boolean::class.javaPrimitiveType)
            val label = find(view, "mHomeTabRadioBtnTvName") as? TextView ?: return null
            val slot = find(view, "mHomeTabIconSlot") as? ViewGroup ?: return null
            Page(view, label, slot, getter)
        }
        val post = find(row, "mHomePageIvPost") as? ImageView ?: return null
        check(post.parent === row)
        Binding(row, pages, post)
    }.getOrNull()

    data class Binding(val row: ViewGroup, val pages: List<Page>, val post: ImageView) {
        fun ready(): Boolean = row.isShown && row.width > 0 && row.height > 0 &&
            pages.all { it.view.isShown && it.view.width > 0 && it.label.text.isNotBlank() }
    }

    data class Page(val view: ViewGroup, val label: TextView, val icon: ViewGroup, val getter: Method) {
        fun selected(): Boolean? = runCatching { getter.invoke(view) as Boolean }.getOrNull()

        // Draw the icon/Lottie slot and native badges separately, excluding the
        // native label. Badges are siblings of the icon slot in this APK.
        fun drawIcon(canvas: Canvas, width: Float, height: Float) {
            val bounds = Rect().also { icon.getDrawingRect(it); view.offsetDescendantRectToMyCoords(icon, it) }
            val edge = maxOf(bounds.width(), bounds.height(), (40 * view.resources.displayMetrics.density).toInt())
            val scale = minOf(width / edge, height / edge)
            val save = canvas.save()
            canvas.translate(width / 2f, height / 2f)
            canvas.scale(scale, scale)
            canvas.translate(-bounds.exactCenterX(), -bounds.exactCenterY())
            try {
                drawMember(canvas, icon)
                for (id in listOf("mTextDot", "mSmallDotContainer")) {
                    find(view, id)?.takeIf { it.isShown }?.let { drawMember(canvas, it) }
                }
            } finally { canvas.restoreToCount(save) }
        }

        private fun drawMember(canvas: Canvas, child: View) {
            val rect = Rect().also { child.getDrawingRect(it); view.offsetDescendantRectToMyCoords(child, it) }
            val save = canvas.save()
            canvas.translate(rect.left.toFloat(), rect.top.toFloat())
            try { child.draw(canvas) } finally { canvas.restoreToCount(save) }
        }
    }
}
