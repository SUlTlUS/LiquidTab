package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class BilibiliGarbRenderPassTest {
    @Test
    fun reusesIdenticalCopiesAndDerivesOtherPartsFromOfficialGarb() {
        val official = Any()
        val pass = BilibiliGarbRenderPass(0b011)
        val masks = mutableListOf<Int>()
        val copy: (Any, Int) -> Any = { source, mask ->
            assertSame(official, source)
            masks += mask
            Any()
        }
        val header = pass.render(official, 0b001, copy)
        assertSame(header, pass.render(header, 0b101, copy))
        val navigation = pass.render(header, 0b010, copy)
        assertNotSame(header, navigation)
        assertSame(navigation, pass.render(official, 0b010, copy))
        assertSame(official, pass.render(navigation, 0b100, copy))
        assertEquals(listOf(0b001, 0b010), masks)
    }

    @Test
    fun aLaterPassBuildsItsOwnCopyForTheSameOfficialGarb() {
        val official = Any()
        val day = BilibiliGarbRenderPass(1).render(official, 1) { _, _ -> Any() }
        val night = BilibiliGarbRenderPass(1).render(official, 1) { _, _ -> Any() }
        assertNotSame(day, night)
    }

    @Test
    fun obsoleteStartupAndSelectionCannotPublishAfterClear() {
        val requests = BilibiliGarbRequests()
        val startup = requests.next()
        val skinA = requests.next()
        val skinB = requests.next()
        val clear = requests.next()
        val callbacks = mutableListOf<String>()
        requests.publish(skinB) { callbacks += "B" }
        requests.publish(clear) { callbacks += "clear" }
        requests.publish(startup) { callbacks += "startup" }
        requests.publish(skinA) { callbacks += "A" }
        assertEquals(listOf("clear"), callbacks)
    }
}
