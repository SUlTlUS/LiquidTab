package io.github.offlineglass.hook.adapters.miyoushe

/** Native four-page order is interrupted by an action at physical slot 2. */
internal object MiyousheSlots {
    const val COUNT = 5
    const val PUBLISH = 2
    fun pageIndex(slot: Int): Int? = when (slot) {
        0, 1 -> slot
        3, 4 -> slot - 1
        else -> null
    }
    fun slotIndex(page: Int): Int? = when (page) {
        0, 1 -> page
        2, 3 -> page + 1
        else -> null
    }
}
