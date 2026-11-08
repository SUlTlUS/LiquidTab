package io.github.offlineglass.hook.adapters.heybox

import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.RadioGroup

/** Resource names and radio contracts verified against 1.3.399 / 1148. */
internal object HeyboxNativeViews {
    const val MAIN_ACTIVITY = "com.max.xiaoheihe.MainActivity"
    fun find(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", "com.max.xiaoheihe")
        return if (id == 0) null else root.findViewById(id)
    }
    class Binding(val row: RadioGroup, val pages: List<RadioButton>, val post: View?, val tips: View?) {
        fun ready(): Boolean = row.isAttachedToWindow && pages.size == 5 &&
            pages.all { it.parent === row && it.compoundDrawables[1] != null }
        fun selectedSlot(): Int? = pages.indexOfFirst { it.id == row.checkedRadioButtonId }
            .takeIf { it >= 0 }?.let(HeyboxSlots::slotIndex)
        fun control(slot: Int): View? = if (slot == HeyboxSlots.PUBLISH) post
            else HeyboxSlots.pageIndex(slot)?.let(pages::getOrNull)
    }
    fun bind(row: ViewGroup): Binding? {
        val group = row as? RadioGroup ?: return null
        val scene = group.parent as? ViewGroup ?: return null
        if (find(scene, "rg_main") !== group) return null
        val pages = (1..5).map { find(group, "rb_$it") as? RadioButton ?: return null }
        return Binding(group, pages, find(scene, "vg_mid_tab"), find(scene, "vg_tips"))
    }
}

internal object HeyboxSlots {
    const val COUNT = 6
    const val PUBLISH = 3
    fun pageIndex(slot: Int): Int? = when (slot) {
        0, 1, 2 -> slot
        4, 5 -> slot - 1
        else -> null
    }
    fun slotIndex(page: Int): Int? = when (page) {
        0, 1, 2 -> page
        3, 4 -> page + 1
        else -> null
    }
}
