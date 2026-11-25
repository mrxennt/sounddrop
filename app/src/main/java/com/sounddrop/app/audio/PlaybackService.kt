package com.sounddrop.app.audio

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.sounddrop.app.SoundDropApp

/**
 * Publishes the app's player as a MediaSession, which gives SoundDrop a media
 * notification, lock-screen and Bluetooth controls, and keeps playback alive
 * when the app is swiped away.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = (application as SoundDropApp).player.exoPlayer

        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        session = MediaSession.Builder(this, player)
            .apply { if (pending != null) setSessionActivity(pending) }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing in the background unless there is nothing queued.
        val player = session?.player
        if (player == null || !player.isPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        // The player itself belongs to the Application and is not released here.
        session?.release()
        session = null
        super.onDestroy()
    }
}
