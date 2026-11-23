package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliBottomGarbContractTest {
    @Test fun resolvesTheFullBottomUpdateAndTheSlotRebuildBySignature() {
        assertEquals("update", BilibiliBottomGarbContract.updateMethod(Home::class.java, Garb::class.java)?.name)
        assertEquals(
            SlotFactory::class.java,
            BilibiliBottomGarbContract.slotGarbMethod(
                Home::class.java, Garb::class.java, TabHost::class.java,
            )?.declaringClass,
        )
    }

    @Test fun skipsAmbiguousRenderersAndUnrelatedGarbConsumers() {
        assertNull(BilibiliBottomGarbContract.slotGarbMethod(
            AmbiguousHome::class.java, Garb::class.java, TabHost::class.java,
        ))
        assertNull(BilibiliBottomGarbContract.slotGarbMethod(
            Home::class.java, Garb::class.java, OtherSlot::class.java,
        ))
    }

    private class Garb
    private class OtherSlot
    private class TabHost { class Slot }

    @Suppress("UNUSED_PARAMETER")
    private class SlotFactory {
        fun prepare(garb: Garb, count: Int) = Unit
        fun build(context: Context, slot: TabHost.Slot, index: Int) = slot
    }

    @Suppress("UNUSED_PARAMETER")
    private class OtherFactory {
        fun prepare(garb: Garb, count: Int) = Unit
        fun build(context: Context, slot: OtherSlot, index: Int) = slot
    }

    @Suppress("UNUSED_PARAMETER", "unused")
    private class Home {
        private val slots = SlotFactory()
        private val other = OtherFactory()
        fun update(garb: Garb, configurationChanged: Boolean) = Unit
        fun update(garb: Garb, animationDuration: Long) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class SecondSlotFactory {
        fun prepare(garb: Garb, count: Int) = Unit
        fun build(context: Context, slot: TabHost.Slot, index: Int) = slot
    }

    @Suppress("unused")
    private class AmbiguousHome {
        private val slots = SlotFactory()
        private val secondSlots = SecondSlotFactory()
    }
}
