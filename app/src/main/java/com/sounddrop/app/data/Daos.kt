package com.sounddrop.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SoundDao {

    @Query("SELECT * FROM sounds ORDER BY createdAt DESC")
    fun observeSounds(): Flow<List<Sound>>

    @Query("SELECT * FROM sounds ORDER BY createdAt DESC")
    suspend fun all(): List<Sound>

    @Query("SELECT * FROM sounds WHERE sourceUrl = :url LIMIT 1")
    suspend fun findBySource(url: String): Sound?

    @Query("SELECT * FROM sounds WHERE fingerprint IS NOT NULL")
    suspend fun withFingerprints(): List<Sound>

    @Insert
    suspend fun insert(sound: Sound): Long

    @Insert
    suspend fun insertAll(sounds: List<Sound>): List<Long>

    @Update
    suspend fun update(sound: Sound)

    @Query("UPDATE sounds SET tags = :tags WHERE id = :id")
    suspend fun setTags(id: Long, tags: String)

    @Query("UPDATE sounds SET playCount = playCount + 1, lastPlayedAt = :at WHERE id = :id")
    suspend fun markPlayed(id: Long, at: Long)

    @Query("UPDATE sounds SET fingerprint = :fingerprint WHERE id = :id")
    suspend fun setFingerprint(id: Long, fingerprint: String?)

    @Delete
    suspend fun delete(sound: Sound)
}

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT p.id AS id,
               p.name AS name,
               p.createdAt AS createdAt,
               (SELECT COUNT(*) FROM playlist_sounds ps WHERE ps.playlistId = p.id) AS soundCount,
               (SELECT s.coverPath
                  FROM playlist_sounds ps
                  JOIN sounds s ON s.id = ps.soundId
                 WHERE ps.playlistId = p.id AND s.coverPath IS NOT NULL
                 ORDER BY ps.position ASC, ps.addedAt ASC LIMIT 1) AS coverPath
          FROM playlists p
         ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun all(): List<Playlist>

    @Insert
    suspend fun insertPlaylist(playlist: Playlist): Long

    @Insert
    suspend fun insertPlaylists(playlists: List<Playlist>): List<Long>

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSound(cross: PlaylistSound)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSounds(cross: List<PlaylistSound>)

    @Query("DELETE FROM playlist_sounds WHERE playlistId = :playlistId AND soundId = :soundId")
    suspend fun removeSound(playlistId: Long, soundId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_sounds WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query(
        """
        SELECT s.* FROM sounds s
          JOIN playlist_sounds ps ON s.id = ps.soundId
         WHERE ps.playlistId = :playlistId
         ORDER BY ps.position ASC, ps.addedAt ASC
        """
    )
    fun observeSoundsInPlaylist(playlistId: Long): Flow<List<Sound>>

    @Query(
        """
        SELECT s.* FROM sounds s
          JOIN playlist_sounds ps ON s.id = ps.soundId
         WHERE ps.playlistId = :playlistId
         ORDER BY ps.position ASC, ps.addedAt ASC
        """
    )
    suspend fun soundsInPlaylist(playlistId: Long): List<Sound>

    @Query("SELECT * FROM playlist_sounds WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    suspend fun crossFor(playlistId: Long): List<PlaylistSound>

    @Query("SELECT * FROM playlist_sounds ORDER BY playlistId ASC, position ASC, addedAt ASC")
    suspend fun allCross(): List<PlaylistSound>

    @Query("UPDATE playlist_sounds SET position = :position WHERE playlistId = :playlistId AND soundId = :soundId")
    suspend fun setPosition(playlistId: Long, soundId: Long, position: Int)
}
