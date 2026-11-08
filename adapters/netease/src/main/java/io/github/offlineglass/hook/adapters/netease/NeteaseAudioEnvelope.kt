package io.github.offlineglass.hook.adapters.netease

import com.lladlam.melox.playback.MeloXAudioReactiveSample
import kotlin.math.sqrt

/** Small streaming envelope, not a BPM/downbeat detector. */
internal class NeteaseAudioEnvelope {
    private var energy = 0f
    private var average = 0f

    fun accept(wave: ByteArray, fft: ByteArray?): MeloXAudioReactiveSample {
        if (wave.isEmpty()) return MeloXAudioReactiveSample.Idle
        var square = 0f
        for (byte in wave) {
            val value = ((byte.toInt() and 255) - 128) / 128f
            square += value * value
        }
        val level = (sqrt(square / wave.size) * 2.2f).coerceIn(0f, 1f)
        average += (level - average) * .08f
        energy += (level - energy) * if (level > energy) .72f else .28f
        val onset = ((level - average * 1.12f) * 3f).coerceIn(0f, 1f)
        var bass = 0f
        if (fft != null && fft.size >= 4) {
            // FFT has signed real/imaginary pairs; skip DC and Nyquist.
            val end = minOf(18, fft.size)
            for (i in 2 until end) bass += fft[i].toFloat() * fft[i]
            bass = (sqrt(bass / (end - 2)) / 48f).coerceIn(0f, 1f)
        }
        return MeloXAudioReactiveSample(energy, onset, bass, true, hasAnalysis = true)
    }
}
