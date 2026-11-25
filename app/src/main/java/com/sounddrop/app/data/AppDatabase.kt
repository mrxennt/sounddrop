package com.sounddrop.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Sound::class, Playlist::class, PlaylistSound::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun soundDao(): SoundDao
    abstract fun playlistDao(): PlaylistDao

    companion object {

        /**
         * Adds tags, play counts, fingerprints, captions and playlist ordering.
         *
         * The tables are rebuilt rather than ALTERed so the resulting schema is
         * byte-for-byte what Room generates from the entities: a leftover
         * `DEFAULT` clause from ALTER TABLE would fail Room's schema validation
         * on the next launch.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Park the joins in a temp table so the sounds table can be rebuilt
                // without dangling foreign keys.
                db.execSQL(
                    "CREATE TEMP TABLE ps_backup AS " +
                        "SELECT playlistId, soundId, addedAt FROM playlist_sounds"
                )
                db.execSQL("DROP TABLE playlist_sounds")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sounds_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        author TEXT NOT NULL,
                        sourceUrl TEXT NOT NULL,
                        audioPath TEXT NOT NULL,
                        coverPath TEXT,
                        durationMs INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        tags TEXT NOT NULL,
                        playCount INTEGER NOT NULL,
                        lastPlayedAt INTEGER NOT NULL,
                        fingerprint TEXT,
                        caption TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO sounds_new (id, title, author, sourceUrl, audioPath, coverPath,
                                            durationMs, createdAt, tags, playCount,
                                            lastPlayedAt, fingerprint, caption)
                    SELECT id, title, author, sourceUrl, audioPath, coverPath,
                           durationMs, createdAt, '', 0, 0, NULL, ''
                      FROM sounds
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE sounds")
                db.execSQL("ALTER TABLE sounds_new RENAME TO sounds")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sounds_sourceUrl ON sounds(sourceUrl)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_sounds_fingerprint ON sounds(fingerprint)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS playlist_sounds (
                        playlistId INTEGER NOT NULL,
                        soundId INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL,
                        position INTEGER NOT NULL,
                        PRIMARY KEY(playlistId, soundId),
                        FOREIGN KEY(playlistId) REFERENCES playlists(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(soundId) REFERENCES sounds(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO playlist_sounds (playlistId, soundId, addedAt, position)
                    SELECT playlistId, soundId, addedAt,
                           (SELECT COUNT(*) FROM ps_backup p2
                             WHERE p2.playlistId = ps_backup.playlistId
                               AND p2.addedAt < ps_backup.addedAt)
                      FROM ps_backup
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE ps_backup")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_playlist_sounds_soundId " +
                        "ON playlist_sounds(soundId)"
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun create(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "sounddrop.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
                .also { instance = it }
        }
    }
}
