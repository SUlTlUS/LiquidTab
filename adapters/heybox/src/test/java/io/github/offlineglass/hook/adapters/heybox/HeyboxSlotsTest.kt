package io.github.offlineglass.hook.adapters.heybox

import org.junit.Assert.*
import org.junit.Test

class HeyboxSlotsTest {
    @Test fun nativePagesRoundTripWithoutBecomingAnAction() {
        val slots = (0..4).map { HeyboxSlots.slotIndex(it)!! }
        assertEquals(5, slots.toSet().size)
        assertFalse(HeyboxSlots.PUBLISH in slots)
        slots.forEachIndexed { page, slot -> assertEquals(page, HeyboxSlots.pageIndex(slot)) }
        assertNull(HeyboxSlots.pageIndex(HeyboxSlots.PUBLISH))
    }
    @Test fun publishUsesTheSharedHostsMiddleActionContract() {
        assertEquals(HeyboxSlots.COUNT / 2, HeyboxSlots.PUBLISH)
        // In the supplied APK rb_3 is GONE, so the action appears between
        // the second native page and rb_4/rb_5 without shifting page identities.
        val visible = (0 until HeyboxSlots.COUNT).filter { it != HeyboxSlots.slotIndex(2) }
        assertEquals(2, visible.indexOf(HeyboxSlots.PUBLISH))
    }
}
