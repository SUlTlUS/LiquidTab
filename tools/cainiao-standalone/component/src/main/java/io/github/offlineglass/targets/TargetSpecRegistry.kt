package io.github.offlineglass.targets
internal object TargetSpecRegistry {
    val all = listOf(io.github.offlineglass.hook.adapters.cainiao.targetSpec)
    val byKey = all.associateBy(TargetSpec::key)
}
