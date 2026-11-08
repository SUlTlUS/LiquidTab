package io.github.offlineglass.hook.adapters.bambu

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Handy 4.3.0: iy0 tab enum; labels are resolved from the host's current locale.
internal val targetSpec = TargetSpec("bambu", "com.bambulab.creator", "Bambu Handy", AdapterSource.DEDICATED,
    activityHints = setOf("com.bambulab.bambulab.MainActivity"),
    preferredSlots = 3..4,
    defaultAccentColor = 0xff00ae42.toInt(),
)
