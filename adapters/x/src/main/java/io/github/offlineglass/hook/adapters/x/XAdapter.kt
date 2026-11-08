package io.github.offlineglass.hook.adapters.x

import io.github.offlineglass.hook.adapters.VirtualNavigationAdapter
import io.github.offlineglass.hook.adapters.VirtualNavigationProfile

/** Inherits the common discovery, lifecycle, glass rendering and native tap path. */
internal object XAdapter : VirtualNavigationAdapter("x", VirtualNavigationProfile(
    activityNames = setOf("com.x.android.main.MainActivity"),
    labelResourceNames = setOf(
        "home_title", "tab_explore_title", "grok_tab_name", "settings_notifications_timeline",
        "home_direct_messages", "tab_communities", "spaces_tab_name",
    ),
    requiredLabelResourceNames = setOf("home_title"),
    minSlots = 3,
))
