package io.github.offlineglass.hook.adapters.bilibili

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class BilibiliSkinTransferTest {
    @Test fun acceptsStandardZipDirectoryEntries() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            listOf(
                "images/" to byteArrayOf(),
                "extras/" to byteArrayOf(),
                "manifest.properties" to "format=liquidtab-bilibili-skin-1\ngroup=Themes\nname=Skin\n".toByteArray(),
                "images/head_bg" to byteArrayOf(1),
            ).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        val skin = BilibiliSkinTransfer.read(ByteArrayInputStream(output.toByteArray()))
        assertEquals("Skin", skin.name)
        assertArrayEquals(byteArrayOf(1), skin.images["head_bg"])
    }

    @Test fun manifestAcceptsUtf8Names() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            listOf(
                "manifest.properties" to "format=liquidtab-bilibili-skin-1\ngroup=我的主题\nname=蓝色皮肤\n".toByteArray(Charsets.UTF_8),
                "images/head_bg" to byteArrayOf(1),
            ).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        val skin = BilibiliSkinTransfer.read(ByteArrayInputStream(output.toByteArray()))
        assertEquals("我的主题", skin.group)
        assertEquals("蓝色皮肤", skin.name)
    }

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

    @Test fun acceptsExtensionlessAndLegacyAnimationsButRejectsDuplicateAliases() {
        val key = "tail_icon_selected_channel"
        fun read(vararg names: String): BilibiliSkinTransfer.Package {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.properties"))
                zip.write("format=liquidtab-bilibili-skin-1\ngroup=Themes\nname=Skin\n".toByteArray())
                zip.putNextEntry(ZipEntry("images/$key"))
                zip.write(1)
                names.forEach { zip.putNextEntry(ZipEntry("extras/$it")); zip.write(2) }
            }
            return BilibiliSkinTransfer.read(output.toByteArray().inputStream())
        }
        for (name in listOf(key, "$key.svga")) {
            val skin = read(name)
            assertArrayEquals(byteArrayOf(1), skin.images[key])
            assertArrayEquals(byteArrayOf(2), skin.extras["$key.svga"])
        }
        assertThrows(IllegalArgumentException::class.java) { read(key, "$key.svga") }
    }

    @Test fun normalizesOnlySupportedMediaExtensionsBeforeCheckingDuplicates() {
        fun read(vararg files: String): BilibiliSkinTransfer.Package {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.properties"))
                zip.write("format=liquidtab-bilibili-skin-1\ngroup=Themes\nname=Skin\n".toByteArray())
                for (file in listOf("images/head_bg.JPG") + files) {
                    zip.putNextEntry(ZipEntry(file))
                    zip.write(42)
                }
            }
            return BilibiliSkinTransfer.read(output.toByteArray().inputStream())
        }
        val skin = read("cover.jpeg", "effect-preview.png", "images/tail_icon_main.png",
            "extras/loading.webp", "extras/mine_video.mp4", "extras/play_middle.gif")
        assertNotNull(skin.cover)
        assertNotNull(skin.effectPreview)
        assertEquals(setOf("head_bg", "tail_icon_main"), skin.images.keys)
        assertEquals(setOf("loading", "mine_video", "play_middle"), skin.extras.keys)
        assertThrows(IllegalArgumentException::class.java) { read("images/head_bg") }
        assertThrows(IllegalArgumentException::class.java) { read("images/head_bg.png") }
        for (file in listOf("images/head_bg.jpg.png", "extras/mine_video.jpg", "../cover.jpg", "cover.exe")) {
            assertThrows(IllegalStateException::class.java) { read(file) }
        }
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
