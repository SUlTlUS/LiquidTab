package io.github.offlineglass.hook.adapters.miyoushe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiyousheSlotsTest {
    @Test fun pagesRoundTripAcrossTheCentreAction() {
        assertEquals(listOf(0, 1, 3, 4), (0..3).map(MiyousheSlots::slotIndex))
        for (page in 0..3) assertEquals(page, MiyousheSlots.pageIndex(MiyousheSlots.slotIndex(page)!!))
    }
    @Test fun publishIsNeverAPage() { assertNull(MiyousheSlots.pageIndex(MiyousheSlots.PUBLISH)) }
    @Test fun invalidIndicesNeverDispatch() {
        for (slot in listOf(-1, 5, 6)) assertNull(MiyousheSlots.pageIndex(slot))
        for (page in listOf(-1, 4, 5)) assertNull(MiyousheSlots.slotIndex(page))
    }
}
