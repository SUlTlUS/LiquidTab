package io.github.offlineglass.hook.adapters.x

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Native Compose accessibility supplies live order, labels, selection and clicks.
internal val targetSpec = TargetSpec("x", "com.twitter.android", "X", AdapterSource.DEDICATED,
    activityHints = setOf("com.x.android.main.MainActivity"),
    preferredSlots = 3..7,
    defaultIconOnly = true,
    defaultAccentColor = 0xFF1D9BF0.toInt(),
    supportsTopGlassMotionSettings = false,
)
