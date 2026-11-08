package io.github.offlineglass.hook.adapters

internal object TargetHookSignalsRegistry {
    fun forKey(key: String): List<TargetHookSignal> {
        TargetAdapterRegistry.forKey(key)?.hookSignals()
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        return io.github.offlineglass.targets.TargetSpecRegistry.all
            .firstOrNull { it.key == key }?.hookSignals ?: emptyList()
    }
}

internal fun commonMiuixSignals(): List<TargetHookSignal> = listOf(
    TargetHookSignal("miuix.navigator.bottomnavigation.BottomNavigationView", listOf("onAttachedToWindow", "setSelectedItemId")),
    TargetHookSignal("miuix.navigator.navigation.NavigationBarView", listOf("onAttachedToWindow", "inflateMenu", "show", "hide")),
)
