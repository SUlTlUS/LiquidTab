package io.github.offlineglass.hook.adapters

import io.github.offlineglass.targets.AppCatalog
import org.junit.Assert.*
import org.junit.Test

class CombinedRegistryTest {
    @Test fun everyRegisteredHostResolvesToItsOwnAdapter() {
        val specs = AppAdaptation.specs
        assertTrue(specs.size > 1)
        assertEquals(specs.size, specs.map { it.packageName }.distinct().size)
        assertFalse(specs.any { it.packageName == "com.example.target" })
        for (spec in specs) {
            assertEquals(spec, AppCatalog.forPackage(spec.packageName))
            assertEquals(spec.key, TargetAdapterRegistry.forPackage(spec.packageName)?.key)
            assertSame(TargetAdapterRegistry.forKey(spec.key), TargetAdapterRegistry.forSpec(spec))
        }
        assertNull(AppCatalog.forPackage("not.a.supported.host"))
        assertNull(TargetAdapterRegistry.forPackage("not.a.supported.host"))
    }
}
