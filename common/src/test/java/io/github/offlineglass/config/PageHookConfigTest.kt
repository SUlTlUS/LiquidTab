package io.github.offlineglass.config

import org.junit.Assert.*
import org.junit.Test

class PageHookConfigTest {
    @Test fun missingSettingsPreserveExistingEffects() {
        assertEquals(PageHookConfig(true, true, true, true, true, true, true), PageHookConfig.read({ _, fallback -> fallback }))
    }

    @Test fun switchesRoundTripIndependentlyThroughPreferenceAndIpcKeys() {
        val states = listOf(false, true)
        for (topBar in states) for (playback in states) {
            for (search in states) for (favorites in states) {
                for (home in states) for (following in states) for (listenPlayer in states) {
                    for (bottomBar in states) {
                        val value = PageHookConfig(topBar, playback, search, favorites, home, following, listenPlayer, bottomBar)
                        val saved = mutableMapOf<String, Boolean>()
                        value.write { key, enabled -> saved[key] = enabled }
                        assertEquals(value, PageHookConfig.read({ key, fallback -> saved[key] ?: fallback }))
                        assertEquals(8, saved.size)
                        assertEquals(topBar && home, value.homeTopBarEnabled)
                        assertEquals(topBar && following, value.followingTopBarEnabled)
                    }
                }
            }
        }
    }

    @Test fun partialAppOverrideInheritsTheOtherSwitches() {
        val saved = mapOf(
            PageHookConfig.KEY_TOP_BAR to true,
            PageHookConfig.KEY_FAVORITES to true,
            PageHookConfig.KEY_FOLLOWING_TOP_BAR to true,
        )
        assertEquals(
            PageHookConfig(true, false, false, true, false, true, false),
            PageHookConfig.read(
                { key, fallback -> saved[key] ?: fallback },
                PageHookConfig(false, false, false, false, false, false, false),
            ),
        )
    }
}
