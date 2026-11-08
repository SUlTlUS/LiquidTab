package io.github.offlineglass.hook.adapters.taptap

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec("taptap", "com.taptap", "TapTap", AdapterSource.DEDICATED,
    idHints = setOf("tb_layout_home_bottom_bar"),
    classHints = setOf("com.taptap.other.basic.impl.ui.HomeBottomBar"),
    preferredSlots = 2..7,
    entryLabels = listOf("找游戏", "排行榜", "社区", "消息", "我的游戏"),
    drawsNavigationInOptics = true,
    defaultAccentColor = 0xFF00B9AE.toInt(),
)
