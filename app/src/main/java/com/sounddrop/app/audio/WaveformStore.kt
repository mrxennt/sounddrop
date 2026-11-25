package com.sounddrop.app.audio

import android.content.Context
import java.io.File

/**
 * Caches a small amplitude contour per sound so the player can draw a waveform
 * without decoding the file again on every recomposition.
 */
object WaveformStore {

    private const val BUCKETS = 200

    fun load(context: Context, soundId: Long): IntArray? {
        val file = cacheFile(context, soundId)
        if (!file.exists()) return null
        return runCatching {
            file.readText().trim()
                .takeIf { it.isNotEmpty() }
                ?.split(',')
                ?.mapNotNull { it.toIntOrNull() }
                ?.toIntArray()
                ?.takeIf { it.size >= 32 }
        }.getOrNull()
    }

    /** Decodes the file and caches its contour; returns null when it can't be read. */
    fun build(context: Context, soundId: Long, audioPath: String, durationMs: Long): IntArray? {
        val file = File(audioPath)
        if (!file.exists() || file.length() == 0L) return null

        return runCatching {
            val peaks = DoubleArray(BUCKETS)
            var frames = 0L
            var totalFrames = 0L
            var rate = 0

            PcmDecoder.decode(file) { samples, format ->
                if (rate == 0) {
                    rate = format.sampleRate.coerceAtLeast(1)
                    val usable = if (durationMs > 0) durationMs else 30_000L
                    totalFrames = (usable * rate / 1000L).coerceAtLeast(1L)
                }
                val channels = format.channels.coerceAtLeast(1)
                val frameCount = samples.size / channels
                var i = 0
                while (i < frameCount) {
                    val bucket = ((frames + i) * BUCKETS / totalFrames).toInt()
                        .coerceIn(0, BUCKETS - 1)
                    var peak = 0
                    for (channel in 0 until channels) {
                        val value = kotlin.math.abs(samples[i * channels + channel].toInt())
                        if (value > peak) peak = value
                    }
                    if (peak > peaks[bucket]) peaks[bucket] = peak.toDouble()
                    i++
                }
                frames += frameCount
                true
            }

            val loudest = peaks.maxOrNull()?.takeIf { it > 0.0 } ?: return@runCatching null
            // sqrt keeps quiet passages visible instead of a flat line.
            val contour = IntArray(BUCKETS) { index ->
                (kotlin.math.sqrt(peaks[index] / loudest) * 100.0).toInt().coerceIn(2, 100)
            }
            cacheFile(context, soundId).apply {
                parentFile?.mkdirs()
                writeText(contour.joinToString(","))
            }
            contour
        }.getOrNull()
    }

    fun invalidate(context: Context, soundId: Long) {
        runCatching { cacheFile(context, soundId).delete() }
    }

    private fun cacheFile(context: Context, soundId: Long): File =
        File(File(context.cacheDir, "waveforms").apply { mkdirs() }, "$soundId.txt")
}
