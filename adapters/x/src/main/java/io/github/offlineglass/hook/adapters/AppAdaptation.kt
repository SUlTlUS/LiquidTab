package io.github.offlineglass.hook.adapters

import io.github.offlineglass.hook.adapters.x.XAdapter
import io.github.offlineglass.hook.adapters.x.targetSpec
import io.github.offlineglass.targets.TargetSpec

internal object AppAdaptation {
    val specs: List<TargetSpec> = listOf(targetSpec)
    val adapters: List<TargetAdapter> = listOf(XAdapter)
}
