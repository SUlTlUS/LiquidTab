package io.github.offlineglass.hook.adapters.bilibili

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliCoverUrlsTest {
    private val poster = "https://i0.hdslb.com/bfs/garb/029cbb29e1b66c9f9140e21bb6d69be814d2cc50.jpg"

    @Test fun legacyHttpAndProtocolRelativeAddressesBecomeHttps() {
        assertEquals(poster, BilibiliCoverUrls.normalize(
            "http://i0.hdslb.com/bfs/garb/029cbb29e1b66c9f9140e21bb6d69be814d2cc50.jpg"))
        assertEquals(poster, BilibiliCoverUrls.normalize(
            "//i0.hdslb.com/bfs/garb/029cbb29e1b66c9f9140e21bb6d69be814d2cc50.jpg"))
    }

    @Test fun pathOnlyAddressesResolveAgainstTheCdnOrTheRedirectBase() {
        assertEquals(poster, BilibiliCoverUrls.normalize(
            "/bfs/garb/029cbb29e1b66c9f9140e21bb6d69be814d2cc50.jpg"))
        assertEquals(poster, BilibiliCoverUrls.normalize(
            "bfs/garb/029cbb29e1b66c9f9140e21bb6d69be814d2cc50.jpg"))
        assertEquals("https://i0.hdslb.com/bfs/garb/other.jpg",
            BilibiliCoverUrls.normalize("other.jpg", poster))
    }

    @Test fun existingResizeOperatorIsReplacedBeforeBuildingCandidates() {
        val candidates = BilibiliCoverUrls.candidates("$poster@1125w_1620h_1c.jpg")
        assertEquals(2, candidates.size)
        assertTrue(candidates[0].endsWith("@360w_240h_1c.webp"))
        assertEquals(poster, candidates[1])
        assertFalse(candidates[0].contains("1125w"))
    }

    @Test fun thumbnailIsRequestedBeforeTheMultiMegabytePoster() {
        val candidates = BilibiliCoverUrls.candidates(poster)
        assertEquals("$poster@360w_240h_1c.webp", candidates[0])
        assertEquals(poster, candidates[1])
    }

    @Test fun allowlistStillBlocksUntrustedHostsAndPorts() {
        assertTrue(BilibiliCoverUrls.allowed(URL(poster)))
        assertTrue(BilibiliCoverUrls.allowed(URL("https://a.b.biliimg.com/x.png")))
        assertTrue(BilibiliCoverUrls.allowed(URL("https://upos-sz-mirrorali.bilivideo.com/x.png")))
        assertFalse(BilibiliCoverUrls.allowed(URL("https://hdslb.com.evil.example/x.png")))
        assertFalse(BilibiliCoverUrls.allowed(URL("https://i0.hdslb.com:8443/x.png")))
        assertFalse(BilibiliCoverUrls.allowed(URL("https://user@i0.hdslb.com/x.png")))
        assertFalse(BilibiliCoverUrls.allowed(URL("http://i0.hdslb.com/x.png")))
        assertEquals("i0.hdslb.com", BilibiliCoverUrls.checked(poster).host)
    }

    @Test fun cacheKeyIsStableAndTiedToTheAddress() {
        assertEquals(BilibiliCoverUrls.cacheKey(poster), BilibiliCoverUrls.cacheKey(poster))
        assertNotEquals(BilibiliCoverUrls.cacheKey(poster), BilibiliCoverUrls.cacheKey("$poster@1.webp"))
        assertEquals(32, BilibiliCoverUrls.cacheKey(poster).length)
    }
}
