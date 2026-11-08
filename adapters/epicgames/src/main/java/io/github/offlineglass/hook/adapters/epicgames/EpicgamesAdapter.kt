package io.github.offlineglass.hook.adapters.epicgames

import io.github.offlineglass.hook.adapters.VirtualNavigationAdapter
import io.github.offlineglass.hook.adapters.VirtualNavigationProfile

/** Compose semantics owns the optional tab list, selected state and native click action. */
internal object EpicgamesAdapter : VirtualNavigationAdapter("epicgames", VirtualNavigationProfile(
    activityNames = setOf("com.epicgames.portal.ui.MainActivity"),
    labelResourceNames = setOf("navbar_store", "navbar_social", "navbar_communities", "navbar_auth", "navbar_settings"),
    requiredLabelResourceNames = setOf("navbar_store", "navbar_settings"),
    minSlots = 2,
    maxSlots = 5,
))
