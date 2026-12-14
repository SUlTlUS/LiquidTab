package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliHomeKeywordContrastTest {
    private class FakeComposer
    private class FakeAnnotatedString

    @Suppress("UNUSED_PARAMETER")
    private object Fixtures {
        @JvmStatic fun textStringTwoInts(
            text: String,
            modifier: Any?,
            color: Long,
            composer: FakeComposer?,
            changed: Int,
            defaultMask: Int,
        ) = Unit

        @JvmStatic fun textAnnotatedThreeInts(
            text: FakeAnnotatedString,
            modifier: Any?,
            color: Long,
            fontSize: Long,
            composer: FakeComposer?,
            changed: Int,
            changed1: Int,
            defaultMask: Int,
        ) = Unit

        @JvmStatic fun textStringFourInts(
            text: String,
            modifier: Any?,
            color: Long,
            fontSize: Long,
            composer: FakeComposer?,
            changed: Int,
            changed1: Int,
            changed2: Int,
            defaultMask: Int,
        ) = Unit

        @JvmStatic fun textMissingComposer(
            text: String,
            modifier: Any?,
            color: Long,
            changed: Int,
            defaultMask: Int,
        ) = Unit

        @JvmStatic fun textMissingColor(
            text: String,
            modifier: Any?,
            fontWeight: Any?,
            composer: FakeComposer?,
            changed: Int,
            defaultMask: Int,
        ) = Unit

        @JvmStatic fun textWithColorProducer(
            text: String,
            colorProducer: Any?,
            modifier: Any?,
            autoSize: Any?,
            fontSize: Long,
            composer: FakeComposer?,
            changed: Int,
            changed1: Int,
            defaultMask: Int,
        ) = Unit
    }

    @Test fun composeClassBuildsHostNamesWithoutLiteralShrinkage() {
        assertEquals(
            "androidx.compose.ui.platform.AndroidComposeView",
            composeClass("androidx", "compose", "ui", "platform", "AndroidComposeView"),
        )
    }

    @Test fun resolveComposeTextColorFixesUnspecifiedDefaultAndNeutralGraysInDarkMode() {
        val darkExpected = (BilibiliVisualPolicy.DARK_FOREGROUND.toLong() and 0xffffffffL) shl 32
        val lightExpected = (BilibiliVisualPolicy.LIGHT_FOREGROUND.toLong() and 0xffffffffL) shl 32

        assertEquals(
            darkExpected,
            BilibiliHomeKeywordContrast.resolveComposeTextColor(16L, 0, colorIndex = 2, dark = true),
        )
        assertEquals(
            lightExpected,
            BilibiliHomeKeywordContrast.resolveComposeTextColor(16L, 0, colorIndex = 2, dark = false),
        )
        assertEquals(
            darkExpected,
            BilibiliHomeKeywordContrast.resolveComposeTextColor(
                0xFF9499A0L shl 32,
                1 shl 2,
                colorIndex = 2,
                dark = true,
            ),
        )
        for (neutral in listOf(0xFF9499A0L, 0xFFB0B0B0L, 0x80FFFFFFL)) {
            assertEquals(
                darkExpected,
                BilibiliHomeKeywordContrast.resolveComposeTextColor(
                    neutral shl 32,
                    0,
                    colorIndex = 2,
                    dark = true,
                ),
            )
        }
    }

    @Test fun resolveComposeTextColorPreservesAccentsAndFullyTransparentText() {
        assertNull(
            BilibiliHomeKeywordContrast.resolveComposeTextColor(
                0xFFFB7299L shl 32,
                0,
                colorIndex = 2,
                dark = true,
            ),
        )
        assertNull(
            BilibiliHomeKeywordContrast.resolveComposeTextColor(
                0xFF00AEECL shl 32,
                0,
                colorIndex = 2,
                dark = true,
            ),
        )
        assertNull(
            BilibiliHomeKeywordContrast.resolveComposeTextColor(
                0x00FFFFFFL shl 32,
                0,
                colorIndex = 2,
                dark = true,
            ),
        )
    }

    @Test fun matchTextContractCoversStringAndAnnotatedStringOverloads() {
        val composerName = FakeComposer::class.java.name
        val annotatedName = FakeAnnotatedString::class.java.name

        val two = Fixtures::class.java.declaredMethods.first { it.name == "textStringTwoInts" }
        val twoContract = BilibiliHomeKeywordContrast.matchTextContract(two, composerName, annotatedName)
        assertNotNull(twoContract)
        assertEquals(3, twoContract?.composerIndex)
        assertEquals(2, twoContract?.colorIndex)
        assertEquals(4, twoContract?.changedIndex)
        assertEquals(5, twoContract?.defaultIndex)

        val three = Fixtures::class.java.declaredMethods.first { it.name == "textAnnotatedThreeInts" }
        val threeContract = BilibiliHomeKeywordContrast.matchTextContract(three, composerName, annotatedName)
        assertNotNull(threeContract)
        assertEquals(4, threeContract?.composerIndex)
        assertEquals(2, threeContract?.colorIndex)
        assertEquals(5, threeContract?.changedIndex)
        assertEquals(7, threeContract?.defaultIndex)

        val four = Fixtures::class.java.declaredMethods.first { it.name == "textStringFourInts" }
        val fourContract = BilibiliHomeKeywordContrast.matchTextContract(four, composerName, annotatedName)
        assertNotNull(fourContract)
        assertEquals(4, fourContract?.composerIndex)
        assertEquals(2, fourContract?.colorIndex)
        assertEquals(5, fourContract?.changedIndex)
        assertEquals(8, fourContract?.defaultIndex)

        val noComposer = Fixtures::class.java.declaredMethods.first { it.name == "textMissingComposer" }
        assertNull(BilibiliHomeKeywordContrast.matchTextContract(noComposer, composerName, annotatedName))

        val noColor = Fixtures::class.java.declaredMethods.first { it.name == "textMissingColor" }
        assertNull(BilibiliHomeKeywordContrast.matchTextContract(noColor, composerName, annotatedName))

        val colorProducer = Fixtures::class.java.declaredMethods.first { it.name == "textWithColorProducer" }
        assertNull(BilibiliHomeKeywordContrast.matchTextContract(colorProducer, composerName, annotatedName))
    }
}
