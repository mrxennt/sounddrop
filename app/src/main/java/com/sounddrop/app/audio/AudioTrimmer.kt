package com.sounddrop.app.audio

import java.io.File
import java.io.RandomAccessFile

/**
 * Cuts a section out of a saved sound and writes it as 16-bit PCM WAV, with an
 * optional linear fade-out over the tail. WAV is used because it needs no
 * encoder: the phone decodes any of our sources, and ringtone/notification
 * pickers accept WAV.
 */
object AudioTrimmer {

    data class Result(val file: File, val durationMs: Long)

    /** @param fadeMs length of the fade-out applied to the end of the cut. */
    fun trim(
        source: File,
        destination: File,
        startMs: Long,
        endMs: Long,
        fadeMs: Long
    ): Result {
        require(source.exists() && source.length() > 0) { "The saved file is missing" }
        val from = startMs.coerceAtLeast(0L)
        val to = endMs.coerceAtLeast(from + 200L)
        val fade = fadeMs.coerceIn(0L, (to - from))

        val chunks = ArrayList<ShortArray>()
        var channels = 2
        var sampleRate = 44100

        PcmDecoder.decode(source, startMs = from, endMs = to) { samples, format ->
            if (chunks.isEmpty()) {
                channels = format.channels.coerceAtLeast(1)
                sampleRate = format.sampleRate.coerceAtLeast(8000)
            }
            chunks += samples.copyOf()
            true
        }

        if (chunks.isEmpty()) throw IllegalStateException("Nothing to save in that range")

        val total = chunks.sumOf { it.size }
        val frames = total / channels
        val fadeFrames = if (fade <= 0) 0 else ((fade * sampleRate / 1000L).toInt()).coerceAtMost(frames)

        destination.parentFile?.mkdirs()
        if (destination.exists()) destination.delete()

        RandomAccessFile(destination, "rw").use { file ->
            file.setLength(0)
            file.write(ByteArray(HEADER_SIZE))
            var dataBytes = 0L
            var written = 0
            for (chunk in chunks) {
                val adjusted = ShortArray(chunk.size)
                var i = 0
                while (i < chunk.size) {
                    val frameIndex = written / channels
                    var gain = 1.0
                    if (fadeFrames > 0 && frameIndex >= frames - fadeFrames) {
                        gain = ((frames - frameIndex).toDouble() / fadeFrames).coerceIn(0.0, 1.0)
                    }
                    adjusted[i] = (chunk[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
                    i++
                }
                val bytes = ByteArray(adjusted.size * 2)
                var offset = 0
                for (sample in adjusted) {
                    bytes[offset++] = (sample.toInt() and 0xFF).toByte()
                    bytes[offset++] = ((sample.toInt() shr 8) and 0xFF).toByte()
                }
                file.write(bytes)
                dataBytes += bytes.size
                written += chunk.size
            }
            file.seek(0)
            file.write(wavHeader(sampleRate, channels, dataBytes.toInt()))
        }

        val durationMs = frames * 1000L / sampleRate
        return Result(destination, durationMs)
    }

    private fun wavHeader(sampleRate: Int, channels: Int, dataBytes: Int): ByteArray {
        val header = ByteArray(HEADER_SIZE)
        val byteRate = sampleRate * channels * 2
        fun putAscii(offset: Int, value: String) {
            value.forEachIndexed { index, c -> header[offset + index] = c.code.toByte() }
        }
        fun putInt(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
            header[offset + 2] = ((value shr 16) and 0xFF).toByte()
            header[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        fun putShort(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
        }
        putAscii(0, "RIFF")
        putInt(4, 36 + dataBytes)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, channels)
        putInt(24, sampleRate)
        putInt(28, byteRate)
        putShort(32, channels * 2)
        putShort(34, 16)
        putAscii(36, "data")
        putInt(40, dataBytes)
        return header
    }

    private const val HEADER_SIZE = 44
}
