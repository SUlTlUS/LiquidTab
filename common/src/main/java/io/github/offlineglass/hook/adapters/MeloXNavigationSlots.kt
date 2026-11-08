package io.github.offlineglass.hook.adapters

/** Native indices survive hiding/reordering and detaching an action from the main capsule. */
internal data class MeloXNavigationSlots(val primary: List<Int>, val detached: Int?)

internal fun meloXNavigationSlots(
    visible: List<Int>, parameters: MeloXAdapterParameters, reverse: Boolean = false,
): MeloXNavigationSlots {
    val detached = parameters.detachedButtonIndex?.takeIf {
        parameters.showDetachedButton && it in visible
    }
    val primary = visible.filterNot { it == detached }.let { if (reverse) it.asReversed() else it }
    return MeloXNavigationSlots(primary, detached)
}

internal fun meloXAccent(custom: Int?, adapter: Int?, native: Int?, fallback: Int): Int =
    custom ?: adapter ?: native ?: fallback
