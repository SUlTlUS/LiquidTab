package io.github.offlineglass.hook.adapters

import org.junit.Assert.*
import org.junit.Test

class VirtualNavigationPolicyTest {
    private val screen = VirtualNavigationBounds(0, 0, 400, 800)
    private val row = (0..3).map { VirtualNavigationBounds(it * 100, 730, (it + 1) * 100, 790) }
    private fun valid(items: List<VirtualNavigationBounds> = row, selected: Int = 1) =
        VirtualNavigationRowPolicy.valid(items, selected, screen, 1f, 2, 7)

    @Test fun acceptsNativeOrderAndDynamicVisibleCount() {
        assertTrue(valid())
        assertTrue(valid(listOf(VirtualNavigationBounds(0, 730, 200, 790), VirtualNavigationBounds(200, 730, 400, 790))))
        assertFalse(valid(row.reversed()))
    }
    @Test fun rejectsTopTabsOverlappingControlsAndAmbiguousSelection() {
        assertFalse(valid(row.map { it.copy(top = 100, bottom = 160) }))
        assertFalse(valid(row.map { it.copy(left = 0) }))
        assertFalse(valid(selected = 0))
        assertFalse(valid(selected = 2))
        assertFalse(valid(listOf(row.first())))
        assertFalse(valid(row.map { it.copy(left = it.left - 50, right = it.right - 50) }))
        assertFalse(valid(row.map { it.copy(left = it.left + 50, right = it.right + 50) }))
    }
    @Test fun staleVirtualIdentityNeverDispatchesToReplacementRoute() {
        assertTrue(VirtualNavigationRowPolicy.sameAction(7, "Store", 7, "Store"))
        assertFalse(VirtualNavigationRowPolicy.sameAction(7, "Store", 8, "Store"))
        assertFalse(VirtualNavigationRowPolicy.sameAction(7, "Store", 7, "Delete"))
    }
    @Test fun removesOpaquePanelWithoutDiscardingIconPixels() {
        val pixels = IntArray(100) { -1 }
        (22..29).forEach { pixels[it] = 0xFF000000.toInt() }
        assertTrue(VirtualNavigationPixels.removeFlatPanel(10, 10, pixels))
        assertEquals(0, pixels[0])
        assertEquals(0xFF000000.toInt(), pixels[25])
    }
    @Test fun rejectsBlankOrTexturedCaptureBeforeSuppressingNativeRow() {
        assertFalse(VirtualNavigationPixels.removeFlatPanel(10, 10, IntArray(100) { -1 }))
        val textured = IntArray(100) { -1 }; textured[0] = 0xFF808080.toInt()
        assertFalse(VirtualNavigationPixels.removeFlatPanel(10, 10, textured))
        val mixed = IntArray(100) { -1 }; mixed[0] = 0
        assertFalse(VirtualNavigationPixels.removeFlatPanel(10, 10, mixed))
        val matchingCornersButTexturedInside = IntArray(100) { -1 }
        for (y in 1..8) for (x in 1..8) matchingCornersButTexturedInside[y * 10 + x] = 0xFF808080.toInt()
        assertFalse(VirtualNavigationPixels.removeFlatPanel(10, 10, matchingCornersButTexturedInside))
    }

    @Test fun removesWhiteMatteFromAntialiasEdgesWithoutChangingTheirComposite() {
        val pixels = IntArray(100) { -1 }
        val originals = listOf(0xFFE0E0E0.toInt(), 0xFF328CFF.toInt(), 0xFF000000.toInt(), 0xFF707070.toInt())
        (22..29).forEach { pixels[it] = originals[(it - 22) % originals.size] }
        assertTrue(VirtualNavigationPixels.removeFlatPanel(10, 10, pixels, unmatte = true))
        assertTrue(pixels[22] ushr 24 in 1..254)
        assertEquals(0, pixels[22] and 0xFFFFFF)
        assertEquals(0xFF000000.toInt(), pixels[24])
        for (i in 22..29) {
            val alpha = (pixels[i] ushr 24) / 255f
            for (shift in listOf(16, 8, 0)) {
                val composite = (pixels[i] ushr shift and 255) * alpha + 255 * (1 - alpha)
                val original = originals[(i - 22) % originals.size] ushr shift and 255
                assertEquals(original.toFloat(), composite, 1.1f)
            }
        }
    }

    @Test fun preservesAlreadyTransparentArtworkWhenRemovingMatte() {
        val pixels = IntArray(100)
        (22..29).forEach { pixels[it] = 0x80328CFF.toInt() }
        assertTrue(VirtualNavigationPixels.removeFlatPanel(10, 10, pixels, unmatte = true))
        assertEquals(0x80328CFF.toInt(), pixels[25])
    }

    @Test fun nativePanelAppearanceIsIndependentOfSystemNightMode() {
        assertEquals(false, VirtualNavigationPixels.isDarkPanel(0xFFF4F7FA.toInt()))
        assertEquals(false, VirtualNavigationPixels.isDarkPanel(0xFFFFFFFF.toInt()))
        assertEquals(true, VirtualNavigationPixels.isDarkPanel(0xFF151518.toInt()))
        assertNull(VirtualNavigationPixels.isDarkPanel(0))
        assertNull(VirtualNavigationPixels.isDarkPanel(0x80FFFFFF.toInt()))
    }
}
