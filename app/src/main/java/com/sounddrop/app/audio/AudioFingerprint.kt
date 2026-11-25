package com.sounddrop.app.audio

import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.sqrt

/** Builds a loudness fingerprint so the same sound shared from two videos is caught. */
object AudioFingerprint {

    private const val WINDOW_MS = 25_000L

    fun compute(file: File, durationMs: Long): String? = runCatching {
        val sumSquares = DoubleArray(FingerprintMath.LEVELS)
        val counts = IntArray(FingerprintMath.LEVELS)
        var frames = 0L
        var totalFrames = 0L
        var rate = 0

        PcmDecoder.decode(file, endMs = WINDOW_MS) { samples, format ->
            if (rate == 0) {
                rate = format.sampleRate.coerceAtLeast(1)
                val usableMs = if (durationMs in 1..WINDOW_MS) durationMs else WINDOW_MS
                totalFrames = (usableMs * rate / 1000L).coerceAtLeast(1L)
            }
            val channels = format.channels.coerceAtLeast(1)
            val frameCount = samples.size / channels
            var i = 0
            while (i < frameCount) {
                val bucket = ((frames + i) * FingerprintMath.LEVELS / totalFrames)
                    .toInt()
                    .coerceIn(0, FingerprintMath.LEVELS - 1)
                var mixed = 0.0
                for (channel in 0 until channels) {
                    mixed += samples[i * channels + channel].toDouble()
                }
                mixed /= channels
                sumSquares[bucket] += mixed * mixed
                counts[bucket]++
                i++
            }
            frames += frameCount
            frames < totalFrames
        }

        val rms = DoubleArray(FingerprintMath.LEVELS) { index ->
            if (counts[index] == 0) 0.0 else sqrt(sumSquares[index] / counts[index])
        }
        if (rms.all { it <= 0.0 }) null
        else FingerprintMath.encode(FingerprintMath.levelOf(rms))
    }.getOrNull()
}

/** Reads the container duration without decoding; 0 when unknown. */
fun probeDurationMs(file: File): Long = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
    } finally {
        retriever.release()
    }
}.getOrDefault(0L)
