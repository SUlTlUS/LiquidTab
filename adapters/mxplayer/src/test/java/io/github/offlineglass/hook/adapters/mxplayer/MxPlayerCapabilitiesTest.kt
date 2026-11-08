package io.github.offlineglass.hook.adapters.mxplayer

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MxPlayerCapabilitiesTest {
    class NativeSkin {
        fun j() = true
        companion object { @JvmStatic fun b() = NativeSkin() }
    }
    class WrongSkinResult {
        fun j() = "dark"
        companion object { @JvmStatic fun b() = WrongSkinResult() }
    }
    class WrongFactory {
        fun j() = true
        companion object { @JvmStatic fun b(): Any = WrongFactory() }
    }
    open class NativePlayback { fun e7(): View? = null }
    class DerivedPlayback : NativePlayback()
    class UnrelatedGetter { fun e7(): String = "unrelated" }
    class StaticGetter { companion object { @JvmStatic fun e7(): View? = null } }

    @Test fun nativeSkinUsesTheSignatureWithoutReadingPackageVersions() {
        val (dark, factory) = MxPlayerCapabilities.theme(NativeSkin::class.java)!!
        assertEquals(true, dark.invoke(factory.invoke(null)))
    }

    @Test fun similarlyNamedUnrelatedMethodsAreRejected() {
        assertNull(MxPlayerCapabilities.theme(WrongSkinResult::class.java))
        assertNull(MxPlayerCapabilities.theme(WrongFactory::class.java))
    }

    @Test fun inheritedNativePlayGetterRemainsAvailable() {
        assertNotNull(MxPlayerCapabilities.playGetter(DerivedPlayback::class.java))
    }

    @Test fun aPlayGetterMustReturnAViewFromAnInstance() {
        assertNull(MxPlayerCapabilities.playGetter(UnrelatedGetter::class.java))
        assertNull(MxPlayerCapabilities.playGetter(StaticGetter::class.java))
    }
}
