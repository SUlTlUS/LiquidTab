package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliSkinIndexTest {
    private fun entry(name: String, saved: Long) = BilibiliSkinIndex.Entry(
        BilibiliSkinIndex.keyFor(name, "https://i0.hdslb.com/bfs/garb/$name.png"),
        "小肉包的游C日常2026", name, "https://i0.hdslb.com/bfs/garb/$name.png", saved,
    )

    @Test fun archiveKeysAreStableFileNameSafeHex() {
        val key = BilibiliSkinIndex.keyFor("尾图标\t换行\n皮肤", "//i0.hdslb.com/a.png?x=1&y=2")
        assertEquals(key, BilibiliSkinIndex.keyFor("尾图标\t换行\n皮肤", "//i0.hdslb.com/a.png?x=1&y=2"))
        assertTrue(BilibiliSkinIndex.validKey(key))
        assertEquals(16, key.length)
        assertFalse(BilibiliSkinIndex.validKey("../evil"))
        assertFalse(BilibiliSkinIndex.validKey("ABCDEF0123456789"))
    }

    @Test fun indexRoundTripPreservesChineseTabsAndUrls() {
        val first = BilibiliSkinIndex.Entry(
            BilibiliSkinIndex.keyFor("款式 甲", "cover-a"), "主题\t一", "款式 甲\n第二行",
            "https://i0.hdslb.com/bfs/garb/a.png?a=1&b=2", 100L)
        val second = entry("款式乙", 200L)
        val decoded = BilibiliSkinIndex.decode(BilibiliSkinIndex.encode(listOf(first, second)))
        assertEquals(2, decoded.size)
        assertEquals(listOf(second, first), decoded.sortedByDescending { it.saved })
        assertEquals("主题\t一", decoded.single { it.key == first.key }.group)
        assertEquals("款式 甲\n第二行", decoded.single { it.key == first.key }.name)
        assertEquals(first.cover, decoded.single { it.key == first.key }.cover)
    }

    @Test fun malformedLinesAreIgnored() {
        val valid = entry("正常", 300L)
        val text = BilibiliSkinIndex.encode(listOf(valid)) +
            "broken-line\n" +
            "zzzzzzzzzzzzzzzz\tg\tn\tc\tnot-a-number\n" +
            "0000000000000000\tg\tn\tc\t400\n" +
            "0000000000000001\t\t\t\t"
        val decoded = BilibiliSkinIndex.decode(text)
        assertEquals(2, decoded.size)
        assertTrue(decoded.any { it.key == valid.key })
    }

    @Test fun savingSameSkinReplacesItAndRetentionIsBounded() {
        val older = (1..60).map { entry("款式$it", it.toLong()) }
        val saved = older.fold(emptyList<BilibiliSkinIndex.Entry>()) { acc, item ->
            BilibiliSkinIndex.with(acc, item)
        }
        assertEquals(BilibiliSkinIndex.MAX_ENTRIES, saved.size)
        assertEquals(60L, saved.first().saved)
        assertTrue(saved.none { it.saved <= 10L })
        val replacement = older.last().copy(saved = 500L)
        val updated = BilibiliSkinIndex.with(saved, replacement)
        assertEquals(1, updated.count { it.key == replacement.key })
        assertEquals(500L, updated.single { it.key == replacement.key }.saved)
    }

    @Test fun retentionKeepsTheSelectedSkinWhenSavingAnother() {
        val entries = (1..BilibiliSkinIndex.MAX_ENTRIES).map { entry("skin-$it", it.toLong()) }
        val selected = entries.first()
        val next = entry("new-skin", 100L)

        val updated = BilibiliSkinIndex.with(entries, next, selected.key)

        assertEquals(BilibiliSkinIndex.MAX_ENTRIES, updated.size)
        assertEquals(next, updated.first())
        assertTrue(selected in updated)
        assertFalse(entries[1] in updated)
        assertEquals(updated, BilibiliSkinIndex.decode(BilibiliSkinIndex.encode(updated)))
    }
}
