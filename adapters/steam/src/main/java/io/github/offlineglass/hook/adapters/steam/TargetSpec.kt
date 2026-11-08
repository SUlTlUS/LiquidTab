package io.github.offlineglass.hook.adapters.steam

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// The packaged main component is React Native; slots are discovered by RN role tags.
internal val targetSpec = TargetSpec("steam", "com.valvesoftware.android.steam.community", "Steam", AdapterSource.DEDICATED,
    activityHints = setOf("com.valvesoftware.android.steam.community.MainActivity"),
    preferredSlots = 3..6,
    defaultAccentColor = 0xFF66C0F4.toInt(),
    supportsTopGlassMotionSettings = false,
)
