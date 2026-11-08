package io.github.offlineglass.hook.adapters.heybox

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec("heybox", "com.max.xiaoheihe", "小黑盒", AdapterSource.DEDICATED,
    activityHints = setOf("com.max.xiaoheihe.MainActivity"),
    idHints = setOf("rg_main"),
    preferredSlots = 6..6,
    supportsPostButton = true,
    entryLabels = listOf("首页", "热榜", "原生第三页", "发布", "游戏", "我的"),
    drawsNavigationInOptics = true,
)
