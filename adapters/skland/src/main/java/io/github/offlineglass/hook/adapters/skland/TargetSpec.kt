package io.github.offlineglass.hook.adapters.skland

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// APK container_page_fragment contains the bottom-only ComposeView below.
internal val targetSpec = TargetSpec("skland", "com.hypergryph.skland", "森空岛", AdapterSource.DEDICATED,
    activityHints = setOf("com.hypergryph.skland.MainActivity"),
    idHints = setOf("bottomNavCompose"),
    preferredSlots = 2..7,
    defaultAccentColor = 0xFF19A77B.toInt(),
    supportsTopGlassMotionSettings = false,
)
