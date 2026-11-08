package io.github.offlineglass.hook.adapters

/** Native order is the default. Detaching/reordering is an explicit app-owned exception. */
internal data class MeloXAdapterParameters(
    val showDetachedButton: Boolean = false,
    val showMiniPlayer: Boolean = false,
    val detachedButtonIndex: Int? = null,
)
