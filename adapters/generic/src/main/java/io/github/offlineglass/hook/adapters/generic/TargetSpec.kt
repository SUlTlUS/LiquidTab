package io.github.offlineglass.hook.adapters.generic

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// Set evidence-backed activity/resource/class hints here for the target app.
internal val targetSpec = TargetSpec("generic", "com.example.target", "Generic", AdapterSource.GENERIC_FALLBACK,
    preferredSlots = 2..6,
)
