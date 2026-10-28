package io.github.offlineglass.targets

/** Stable display order; each app owns its own TargetSpec.kt. */
internal object TargetSpecRegistry {
    val all: List<TargetSpec> = io.github.offlineglass.hook.adapters.AppAdaptation.specs
    val byKey: Map<String, TargetSpec> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        all.associateBy(TargetSpec::key)
    }
}
