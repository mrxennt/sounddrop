package com.sounddrop.app

import android.app.Application
import android.content.Context
import com.sounddrop.app.audio.PlayerController
import com.sounddrop.app.data.AppDatabase
import com.sounddrop.app.data.SoundRepository
import com.sounddrop.app.imports.ImportManager
import com.sounddrop.app.net.MediaResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class SoundDropApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var repository: SoundRepository
        private set
    lateinit var imports: ImportManager
        private set
    lateinit var player: PlayerController
        private set
    lateinit var resolver: MediaResolver
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.create(this)
        repository = SoundRepository(database.soundDao(), database.playlistDao())

        val client = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        resolver = MediaResolver(client)
        imports = ImportManager(this, repository, resolver, appScope)
        player = PlayerController(this)
        player.onTrackStarted = { soundId ->
            appScope.launch { repository.markPlayed(soundId) }
        }
    }

    companion object {
        fun from(context: Context): SoundDropApp = context.applicationContext as SoundDropApp
    }
}
