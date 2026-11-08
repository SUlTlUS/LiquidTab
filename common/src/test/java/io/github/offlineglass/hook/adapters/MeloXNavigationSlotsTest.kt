package io.github.offlineglass.hook.adapters

import org.junit.Assert.*
import org.junit.Test

class MeloXNavigationSlotsTest {
    @Test fun defaultKeepsNativeOrderIncludingCenterActionAndHiddenPages() {
        val visible = listOf(0, 2, 3, 4)
        val slots = meloXNavigationSlots(visible, MeloXAdapterParameters())
        assertEquals(visible, slots.primary)
        assertNull(slots.detached)
    }

    @Test fun detachedPublishRetainsNativeIndicesWithHiddenPages() {
        val slots = meloXNavigationSlots(listOf(0, 2, 3, 4),
            MeloXAdapterParameters(showDetachedButton = true, detachedButtonIndex = 2))
        assertEquals(listOf(0, 3, 4), slots.primary)
        assertEquals(2, slots.detached)
    }

    @Test fun hidingDetachedControlRestoresItsNativeMainSlot() {
        val slots = meloXNavigationSlots((0..4).toList(), MeloXAdapterParameters(detachedButtonIndex = 2))
        assertEquals((0..4).toList(), slots.primary)
        assertNull(slots.detached)
    }

    @Test fun absentActionDoesNotRemoveAnotherPageOrReserveSpace() {
        val slots = meloXNavigationSlots(listOf(0, 1, 4),
            MeloXAdapterParameters(showDetachedButton = true, detachedButtonIndex = 2), reverse = true)
        assertEquals(listOf(4, 1, 0), slots.primary)
        assertNull(slots.detached)
    }

    @Test fun accentUsesTheOriginalAdapterOrNativeSelectionBeforeFallback() {
        assertEquals(20, meloXAccent(null, 20, 30, 40))
        assertEquals(30, meloXAccent(null, null, 30, 40))
        assertEquals(40, meloXAccent(null, null, null, 40))
        assertEquals(10, meloXAccent(10, 20, 30, 40))
    }
}
