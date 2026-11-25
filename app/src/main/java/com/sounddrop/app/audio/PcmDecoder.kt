package com.sounddrop.app.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

data class PcmFormat(val sampleRate: Int, val channels: Int) {
    val bytesPerFrame: Int get() = channels * 2
}

/**
 * Decodes any audio file the phone can play into 16-bit PCM.
 *
 * Used for the waveform, the ringtone trimmer and the audio fingerprint. The
 * callback receives interleaved samples; returning false stops the decode early.
 */
object PcmDecoder {

    fun decode(
        file: File,
        startMs: Long = 0L,
        endMs: Long = Long.MAX_VALUE,
        onSamples: (ShortArray, PcmFormat) -> Boolean
    ): PcmFormat {
        require(file.exists() && file.length() > 0) { "The audio file is missing" }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var format = PcmFormat(44100, 2)

        try {
            extractor.setDataSource(file.absolutePath)

            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = candidate
                    break
                }
            }
            val inputFormat = trackFormat
                ?: throw IllegalStateException("That file has no audio track")
            if (trackIndex < 0) throw IllegalStateException("That file has no audio track")
            extractor.selectTrack(trackIndex)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            format = PcmFormat(
                intOf(inputFormat, MediaFormat.KEY_SAMPLE_RATE, 44100),
                intOf(inputFormat, MediaFormat.KEY_CHANNEL_COUNT, 2)
            )

            val startUs = (startMs * 1000L).coerceAtLeast(0L)
            val endUs = if (endMs <= 0L || endMs == Long.MAX_VALUE) Long.MAX_VALUE else endMs * 1000L
            val info = MediaCodec.BufferInfo()

            var inputDone = false
            var outputDone = false
            var keepGoing = true

            while (!outputDone && keepGoing) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(10_000L)
                    if (index >= 0) {
                        val buffer = decoder.getInputBuffer(index)
                        val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        format = PcmFormat(
                            intOf(out, MediaFormat.KEY_SAMPLE_RATE, format.sampleRate),
                            intOf(out, MediaFormat.KEY_CHANNEL_COUNT, format.channels)
                        )
                    }

                    outIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outIndex)
                        val timestamp = info.presentationTimeUs
                        if (buffer != null && info.size > 0 && timestamp >= startUs) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val shorts = ShortArray(info.size / 2)
                            buffer.asShortBuffer().get(shorts)
                            keepGoing = onSamples(shorts, format)
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                        if (timestamp > endUs) keepGoing = false
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
        return format
    }

    private fun intOf(format: MediaFormat, key: String, fallback: Int): Int =
        if (format.containsKey(key)) {
            runCatching { format.getInteger(key) }.getOrDefault(fallback)
        } else {
            fallback
        }
}
