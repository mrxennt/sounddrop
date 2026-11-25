package com.sounddrop.app.audio

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.sounddrop.app.data.Sound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Holds the app's single ExoPlayer, the queue it is playing and the playback
 * options (shuffle, repeat, speed, sleep timer). [PlaybackService] attaches a
 * MediaSession to the same player, which is what gives the app a media
 * notification, lock-screen controls and Bluetooth/headset buttons.
 */
class PlayerController(private val context: Context) {

    data class State(
        val queue: List<Sound> = emptyList(),
        val index: Int = -1,
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val shuffle: Boolean = false,
        val repeatMode: Int = Player.REPEAT_MODE_OFF,
        val speed: Float = 1f,
        val sleepRemainingMs: Long? = null
    ) {
        val current: Sound? get() = queue.getOrNull(index)
        val hasNext: Boolean get() = index in 0 until queue.lastIndex
        val hasPrevious: Boolean get() = index > 0 || repeatMode == Player.REPEAT_MODE_ALL
        val repeatAll: Boolean get() = repeatMode == Player.REPEAT_MODE_ALL
        val repeatOne: Boolean get() = repeatMode == Player.REPEAT_MODE_ONE
    }

    private val exo = ExoPlayer.Builder(context.applicationContext).build()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var ticker: Job? = null
    private var sleepJob: Job? = null

    /** Called with the media id (the sound id) whenever a new track starts. */
    var onTrackStarted: ((Long) -> Unit)? = null

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = sync()

            override fun onPlaybackStateChanged(playbackState: Int) = sync()

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _state.update { it.copy(index = exo.currentMediaItemIndex.coerceAtLeast(0)) }
                sync()
                mediaItem?.mediaId?.toLongOrNull()?.let { id -> onTrackStarted?.invoke(id) }
            }
        })
    }

    /** The raw player, shared with the media session service. */
    val exoPlayer: ExoPlayer get() = exo

    fun play(sounds: List<Sound>, startIndex: Int) {
        if (sounds.isEmpty()) return
        val start = startIndex.coerceIn(0, sounds.lastIndex)

        val items = sounds.map { sound ->
            MediaItem.Builder()
                .setMediaId(sound.id.toString())
                .setUri(Uri.fromFile(File(sound.audioPath)))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(sound.title)
                        .setArtist(sound.author.ifBlank { "TikTok" })
                        .setArtworkUri(sound.coverPath?.let { Uri.fromFile(File(it)) })
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        }

        exo.setMediaItems(items, start, 0L)
        exo.prepare()
        exo.playWhenReady = true

        _state.update {
            it.copy(
                queue = sounds,
                index = start,
                isPlaying = true,
                positionMs = 0L,
                durationMs = sounds[start].durationMs
            )
        }
        ensureService()
        startTicker()
    }

    fun toggle() {
        if (_state.value.queue.isEmpty()) return
        when {
            exo.isPlaying -> exo.pause()
            exo.playbackState == Player.STATE_ENDED -> {
                exo.seekTo(0, 0L)
                exo.play()
            }
            else -> {
                ensureService()
                exo.play()
            }
        }
    }

    fun next() {
        if (exo.hasNextMediaItem()) exo.seekToNextMediaItem()
        else if (state.value.repeatAll && _state.value.queue.isNotEmpty()) exo.seekToDefaultPosition(0)
    }

    fun previous() {
        if (exo.hasPreviousMediaItem()) exo.seekToPreviousMediaItem()
        else if (state.value.repeatAll && _state.value.queue.isNotEmpty()) {
            exo.seekToDefaultPosition(_state.value.queue.lastIndex)
        }
    }

    fun jumpTo(index: Int) {
        if (index in _state.value.queue.indices) exo.seekTo(index, 0L)
    }

    fun seekTo(positionMs: Long) {
        if (_state.value.queue.isEmpty()) return
        exo.seekTo(positionMs.coerceAtLeast(0L))
        sync()
    }

    fun toggleShuffle() {
        exo.shuffleModeEnabled = !exo.shuffleModeEnabled
        sync()
    }

    fun cycleRepeat() {
        exo.repeatMode = when (exo.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        sync()
    }

    fun setSpeed(speed: Float) {
        exo.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
        _state.update { it.copy(speed = speed.coerceIn(0.5f, 2f)) }
    }

    /** Starts a sleep timer; playback pauses when it runs out. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepRemainingMs = null) }
            return
        }
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        _state.update { it.copy(sleepRemainingMs = minutes * 60_000L) }
        sleepJob = scope.launch {
            while (isActive) {
                val left = endAt - System.currentTimeMillis()
                if (left <= 0L) {
                    sleepJob = null
                    _state.update { it.copy(sleepRemainingMs = null) }
                    if (exo.isPlaying) exo.pause()
                    break
                }
                _state.update { it.copy(sleepRemainingMs = left) }
                delay(1000L)
            }
        }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _state.update { it.copy(sleepRemainingMs = null) }
    }

    fun stop() {
        exo.stop()
        exo.clearMediaItems()
        cancelSleepTimer()
        _state.value = State(shuffle = _state.value.shuffle, repeatMode = _state.value.repeatMode)
        ticker?.cancel()
        ticker = null
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    /** Called when a sound is deleted so the player never holds a dead file. */
    fun stopIfPlaying(soundId: Long) {
        if (_state.value.current?.id == soundId) stop()
    }

    fun release() {
        ticker?.cancel()
        sleepJob?.cancel()
        exo.release()
    }

    private fun ensureService() {
        // Started from the foreground (the user pressed play), so a plain
        // startService is allowed and the session service promotes itself.
        runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
    }

    private fun sync() {
        val duration = exo.duration
        _state.update { state ->
            state.copy(
                isPlaying = exo.isPlaying,
                positionMs = exo.currentPosition.coerceAtLeast(0L),
                durationMs = if (duration != C.TIME_UNSET && duration > 0) duration else state.durationMs,
                shuffle = exo.shuffleModeEnabled,
                repeatMode = exo.repeatMode,
                speed = exo.playbackParameters.speed
            )
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                if (exo.isPlaying) sync()
                delay(400L)
            }
        }
    }
}
