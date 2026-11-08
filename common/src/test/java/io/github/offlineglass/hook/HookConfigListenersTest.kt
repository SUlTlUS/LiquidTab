package io.github.offlineglass.hook

import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopBarStyle
import io.github.offlineglass.config.TopGlassConfig
import org.junit.Assert.*
import org.junit.Test

class HookConfigListenersTest {
    private val netease = "com.netease.cloudmusic"

    @Test fun bothTopAndBottomStyleChangesReachTheCustomHostWithoutAFramePoll() {
        val listeners = HookConfigListeners()
        val received = mutableListOf<GlassConfig>()
        val subscription = listeners.add(netease, received::add)
        val configs = TopBarStyle.entries.flatMap { top -> BottomBarStyle.entries.map { bottom ->
            GlassConfig(topGlass = TopGlassConfig(top), bottomBarStyle = bottom)
        } }
        configs.forEach { listeners.publish(netease, it) }
        assertEquals(configs, received)
        subscription.close()
    }

    @Test fun recreatingAHostStopsNotificationsToTheDisposedHeader() {
        val listeners = HookConfigListeners()
        var oldCalls = 0
        val old = listeners.add(netease) { oldCalls++ }
        listeners.publish(netease, GlassConfig())
        old.close()
        old.close()
        var activeCalls = 0
        val active = listeners.add(netease) { activeCalls++ }
        listeners.publish(netease, GlassConfig(topGlass = TopGlassConfig(TopBarStyle.IOS27)))
        assertEquals(1, oldCalls)
        assertEquals(1, activeCalls)
        active.close()
    }

    @Test fun anotherAppsUpdateCannotChangeTheNeteaseHeader() {
        val listeners = HookConfigListeners()
        var calls = 0
        val subscription = listeners.add(netease) { calls++ }
        listeners.publish("tv.danmaku.bili", GlassConfig())
        assertEquals(0, calls)
        listeners.publish(netease, GlassConfig())
        assertEquals(1, calls)
        subscription.close()
    }
}
