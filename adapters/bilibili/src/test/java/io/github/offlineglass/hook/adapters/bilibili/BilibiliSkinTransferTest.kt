package io.github.offlineglass.hook.adapters.bilibili

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class BilibiliSkinTransferTest {
    @Test fun roundTripIncludesCoverArtAndExtras() {
        val skin = BilibiliSkinTransfer.Package(
            group = "测试合集", name = "夜色", coverUrl = "https://i0.hdslb.com/bfs/garb/cover.png",
            cover = byteArrayOf(1, 2, 3), images = mapOf("head_bg" to byteArrayOf(4, 5),
                "tail_bg" to byteArrayOf(6, 7)),
            extras = mapOf(BilibiliThemeExtras.PLAY_ICON to byteArrayOf(8, 9)), mineLoop = true,
            effectPreview = byteArrayOf(10, 11, 12),
            colors = mapOf("tail_color" to "#ffffff", "color_mode" to "light"))
        val stream = ByteArrayOutputStream()
        BilibiliSkinTransfer.write(stream, skin)
        val decoded = BilibiliSkinTransfer.read(ByteArrayInputStream(stream.toByteArray()))
        assertEquals(skin.group, decoded.group)
        assertEquals(skin.name, decoded.name)
        assertEquals(skin.coverUrl, decoded.coverUrl)
        assertEquals(skin.mineLoop, decoded.mineLoop)
        assertEquals(skin.colors, decoded.colors)
        assertArrayEquals(skin.cover, decoded.cover)
        assertArrayEquals(skin.effectPreview, decoded.effectPreview)
        skin.images.forEach { (key, value) -> assertArrayEquals(value, decoded.images[key]) }
        skin.extras.forEach { (key, value) -> assertArrayEquals(value, decoded.extras[key]) }
    }

    @Test fun invalidArchiveCannotBeAccepted() {
        fun archive(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                entries.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                }
            }
        }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) {
            BilibiliSkinTransfer.read(ByteArrayInputStream(
                archive("images/head_bg" to byteArrayOf(1))))
        }
        assertThrows(IllegalStateException::class.java) {
            BilibiliSkinTransfer.read(ByteArrayInputStream(
                archive("../evil" to byteArrayOf(1))))
        }
    }

    @Test fun imageSizeIsLimitedEvenIfZipCompressesWell() {
        val skin = BilibiliSkinTransfer.Package("合集", "主题", "", null,
            mapOf("head_bg" to ByteArray(BilibiliLocalSkin.MAX_IMAGE_BYTES + 1)),
            emptyMap(), false)
        assertThrows(IllegalArgumentException::class.java) {
            BilibiliSkinTransfer.write(ByteArrayOutputStream(), skin)
        }
    }
}
