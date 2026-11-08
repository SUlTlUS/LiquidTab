package io.github.offlineglass.hook.adapters.uuremote

import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.TargetSpec

// The native home presenter conditionally includes CloudPc; no host version gate.
internal val targetSpec = TargetSpec("uuremote", "com.netease.uuremote", "UU远程", AdapterSource.DEDICATED,
    activityHints = setOf("com.remote.app.ui.activity.ComposeMainActivity"),
    preferredSlots = 3..4,
)
