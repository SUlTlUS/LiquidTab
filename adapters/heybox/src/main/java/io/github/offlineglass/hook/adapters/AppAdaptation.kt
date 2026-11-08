package io.github.offlineglass.hook.adapters

import io.github.offlineglass.hook.adapters.heybox.HeyboxAdapter
import io.github.offlineglass.hook.adapters.heybox.targetSpec
import io.github.offlineglass.targets.TargetSpec

internal object AppAdaptation {
    val specs: List<TargetSpec> = listOf(targetSpec)
    val adapters: List<TargetAdapter> = listOf(HeyboxAdapter)
}
