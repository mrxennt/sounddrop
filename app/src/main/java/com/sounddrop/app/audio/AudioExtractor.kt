package com.sounddrop.app.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

class UnsupportedAudioException(val mime: String) :
    Exception("This video uses an audio format the phone can't save ($mime)")

/**
 * Copies the audio track out of a downloaded MP4 into a standalone .m4a.
 * No re-encoding: samples are passed straight from MediaExtractor to MediaMuxer,
 * so the sound keeps the original quality and extraction is fast.
 */
object AudioExtractor {

    data class Result(val durationMs: Long)

    fun extractAudio(input: File, output: File): Result {
        require(input.exists() && input.length() > 0) { "Source video is missing" }
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            extractor.setDataSource(input.absolutePath)

            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = candidate
                    break
                }
            }

            val audioFormat = format
            if (trackIndex < 0 || audioFormat == null) {
                throw IllegalStateException("That video has no audio track")
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val muxable = mime.contains("aac", true) || mime.contains("mp4a", true) || mime.contains("amr", true)
            if (!muxable) throw UnsupportedAudioException(mime)

            extractor.selectTrack(trackIndex)

            val containerDuration =
                if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    audioFormat.getLong(MediaFormat.KEY_DURATION)
                } else 0L

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else {
                256 * 1024
            }
            val buffer = ByteBuffer.allocateDirect(bufferSize.coerceAtLeast(64 * 1024))
            val info = MediaCodec.BufferInfo()

            var lastSampleUs = 0L
            var samples = 0

            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outTrack, buffer, info)
                lastSampleUs = extractor.sampleTime
                samples++
                if (!extractor.advance()) break
            }

            if (samples == 0) throw IllegalStateException("That video had no audio data")

            val durationUs = if (containerDuration > 0) containerDuration else lastSampleUs
            muxer.stop()
            muxer.release()
            muxer = null

            if (output.length() == 0L) throw IllegalStateException("The saved sound came out empty")
            return Result(durationMs = durationUs / 1000L)
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
