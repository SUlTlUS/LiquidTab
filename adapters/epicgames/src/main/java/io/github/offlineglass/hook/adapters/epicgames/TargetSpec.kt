package io.github.offlineglass.hook.adapters.epicgames

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Optional Social / Communities / Auth tabs depend on native account capabilities.
internal val targetSpec = TargetSpec("epicgames", "com.epicgames.portal", "Epic Games", AdapterSource.DEDICATED,
    activityHints = setOf("com.epicgames.portal.ui.MainActivity"),
    preferredSlots = 2..5,
    defaultAccentColor = 0xFF26BBFF.toInt(),
    supportsTopGlassMotionSettings = false,
)
