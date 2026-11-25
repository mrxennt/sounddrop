package com.sounddrop.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A saved sound: the audio track pulled out of a shared video. */
@Entity(
    tableName = "sounds",
    indices = [Index("sourceUrl"), Index("fingerprint")]
)
data class Sound(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val author: String,
    val sourceUrl: String,
    val audioPath: String,
    val coverPath: String? = null,
    val durationMs: Long,
    val createdAt: Long,
    val tags: String = "",
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val fingerprint: String? = null,
    val caption: String = ""
) {
    /** Tags are stored comma separated; a tag can't contain a comma. */
    val tagList: List<String>
        get() = tags.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    val primaryTag: String? get() = tagList.firstOrNull()
}

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long
)

/** Projection for the playlist list screen. */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val soundCount: Int,
    val coverPath: String?
)

@Entity(
    tableName = "playlist_sounds",
    primaryKeys = ["playlistId", "soundId"],
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Sound::class,
            parentColumns = ["id"],
            childColumns = ["soundId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("soundId")]
)
data class PlaylistSound(
    val playlistId: Long,
    val soundId: Long,
    val addedAt: Long,
    val position: Int = 0
)
