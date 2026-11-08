package io.github.offlineglass.hook.adapters.skland

import io.github.offlineglass.hook.adapters.VirtualNavigationAdapter
import io.github.offlineglass.hook.adapters.VirtualNavigationProfile

/** Inherits the common discovery, lifecycle, glass rendering and native tap path. */
internal object SklandAdapter : VirtualNavigationAdapter("skland", VirtualNavigationProfile(
    activityNames = setOf("com.hypergryph.skland.MainActivity"),
    sourceResourceNames = setOf("bottomNavCompose"),
))
