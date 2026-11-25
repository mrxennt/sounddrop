package com.sounddrop.app.storage

import android.content.Context
import android.net.Uri
import com.sounddrop.app.data.Playlist
import com.sounddrop.app.data.PlaylistSound
import com.sounddrop.app.data.Sound
import com.sounddrop.app.data.SoundRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backs the whole library up as one zip: a JSON manifest plus the audio and
 * cover files. Restoring merges by source URL, so importing the same backup
 * twice doesn't duplicate anything.
 */
object BackupManager {

    data class Result(val sounds: Int, val playlists: Int)

    private const val MANIFEST = "library.json"

    suspend fun export(
        context: Context,
        destination: Uri,
        repository: SoundRepository
    ): Result = withContext(Dispatchers.IO) {
        val sounds = repository.allSounds()
        val playlists = repository.allPlaylists()
        val cross = repository.allCross()

        val manifest = JSONObject().apply {
            put("version", 2)
            put("exportedAt", System.currentTimeMillis())
            put("sounds", JSONArray().apply {
                sounds.forEach { sound ->
                    put(JSONObject().apply {
                        put("id", sound.id)
                        put("title", sound.title)
                        put("author", sound.author)
                        put("sourceUrl", sound.sourceUrl)
                        put("durationMs", sound.durationMs)
                        put("createdAt", sound.createdAt)
                        put("tags", sound.tags)
                        put("playCount", sound.playCount)
                        put("lastPlayedAt", sound.lastPlayedAt)
                        put("fingerprint", sound.fingerprint ?: JSONObject.NULL)
                        put("caption", sound.caption)
                        put("audio", sound.audioPath.takeIf { File(it).exists() }
                            ?.let { "audio/${sound.id}.${File(it).extension.ifBlank { "m4a" }}" }
                            ?: JSONObject.NULL)
                        put("cover", sound.coverPath?.takeIf { File(it).exists() }
                            ?.let { "cover/${sound.id}.${File(it).extension.ifBlank { "jpg" }}" }
                            ?: JSONObject.NULL)
                    })
                }
            })
            put("playlists", JSONArray().apply {
                playlists.forEach { playlist ->
                    put(JSONObject().apply {
                        put("id", playlist.id)
                        put("name", playlist.name)
                        put("createdAt", playlist.createdAt)
                    })
                }
            })
            put("links", JSONArray().apply {
                cross.forEach { entry ->
                    put(JSONObject().apply {
                        put("playlistId", entry.playlistId)
                        put("soundId", entry.soundId)
                        put("addedAt", entry.addedAt)
                        put("position", entry.position)
                    })
                }
            })
        }

        val stream = context.contentResolver.openOutputStream(destination)
            ?: error("Couldn't open the backup file")
        ZipOutputStream(stream.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest.toString().toByteArray())
            zip.closeEntry()

            sounds.forEach { sound ->
                addFile(zip, "audio/${sound.id}.${File(sound.audioPath).extension.ifBlank { "m4a" }}", sound.audioPath)
                sound.coverPath?.let { path ->
                    addFile(zip, "cover/${sound.id}.${File(path).extension.ifBlank { "jpg" }}", path)
                }
            }
        }

