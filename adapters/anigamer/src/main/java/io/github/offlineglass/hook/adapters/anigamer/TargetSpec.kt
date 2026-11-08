package io.github.offlineglass.hook.adapters.anigamer

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Phone activity only; the package also contains a separate TV Compose navigation.
internal val targetSpec = TargetSpec("anigamer", "tw.com.gamer.android.animad", "動畫瘋", AdapterSource.DEDICATED,
    activityHints = setOf("tw.com.gamer.android.animad.AnimadActivity"),
    idHints = setOf("bottom_navigation"),
    classHints = setOf("com.aurelhubert.ahbottomnavigation.AHBottomNavigation"),
    preferredSlots = 4..4,
    entryLabels = listOf("首頁", "所有動畫", "觀看紀錄", "我的動畫"),
    defaultAccentColor = 0xFF00B4D8.toInt(),
)
