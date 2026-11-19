package io.github.offlineglass.config

import org.junit.Assert.*
import org.junit.Test

class PageHookConfigTest {
    @Test fun missingSettingsPreserveExistingEffects() {
        assertEquals(PageHookConfig(true, true, true, true), PageHookConfig.read({ _, fallback -> fallback }))
    }

    @Test fun switchesRoundTripIndependentlyThroughPreferenceAndIpcKeys() {
        for (topBar in listOf(false, true)) for (playback in listOf(false, true)) {
            for (search in listOf(false, true)) for (favorites in listOf(false, true)) {
                val value = PageHookConfig(topBar, playback, search, favorites)
                val saved = mutableMapOf<String, Boolean>()
                value.write { key, enabled -> saved[key] = enabled }
                assertEquals(value, PageHookConfig.read({ key, fallback -> saved[key] ?: fallback }))
                assertEquals(4, saved.size)
            }
        }
    }

    @Test fun partialAppOverrideInheritsTheOtherSwitches() {
        val saved = mapOf(
            PageHookConfig.KEY_TOP_BAR to true,
            PageHookConfig.KEY_FAVORITES to true,
        )
        assertEquals(
            PageHookConfig(true, false, false, true),
            PageHookConfig.read(
                { key, fallback -> saved[key] ?: fallback },
                PageHookConfig(false, false, false, false),
            ),
        )
    }
}
