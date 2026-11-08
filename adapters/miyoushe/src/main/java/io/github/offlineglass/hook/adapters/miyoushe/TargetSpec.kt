package io.github.offlineglass.hook.adapters.miyoushe

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec("miyoushe", "com.mihoyo.hyperion", "米游社", AdapterSource.DEDICATED,
    activityHints = setOf("com.mihoyo.hyperion.main.HyperionMainActivity"),
    idHints = setOf("ll_bottom_button"),
    preferredSlots = 5..5,
    supportsPostButton = true,
    entryLabels = listOf("首页", "动态", "发布", "消息", "我的"),
    drawsNavigationInOptics = true,
)
