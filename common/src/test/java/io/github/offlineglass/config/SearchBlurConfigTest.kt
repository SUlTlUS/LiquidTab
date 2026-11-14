package io.github.offlineglass.config

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchBlurConfigTest {
    @Test fun olderSettingsKeepNativeAtFullStrength() {
        val value = SearchBlurConfig.read({ _, fallback -> fallback })
        assertEquals(SearchBlurConfig(SearchBlurMode.COLOR_OS, 100), value)
    }

    @Test fun modesAndStrengthRoundTrip() {
        for (mode in SearchBlurMode.entries) for (percent in listOf(0, 50, 100)) {
            val value = SearchBlurConfig(mode, percent)
            val saved = mutableMapOf<String, Int>()
            value.write { key, int -> saved[key] = int }
            assertEquals(value, SearchBlurConfig.read({ key, fallback -> saved[key] ?: fallback }))
        }
    }
}
