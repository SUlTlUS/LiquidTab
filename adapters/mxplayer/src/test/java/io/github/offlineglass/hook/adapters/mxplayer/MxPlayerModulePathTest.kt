package io.github.offlineglass.hook.adapters.mxplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MxPlayerModulePathTest {
    @Test fun startupPathDoesNotRequirePackageManagerVisibility() {
        assertEquals("/data/app/module/base.apk", mxPlayerModulePath("/data/app/module/base.apk", emptyList()))
    }

    @Test fun apkResourceUrlWorksWhenStartupPathIsUnavailable() {
        assertEquals("/data/app/module/base.apk", mxPlayerModulePath(null,
            listOf("jar:file:/data/app/module/base.apk!/META-INF/melox-tabbar/provenance.json")))
    }

    @Test fun resourceUrlDecodesSpacesAndPreservesLiteralPlus() {
        assertEquals("/data/app/module + id/base.apk", mxPlayerModulePath(null,
            listOf("jar:file:/data/app/module%20+%20id/base.apk!/META-INF/melox-tabbar/provenance.json")))
    }

    @Test fun unrelatedOrMalformedUrlsAreSkippedBeforeAValidApk() {
        assertEquals("/data/app/module/base.apk", mxPlayerModulePath(null, listOf(
            "jar:file:/data/app/not-an-apk.jar!/entry", "jar:file:/broken.apk", "invalid",
            "jar:file:/data/app/module/base.apk!/META-INF/melox-tabbar/provenance.json")))
    }

    @Test fun remoteAndNonFileSourcesNeverSelectAnApk() {
        assertNull(mxPlayerModulePath("https://host/module.apk", listOf(
            "jar:https://host/module.apk!/entry", "jar:file://host/path/module.apk!/entry",
            "content://module/base.apk")))
    }
}
