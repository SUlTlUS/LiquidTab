package io.github.offlineglass.hook.adapters.bilibili

import io.github.offlineglass.hook.adapters.bilibili.BilibiliSegmentedTopBar.KeywordRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliSearchKeywordLayoutTest {
    @Test fun extractSemanticsTextNormalizesCollectionsAndSkipsEmptyValues() {
        assertEquals("热搜关键词", BilibiliSegmentedTopBar.extractSemanticsText(listOf("热搜关键词")))
        assertEquals("热搜关键词", BilibiliSegmentedTopBar.extractSemanticsText(listOf("  热搜", "关键词  ")))
        assertNull(BilibiliSegmentedTopBar.extractSemanticsText(emptyList<String>()))
        assertNull(BilibiliSegmentedTopBar.extractSemanticsText("[]"))
        assertNull(BilibiliSegmentedTopBar.extractSemanticsText("   "))
        assertNull(BilibiliSegmentedTopBar.extractSemanticsText(null))
    }

    @Test fun resolveSearchKeywordClipsTextWithoutTouchingLeadingIcon() {
        val density = 3f
        val keyword = BilibiliSegmentedTopBar.resolveSearchKeyword(
            text = "  今天看什么  ",
            capsuleBounds = KeywordRect(100, 10, 620, 142),
            anchorBounds = KeywordRect(104, 25, 624, 127),
            textBounds = KeywordRect(194, 52, 420, 100),
            iconRight = 182,
            trailingLeft = null,
            density = density,
            textSizePx = 42f,
        )

        assertNotNull(keyword)
        val resolved = requireNotNull(keyword)
        assertEquals("今天看什么", resolved.text)
        assertTrue(resolved.clipOut.left > 182)
        assertTrue(resolved.clipOut.left <= 194)
        assertTrue(resolved.clipOut.right >= 612)
        assertTrue(resolved.drawLeft >= 191f)
        assertTrue(resolved.drawRight > resolved.drawLeft)
        assertEquals(76f, resolved.centerY, 0.01f)
        assertEquals(42f, requireNotNull(resolved.textSizePx), 0.01f)
    }

    @Test fun resolveSearchKeywordPreservesTrailingIconAndRejectsInvalidInputs() {
        val density = 3f
        val trailing = 560
        val keyword = BilibiliSegmentedTopBar.resolveSearchKeyword(
            text = "超长热搜关键词测试文本",
            capsuleBounds = KeywordRect(100, 10, 620, 142),
            anchorBounds = KeywordRect(104, 25, 624, 127),
            textBounds = KeywordRect(194, 52, 540, 100),
            iconRight = 182,
            trailingLeft = trailing,
            density = density,
        )

        assertNotNull(keyword)
        val resolved = requireNotNull(keyword)
        assertTrue(resolved.clipOut.left > 182)
        assertTrue(resolved.clipOut.right < trailing)
        assertTrue(resolved.drawRight < trailing.toFloat())
        assertNull(resolved.textSizePx)

        assertNull(
            BilibiliSegmentedTopBar.resolveSearchKeyword(
                text = "   ",
                capsuleBounds = KeywordRect(100, 10, 620, 142),
                anchorBounds = KeywordRect(104, 25, 624, 127),
                textBounds = KeywordRect(194, 52, 420, 100),
                iconRight = 182,
                trailingLeft = null,
                density = density,
            ),
        )
        assertNull(
            BilibiliSegmentedTopBar.resolveSearchKeyword(
                text = "热搜词",
                capsuleBounds = KeywordRect(100, 10, 130, 142),
                anchorBounds = KeywordRect(100, 25, 130, 127),
                textBounds = KeywordRect(110, 52, 120, 100),
                iconRight = 105,
                trailingLeft = null,
                density = density,
            ),
        )
    }
}
