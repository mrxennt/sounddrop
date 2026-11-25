package com.sounddrop.app.storage

import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.sounddrop.app.audio.AudioTrimmer
import com.sounddrop.app.data.Sound
import java.io.File

/** Where an exported file should land. */
enum class ExportTarget(val relativePath: String, val label: String) {
    MUSIC("${Environment.DIRECTORY_MUSIC}/SoundDrop", "Music"),
    RINGTONE(Environment.DIRECTORY_RINGTONES, "Ringtones"),
    NOTIFICATION(Environment.DIRECTORY_NOTIFICATIONS, "Notifications"),
    ALARM(Environment.DIRECTORY_ALARMS, "Alarms")
}

data class ExportedSound(val relativePath: String, val uri: Uri)

/** Writes saved sounds into the phone's public collections. */
object Exporter {

    /** @return the visible path of the exported file, e.g. Music/SoundDrop/name.m4a */
    fun export(context: Context, sound: Sound): String = exportTo(context, sound, ExportTarget.MUSIC).relativePath

    fun exportTo(context: Context, sound: Sound, target: ExportTarget): ExportedSound {
        val source = File(sound.audioPath)
        require(source.exists()) { "The saved file is missing" }

        val extension = source.extension.ifBlank { "m4a" }.lowercase()
        val mime = mimeFor(extension)
        val fileName = "${safeName(sound.title)}-${sound.id}.$extension"
        return copyToMediaStore(context, source, fileName, mime, target)
    }

    /**
     * Cuts [startMs]..[endMs] out of the sound, fades the tail and writes the
     * result as WAV — the format every ringtone/notification picker accepts.
     */
    fun exportTrimmed(
        context: Context,
        sound: Sound,
        startMs: Long,
        endMs: Long,
        fadeMs: Long,
        target: ExportTarget
    ): ExportedSound {
        val temp = File(context.cacheDir, "trim-${System.currentTimeMillis()}.wav")
        return try {
            val result = AudioTrimmer.trim(File(sound.audioPath), temp, startMs, endMs, fadeMs)
            val suffix = target.name.lowercase().take(3)
            val fileName = "${safeName(sound.title)}-${sound.id}-$suffix.wav"
            copyToMediaStore(context, result.file, fileName, "audio/x-wav", target)
        } finally {
            temp.delete()
        }
    }

    /** Sets the exported clip as the default ringtone, notification or alarm. */
    fun setAsDefault(context: Context, uri: Uri, type: Int): Boolean {
        if (!Settings.System.canWrite(context)) return false
        return runCatching {
            RingtoneManager.setActualDefaultRingtoneUri(context, type, uri)
            true
        }.getOrDefault(false)
    }

    fun writeSettingsIntent(context: Context): android.content.Intent =
        android.content.Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).setData(
            Uri.parse("package:${context.packageName}")
        )

    private fun copyToMediaStore(
        context: Context,
        source: File,
        fileName: String,
        mime: String,
        target: ExportTarget
    ): ExportedSound {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, target.relativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
            ?: error("The phone wouldn't create a file in ${target.relativePath}")

        try {
            val stream = resolver.openOutputStream(uri) ?: error("Couldn't open the new file")
            stream.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            }
            val done = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }

        return ExportedSound("${target.relativePath}/$fileName", uri)
    }

    private fun mimeFor(extension: String) = when (extension) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/x-wav"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "audio/mp4"
    }

    private fun safeName(title: String): String {
        val cleaned = title.replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return cleaned.take(60).ifBlank { "sound" }
    }
}
