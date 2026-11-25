package com.sounddrop.app.data

import kotlinx.coroutines.flow.Flow
import java.io.File

class SoundRepository(
    private val soundDao: SoundDao,
    private val playlistDao: PlaylistDao
) {

    val sounds: Flow<List<Sound>> = soundDao.observeSounds()
    val playlists: Flow<List<PlaylistSummary>> = playlistDao.observePlaylists()

    suspend fun addSound(sound: Sound): Long = soundDao.insert(sound)

    suspend fun findBySource(url: String): Sound? = soundDao.findBySource(url)

    suspend fun allSounds(): List<Sound> = soundDao.all()

    suspend fun allPlaylists(): List<Playlist> = playlistDao.all()

    suspend fun allCross(): List<PlaylistSound> = playlistDao.allCross()

    suspend fun soundsInPlaylist(playlistId: Long): List<Sound> =
        playlistDao.soundsInPlaylist(playlistId)

    suspend fun withFingerprints(): List<Sound> = soundDao.withFingerprints()

    suspend fun setTags(id: Long, tags: String) = soundDao.setTags(id, tags)

    suspend fun markPlayed(id: Long) = soundDao.markPlayed(id, System.currentTimeMillis())

    suspend fun setFingerprint(id: Long, fingerprint: String?) =
        soundDao.setFingerprint(id, fingerprint)

    suspend fun update(sound: Sound) = soundDao.update(sound)

    /** Removes the row and the files it owns on disk. */
    suspend fun deleteSound(sound: Sound) {
        soundDao.delete(sound)
        runCatching { File(sound.audioPath).delete() }
        sound.coverPath?.let { path -> runCatching { File(path).delete() } }
    }

    suspend fun createPlaylist(name: String): Long =
        playlistDao.insertPlaylist(Playlist(name = name.trim(), createdAt = System.currentTimeMillis()))

    suspend fun renamePlaylist(id: Long, name: String) = playlistDao.renamePlaylist(id, name.trim())

    suspend fun deletePlaylist(id: Long) = playlistDao.deletePlaylist(id)

    suspend fun addToPlaylist(playlistId: Long, soundId: Long) {
        val next = playlistDao.maxPosition(playlistId) + 1
        playlistDao.addSound(
            PlaylistSound(
                playlistId = playlistId,
                soundId = soundId,
                addedAt = System.currentTimeMillis(),
                position = next
            )
        )
    }

    suspend fun removeFromPlaylist(playlistId: Long, soundId: Long) {
        playlistDao.removeSound(playlistId, soundId)
        compact(playlistId)
    }

    /** Moves a sound one slot up (-1) or down (+1) inside a playlist. */
    suspend fun moveInPlaylist(playlistId: Long, soundId: Long, delta: Int) {
        val entries = playlistDao.crossFor(playlistId)
        val index = entries.indexOfFirst { it.soundId == soundId }
        if (index < 0) return
        val target = index + delta
        if (target !in entries.indices) return
        val swapped = entries.toMutableList()
        val moving = swapped.removeAt(index)
        swapped.add(target, moving)
        swapped.forEachIndexed { position, entry ->
            playlistDao.setPosition(playlistId, entry.soundId, position)
        }
    }

    private suspend fun compact(playlistId: Long) {
        playlistDao.crossFor(playlistId).forEachIndexed { position, entry ->
            playlistDao.setPosition(playlistId, entry.soundId, position)
        }
    }

    fun playlistSounds(playlistId: Long): Flow<List<Sound>> =
        playlistDao.observeSoundsInPlaylist(playlistId)

    // ------------------------------------------------------------------ restore

    /** Inserts sounds that came from a backup, keeping their metadata. */
    suspend fun restoreSounds(sounds: List<Sound>): List<Long> = soundDao.insertAll(sounds)

    suspend fun restorePlaylists(playlists: List<Playlist>): List<Long> =
        playlistDao.insertPlaylists(playlists)

    suspend fun restoreCross(entries: List<PlaylistSound>) = playlistDao.addSounds(entries)
}
