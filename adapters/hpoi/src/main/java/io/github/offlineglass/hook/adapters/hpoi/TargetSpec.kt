package io.github.offlineglass.hook.adapters.hpoi

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Hpoi 2.43: activity_main.xml and MainActivity.initView / native menu callbacks.
internal val targetSpec = TargetSpec("hpoi", "net.hpoi", "Hpoi", AdapterSource.DEDICATED,
    activityHints = setOf("net.hpoi.ui.common.MainActivity"),
    idHints = setOf("nav_view"),
    classHints = setOf("com.google.android.material.bottomnavigation.BottomNavigationView"),
    preferredSlots = 5..5,
    entryLabels = listOf("首页", "资料库", "相册", "商城", "我的"),
    defaultAccentColor = 0xFF35CDFF.toInt(),
)
