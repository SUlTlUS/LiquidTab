package io.github.offlineglass.hook.adapters.netease

import android.media.audiofx.Visualizer
import android.os.SystemClock
import com.lladlam.melox.playback.MeloXAudioReactiveSample
import de.robv.android.xposed.XposedBridge
import kotlin.math.abs
import kotlin.math.sin

/** Main-thread session capture. Never attach to session 0 (the device mix). */
internal class NeteaseAudioReactive {
    private var mediaId: String? = null
    private var playing = false
    private var visible = false
    private var session = 0
    private var position = 0L
    private var publishedAt = 0L
    private var retryAt = 0L
    private var visualizer: Visualizer? = null
    private var envelope = NeteaseAudioEnvelope()
    private var wave = ByteArray(0)
    private var fft = ByteArray(0)
    private var loggedFailure = false

    fun publish(id: String?, isPlaying: Boolean, positionMs: Long, sessionId: Int) {
        if (mediaId != id || session != sessionId) {
            release()
            envelope = NeteaseAudioEnvelope()
            retryAt = 0L
        }
        mediaId = id
        playing = isPlaying
        position = positionMs
        publishedAt = SystemClock.uptimeMillis()
        session = sessionId
        if (!playing) release()
    }

    fun setVisible(value: Boolean) {
        visible = value
        if (!value) release()
    }

    fun stop() {
        visible = false
        playing = false
        release()
    }

    fun sample(expectedId: String?): MeloXAudioReactiveSample {
        if (!visible || !playing || expectedId == null || expectedId != mediaId) return MeloXAudioReactiveSample.Idle
        val now = SystemClock.uptimeMillis()
        if (session > 0 && visualizer == null && now >= retryAt) {
            var created: Visualizer? = null
            try {
                created = Visualizer(session)
                val range = Visualizer.getCaptureSizeRange()
                val size = 512.coerceIn(range[0], range[1])
                check(created.setCaptureSize(size) == Visualizer.SUCCESS)
                check(created.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) == Visualizer.SUCCESS)
                check(created.setEnabled(true) == Visualizer.SUCCESS)
                wave = ByteArray(size)
                fft = ByteArray(size)
                visualizer = created
                XposedBridge.log("[LiquidTab][MeloX] audio capture attached session=$session")
            } catch (failure: RuntimeException) {
                runCatching { created?.release() }
                captureFailed(now, failure)
            }
        }
        visualizer?.let { capture ->
            try {
                check(capture.getWaveForm(wave) == Visualizer.SUCCESS)
                val spectrum = if (capture.getFft(fft) == Visualizer.SUCCESS) fft else null
                return envelope.accept(wave, spectrum)
            } catch (failure: RuntimeException) {
                release()
                captureFailed(now, failure)
            }
        }
        // Original MeloX playback-clock fallback. Explicitly not real analysis.
        // Keeps the transplanted animation alive when Android denies capture.
        val phase = (position + (now - publishedAt).coerceAtLeast(0L)) / 1000f
        return MeloXAudioReactiveSample(
            .34f + .16f * abs(sin(phase * 5.3f)),
            (sin(phase * 8.1f) + 1f) * .5f,
            (sin(phase * 2.7f) + 1f) * .5f,
            true, hasAnalysis = false,
        )
    }

    private fun captureFailed(now: Long, failure: RuntimeException) {
        retryAt = now + 10_000L
        if (!loggedFailure) {
            loggedFailure = true
            XposedBridge.log("[LiquidTab][MeloX] session capture unavailable; playback-clock fallback: $failure")
        }
    }

    private fun release() {
        runCatching { visualizer?.release() }
        visualizer = null
    }
}
