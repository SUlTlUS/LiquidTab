package io.github.offlineglass.hook.adapters.netease

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec("netease", "com.netease.cloudmusic", "网易云音乐", AdapterSource.DEDICATED,
    activityHints = setOf("com.netease.cloudmusic.activity.MainActivity"),
    classHints = setOf("com.netease.cloudmusic.theme.ui.NavigationTabLayout"),
    entryLabels = listOf("推荐", "发现", "漫游", "动态", "我的"),
    preferredSlots = 3..5,
    supportsTopGlassMotionSettings = false,
    supportsPageHookSwitches = true,
    supportsPlaybackHookSwitch = false,
    defaultAccentColor = 0xFFE60026.toInt())
