package io.github.offlineglass.hook.adapters.netease

import org.junit.Assert.*
import org.junit.Test

class NeteaseAudioEnvelopeTest {
    @Test fun unsignedSilenceProducesNoEnergyOrOnset() {
        val sample = NeteaseAudioEnvelope().accept(ByteArray(512) { 128.toByte() }, ByteArray(512))
        assertEquals(0f, sample.energy, .0001f)
        assertEquals(0f, sample.beat, .0001f)
        assertEquals(0f, sample.downbeat, .0001f)
        assertTrue(sample.hasAnalysis)
    }

    @Test fun louderSamplesRaiseEnergyAndTransientThenDecayDuringSilence() {
        val envelope = NeteaseAudioEnvelope()
        val quiet = envelope.accept(ByteArray(512) { if (it % 2 == 0) 130.toByte() else 126 }, null)
        val loud = envelope.accept(ByteArray(512) { if (it % 2 == 0) 192.toByte() else 64 }, null)
        assertTrue(loud.energy > quiet.energy)
        assertTrue(loud.beat > quiet.beat)
        var silence = loud
        repeat(30) { silence = envelope.accept(ByteArray(512) { 128.toByte() }, null) }
        assertTrue(silence.energy < .001f)
        assertEquals(0f, silence.beat, .0001f)
    }

    @Test fun bassUsesSignedComplexBinsAndExcludesDcNyquist() {
        val wave = ByteArray(512) { 128.toByte() }
        val dc = ByteArray(512).also { it[0] = 127; it[1] = 127 }
        assertEquals(0f, NeteaseAudioEnvelope().accept(wave, dc).downbeat, .0001f)
        val bass = ByteArray(512).also { it[2] = -90; it[3] = 90 }
        assertTrue(NeteaseAudioEnvelope().accept(wave, bass).downbeat > .5f)
    }
}
