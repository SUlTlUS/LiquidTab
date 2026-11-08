package io.github.offlineglass.hook.adapters.mxplayer

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

internal val targetSpec = TargetSpec("mxplayer", "com.mxtech.videoplayer.ad", "MX 播放器", AdapterSource.DEDICATED,
    activityHints = setOf("com.mxtech.videoplayer.ad.ActivityWelcomeMX"),
    idHints = setOf("online_bottom_layout"),
    preferredSlots = 2..7,
    // MX's local/online delegates hide and reorder tabs at runtime. Labels are
    // taken from the live native row, never a fixed regional tab list.
    entryLabels = emptyList(),
    defaultAccentColor = 0xFF3C8CF0.toInt(),
    glassAccentColor = 0xFF3C8CF0.toInt(),
    drawsNavigationInOptics = true,
    sceneVisibilityAnimation = true,
)
