package io.github.offlineglass.hook.adapters.taptap

import org.junit.Assert.*
import org.junit.Test

class TaptapTabsTest {
    private val routes = listOf("/home#recommendV2", "/home#rank", "/home#forum", "/home#notification", "/home#mygame")

    @Test fun nativeOrderAndReplacementTagsKeepTheirOriginalIndices() {
        assertTrue(TaptapTabs.valid(routes, routes))
        assertEquals(4, TaptapTabs.selected(routes, "/home#mygame"))
        assertEquals(2, TaptapTabs.selected(routes, "/home#forum"))
    }

    @Test fun changedNativeRoutesAreAcceptedWithoutVersionOrRouteWhitelist() {
        val changed = listOf("/home#new", "/home#mygame", "/home#forum")
        assertTrue(TaptapTabs.valid(changed, changed))
        assertEquals(1, TaptapTabs.selected(changed, "/home#mygame"))
    }

    @Test fun incompleteOrReorderedChildrenCannotRouteToTheWrongPage() {
        assertFalse(TaptapTabs.valid(routes, routes.dropLast(1)))
        assertFalse(TaptapTabs.valid(routes, routes.reversed()))
        assertFalse(TaptapTabs.valid(routes, routes.map { if (it == "/home#forum") null else it }))
        assertFalse(TaptapTabs.valid(listOf("a", "a"), listOf("a", "a")))
        assertFalse(TaptapTabs.valid(listOf("a", ""), listOf("a", "")))
    }

    @Test fun unknownOrUninitializedSelectionDoesNotInventAnActiveTab() {
        assertNull(TaptapTabs.selected(routes, null))
        assertNull(TaptapTabs.selected(routes, "/detail"))
        assertFalse(TaptapTabs.valid(emptyList(), emptyList()))
        assertFalse(TaptapTabs.valid(listOf("a"), listOf("a")))
        val oversized = (0..7).map(Int::toString)
        assertFalse(TaptapTabs.valid(oversized, oversized))
    }
}
