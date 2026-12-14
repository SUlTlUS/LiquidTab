package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.*
import org.junit.Test
import io.github.offlineglass.hook.adapters.bilibili.BilibiliVisualPolicy.ToolbarSpan

class BilibiliVisualPolicyTest {
    @Test fun searchReflowKeepsBothToolbarGapsWithTheOuterButtonsAnchored() {
        val slots = listOf(ToolbarSpan(0, 48), ToolbarSpan(65, 266), ToolbarSpan(269, 313), ToolbarSpan(315, 359))
        val spans = BilibiliVisualPolicy.homeToolbarSpans(slots, slots.map { it.center }, leadingCenter = 22,
            searchIndex = 1, diameter = 40, gap = 10, inset = 2)

        assertEquals(2, spans.first().left)
        assertEquals(slots.last().center, spans.last().center)
        assertTrue(slots[1].center - spans[1].center > 8)
        assertEquals(listOf(10, 10, 10), spans.zipWithNext { a, b -> b.left - a.right })
    }

    @Test fun constrainedSearchDoesNotUndoTheRightButtonSpacing() {
        val slots = listOf(ToolbarSpan(0, 48), ToolbarSpan(49, 90), ToolbarSpan(94, 138), ToolbarSpan(140, 184))
        val spans = BilibiliVisualPolicy.homeToolbarSpans(slots, slots.map { it.center }, leadingCenter = 24,
            searchIndex = 1, diameter = 40, gap = 10, inset = 2)

        assertEquals(ToolbarSpan(51, 88), spans[1])
        assertEquals(slots.last().center, spans.last().center)
        assertEquals(10, spans[3].left - spans[2].right)
    }
    @Test fun lightNeutralSkinLabelsBecomeReadableWithoutChangingOpacity() {
        assertEquals(0xff2d2e32.toInt(), BilibiliVisualPolicy.topBarText(0xffffffff.toInt(), false))
        assertEquals(0x802d2e32.toInt(), BilibiliVisualPolicy.topBarText(0x80d9dadc.toInt(), false))
    }

    @Test fun selectedPinkAndOtherNativeAccentColorsArePreserved() {
        for (color in listOf(0xfffb7299.toInt(), 0xff00aeec.toInt(), 0xff2d2e32.toInt(), 0x00ffffff)) {
            assertEquals(color, BilibiliVisualPolicy.topBarText(color, false))
        }
    }

    @Test fun darkModeLiftsDarkNeutralsAndKeepsBrightAndSelectedColors() {
        assertEquals(0xfff5f5f5.toInt(), BilibiliVisualPolicy.topBarText(0xff2d2e32.toInt(), true))
        assertEquals(0x80f5f5f5.toInt(), BilibiliVisualPolicy.topBarText(0x802d2e32.toInt(), true))
        for (color in listOf(-1, 0xffaaaaaa.toInt(), 0xfffb7299.toInt())) {
            assertEquals(color, BilibiliVisualPolicy.topBarText(color, true))
        }
    }

    @Test fun homeKeywordTextPromotesTranslucentAndMidGrayNeutralsInDarkMode() {
        val expected = BilibiliVisualPolicy.DARK_FOREGROUND
        assertEquals(expected, BilibiliVisualPolicy.homeKeywordText(0x80ffffff.toInt(), true))
        assertEquals(expected, BilibiliVisualPolicy.homeKeywordText(0x80f1f2f3.toInt(), true))
        assertEquals(
            expected,
            BilibiliVisualPolicy.homeKeywordText(BilibiliVisualPolicy.topBarText(0x80757575.toInt(), true), true),
        )
        assertEquals(expected, BilibiliVisualPolicy.homeKeywordText(0xffd0d0d0.toInt(), true))
        assertEquals(-1, BilibiliVisualPolicy.homeKeywordText(-1, true))
        assertEquals(0x20f5f5f5.toInt(), BilibiliVisualPolicy.homeKeywordText(0x20999999.toInt(), true))
        assertEquals(0x00ffffff, BilibiliVisualPolicy.homeKeywordText(0x00ffffff, true))
        for (accent in listOf(0xfffb7299.toInt(), 0x80fb7299.toInt())) {
            assertEquals(accent, BilibiliVisualPolicy.homeKeywordText(accent, true))
        }
        assertEquals(0x80ffffff.toInt(), BilibiliVisualPolicy.homeKeywordText(0x80ffffff.toInt(), false))
    }
}
