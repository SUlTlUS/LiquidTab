package io.github.offlineglass.hook

import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopBarStyle
import io.github.offlineglass.config.TopGlassConfig
import org.junit.Assert.*
import org.junit.Test

class HookConfigSnapshotsTest {
    private val target = "tv.danmaku.bili"
    private fun config(top: TopBarStyle, bottom: BottomBarStyle) = GlassConfig(
        topGlass = TopGlassConfig(top), bottomBarStyle = bottom,
    )

    @Test fun managerUnavailableNeverReplacesConfirmedStylesWithBootstrapDefaults() {
        for (top in TopBarStyle.entries) for (bottom in BottomBarStyle.entries) {
            val cache = HookConfigSnapshots()
            val saved = config(top, bottom)
            cache.accept(target, HookConfigSnapshot(saved, 20L))
            repeat(3) {
                assertEquals(saved, cache.fallback(target) { error("Must not re-read old XML") })
            }
        }
    }

    @Test fun restoredSnapshotWorksInANewHostProcessAndRejectsAnOlderReply() {
        val saved = HookConfigSnapshot(config(TopBarStyle.IOS27, BottomBarStyle.IOS26), 20L)
        val restarted = HookConfigSnapshots()
        restarted.accept(target, saved)
        val older = HookConfigSnapshot(config(TopBarStyle.IOS26, BottomBarStyle.IOS27), 10L)
        assertEquals(saved, restarted.accept(target, older))
        assertEquals(saved.config, restarted.fallback(target) { error("Manager is stopped") })
    }

    @Test fun newerSettingsReplaceTheLastSnapshotAndEqualRevisionsRemainUsable() {
        val cache = HookConfigSnapshots()
        val old = config(TopBarStyle.IOS26, BottomBarStyle.IOS27)
        val current = config(TopBarStyle.IOS27, BottomBarStyle.IOS26)
        cache.accept(target, HookConfigSnapshot(old, 1L))
        assertEquals(current, cache.accept(target, HookConfigSnapshot(current, 2L)).config)
        assertEquals(old, cache.accept(target, HookConfigSnapshot(old, 2L)).config)
    }

    @Test fun aConcurrentConfirmedReplyWinsOverABootstrapReadAlreadyInFlight() {
        val cache = HookConfigSnapshots()
        val current = config(TopBarStyle.IOS27, BottomBarStyle.IOS26)
        val result = cache.fallback(target) {
            cache.accept(target, HookConfigSnapshot(current, 2L))
            GlassConfig()
        }
        assertEquals(current, result)
    }

    @Test fun snapshotsCannotLeakBetweenPackagesAndFreshInstallsCanStillBootstrap() {
        val cache = HookConfigSnapshots()
        val saved = config(TopBarStyle.IOS27, BottomBarStyle.IOS26)
        cache.accept(target, HookConfigSnapshot(saved, 1L))
        var reads = 0
        assertEquals(GlassConfig(), cache.fallback("com.netease.cloudmusic") { reads++; GlassConfig() })
        assertEquals(1, reads)
        assertEquals(saved, cache.get(target)!!.config)
    }

    @Test fun duplicateReceiversStillScheduleTheFirstConfirmedSnapshotForDisk() {
        val cache = HookConfigSnapshots()
        val saved = HookConfigSnapshot(config(TopBarStyle.IOS27, BottomBarStyle.IOS26), 1L)
        cache.accept(target, saved)
        cache.accept(target, saved)
        assertEquals(saved, cache.pendingSave(target))
        assertNull(cache.pendingSave(target))
    }

    @Test fun failedSnapshotWritesCanRetryWithoutDroppingANewerRevision() {
        val cache = HookConfigSnapshots()
        val old = HookConfigSnapshot(GlassConfig(), 1L)
        val current = HookConfigSnapshot(config(TopBarStyle.IOS27, BottomBarStyle.IOS26), 2L)
        cache.accept(target, old)
        assertEquals(old, cache.pendingSave(target))
        cache.accept(target, current)
        assertEquals(current, cache.pendingSave(target))
        cache.saveFailed(target, old)
        assertNull(cache.pendingSave(target))
        cache.saveFailed(target, current)
        assertEquals(current, cache.pendingSave(target))
    }
}
