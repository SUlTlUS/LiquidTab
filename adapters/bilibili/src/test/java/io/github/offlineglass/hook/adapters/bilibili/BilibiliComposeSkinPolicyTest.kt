package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliComposeSkinPolicyTest {
    @Test fun localSkinCanBeReappliedAfterDefault() {
        assertEquals("head" to "tab", BilibiliComposeSkinPolicy.fallbackPaths(true, true, true, "head", "tab"))
        assertNull(BilibiliComposeSkinPolicy.fallbackPaths(true, false, false, null, null))
        assertEquals("head" to "tab", BilibiliComposeSkinPolicy.fallbackPaths(true, true, true, "head", "tab"))
    }

    @Test fun officialAndUnrelatedConversionsStayUntouched() {
        assertNull(BilibiliComposeSkinPolicy.fallbackPaths(true, true, false, "head", "tab"))
        assertNull(BilibiliComposeSkinPolicy.fallbackPaths(false, true, true, "head", "tab"))
        assertNull(BilibiliComposeSkinPolicy.fallbackPaths(true, true, true, null, null))
        assertEquals("head" to "head", BilibiliComposeSkinPolicy.fallbackPaths(true, true, true, "head", null))
    }
}
