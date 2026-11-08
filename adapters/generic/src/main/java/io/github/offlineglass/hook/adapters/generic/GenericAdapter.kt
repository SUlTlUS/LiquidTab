package io.github.offlineglass.hook.adapters.generic

import io.github.offlineglass.hook.adapters.TargetAdapter

/** Inherits the common discovery, lifecycle, glass rendering and native tap path. */
internal object GenericAdapter : TargetAdapter {
    override val key = "generic"
}