        Result(sounds.size, playlists.size)
    }

    private fun addFile(zip: ZipOutputStream, entryName: String, path: String) {
        val file = File(path)
        if (!file.exists()) return
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    suspend fun restore(
        context: Context,
        source: Uri,
        repository: SoundRepository
    ): Result = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(source)
                ?: error("Couldn't open that backup")
            ZipInputStream(input.buffered()).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val target = File(staging, entry.name)
                    if (entry.isDirectory || !target.canonicalPath.startsWith(staging.canonicalPath)) {
                        entry = zip.nextEntry
                        continue
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { output -> zip.copyTo(output) }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            val manifestFile = File(staging, MANIFEST)
            if (!manifestFile.exists()) error("That zip isn't a SoundDrop backup")
            val manifest = JSONObject(manifestFile.readText())

            val soundsDir = File(context.filesDir, "sounds").apply { mkdirs() }
            val coversDir = File(context.filesDir, "covers").apply { mkdirs() }

            val existing = repository.allSounds()
            val bySource = existing.associateBy { it.sourceUrl }.toMutableMap()
            val idMap = mutableMapOf<Long, Long>()
            var addedSounds = 0

            val soundArray = manifest.optJSONArray("sounds") ?: JSONArray()
            for (i in 0 until soundArray.length()) {
                val entry = soundArray.optJSONObject(i) ?: continue
                val oldId = entry.optLong("id")
                val sourceUrl = entry.optString("sourceUrl")

                val alreadySaved = bySource[sourceUrl]
                if (alreadySaved != null) {
                    idMap[oldId] = alreadySaved.id
                    continue
                }

                val audioEntry = entry.optString("audio").takeIf { it.isNotBlank() && it != "null" }
                val stagedAudio = audioEntry?.let { File(staging, it) }
                if (stagedAudio == null || !stagedAudio.exists()) continue

                val extension = stagedAudio.extension.ifBlank { "m4a" }
                val audioTarget = File(soundsDir, "${UUID.randomUUID()}.$extension")
                stagedAudio.copyTo(audioTarget, overwrite = true)

                val coverEntry = entry.optString("cover").takeIf { it.isNotBlank() && it != "null" }
                val stagedCover = coverEntry?.let { File(staging, it) }?.takeIf { it.exists() }
                val coverTarget = stagedCover?.let { cover ->
                    File(coversDir, "${UUID.randomUUID()}.${cover.extension.ifBlank { "jpg" }}")
                        .also { cover.copyTo(it, overwrite = true) }
                }

                val newId = repository.addSound(
                    Sound(
                        title = entry.optString("title").ifBlank { "Restored sound" },
                        author = entry.optString("author"),
                        sourceUrl = sourceUrl.ifBlank { "restored:${UUID.randomUUID()}" },
                        audioPath = audioTarget.absolutePath,
                        coverPath = coverTarget?.absolutePath,
                        durationMs = entry.optLong("durationMs"),
                        createdAt = entry.optLong("createdAt", System.currentTimeMillis()),
                        tags = entry.optString("tags"),
                        playCount = entry.optInt("playCount"),
                        lastPlayedAt = entry.optLong("lastPlayedAt"),
                        fingerprint = entry.optString("fingerprint").takeIf {
                            it.isNotBlank() && it != "null"
                        },
                        caption = entry.optString("caption")
                    )
                )
                idMap[oldId] = newId
                addedSounds++
            }

            val playlistArray = manifest.optJSONArray("playlists") ?: JSONArray()
            val existingPlaylists = repository.allPlaylists().associateBy { it.name.lowercase() }
                .toMutableMap()
            val playlistMap = mutableMapOf<Long, Long>()

            for (i in 0 until playlistArray.length()) {
                val entry = playlistArray.optJSONObject(i) ?: continue
                val oldId = entry.optLong("id")
                val name = entry.optString("name").ifBlank { "Restored playlist" }
                val match = existingPlaylists[name.lowercase()]
                val newId = match?.id ?: repository.createPlaylist(name).also { created ->
                    existingPlaylists[name.lowercase()] = Playlist(created, name, 0L)
                }
                playlistMap[oldId] = newId
            }

            val linkArray = manifest.optJSONArray("links") ?: JSONArray()
            val links = (0 until linkArray.length())
                .mapNotNull { index -> linkArray.optJSONObject(index) }
                .sortedBy { it.optInt("position") }

            var addedLinks = 0
            for (link in links) {
                val playlistId = playlistMap[link.optLong("playlistId")] ?: continue
                val soundId = idMap[link.optLong("soundId")] ?: continue
                repository.restoreCross(
                    listOf(PlaylistSound(playlistId, soundId, link.optLong("addedAt"), link.optInt("position")))
                )
                addedLinks++
            }

            Result(addedSounds, playlistMap.size)
        } finally {
            staging.deleteRecursively()
        }
    }
}
