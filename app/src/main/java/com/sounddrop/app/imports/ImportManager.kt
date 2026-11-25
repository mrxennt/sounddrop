package com.sounddrop.app.imports

import android.content.Context
import com.sounddrop.app.audio.AudioExtractor
import com.sounddrop.app.audio.AudioFingerprint
import com.sounddrop.app.audio.FingerprintMath
import com.sounddrop.app.audio.WaveformStore
import com.sounddrop.app.data.Sound
import com.sounddrop.app.data.SoundRepository
import com.sounddrop.app.net.ImportException
import com.sounddrop.app.net.MediaResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import kotlin.math.abs

/**
 * Runs the share -> resolve -> download -> extract -> save pipeline and exposes
 * progress rows for the library screen.
 *
 * While anything is running the job is hosted in [ImportService], which keeps
 * the process alive as a data-sync foreground service so the import survives the
 * user switching back to TikTok.
 */
class ImportManager(
    private val context: Context,
    private val repository: SoundRepository,
    private val resolver: MediaResolver,
    private val scope: CoroutineScope
) {

    enum class Stage { RESOLVING, DOWNLOADING, EXTRACTING, SAVING, DONE, DUPLICATE, FAILED }

    data class Job(
        val id: Long,
        val text: String,
        val stage: Stage,
        val progress: Float = 0f,
        val title: String? = null,
        val message: String? = null,
        val source: String? = null
    ) {
        val isRunning: Boolean
            get() = stage != Stage.DONE && stage != Stage.DUPLICATE && stage != Stage.FAILED
    }

    private val _jobs = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> = _jobs.asStateFlow()

    private var nextId = 0L

    /** Accepts one or many links in the shared text (share sheet and multi-share). */
    fun submit(sharedText: String) {
        if (sharedText.isBlank()) return
        val links = resolver.extractUrls(sharedText)
        if (links.isEmpty()) {
            enqueue(sharedText, sharedText)
        } else {
            links.forEach { enqueue(it, sharedText) }
        }
    }

    fun dismiss(id: Long) {
        _jobs.update { jobs -> jobs.filterNot { it.id == id } }
    }

    fun retry(id: Long) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        dismiss(id)
        enqueue(job.text, job.text)
    }

    private fun enqueue(text: String, original: String) {
        val id = ++nextId
        val job = Job(id = id, text = text, stage = Stage.RESOLVING, source = original)
        _jobs.update { listOf(job) + it }
        ImportService.start(context)
        scope.launch { run(job, text) }
    }

    private suspend fun run(job: Job, label: String) {
        val cacheVideo = File(context.cacheDir, "tt_${job.id}.mp4")
        val cacheMedia = File(context.cacheDir, "tt_${job.id}.media")
        var savedAudio: File? = null
        var savedCover: File? = null

        try {
            val track = resolver.resolve(job.text)
            val displayTitle = track.title.ifBlank { "Saved sound" }
            update(job.id) {
                it.copy(stage = Stage.DOWNLOADING, progress = 0f, title = displayTitle)
            }

            val soundsDir = File(context.filesDir, "sounds").apply { mkdirs() }
            val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
            val base = UUID.randomUUID().toString()

            var durationMs = 0L
            var audioFile: File? = null

            if (!track.hasMedia) {
                throw ImportException("No playable audio or video was found for that post.")
            }

            // The resolver tries every URL the source offered, so a single
            // refused host (TikTok answers 403 to its own signed URLs) no
            // longer fails the import.
            val media = resolver.downloadMedia(track, cacheMedia) { fraction ->
                update(job.id) { it.copy(progress = fraction * 0.7f) }
            }

            if (media.audioOnly) {
                // The source gave us the sound itself, so there is nothing to extract.
                val extension = media.url.substringAfterLast('.', "mp3")
                    .substringBefore('?')
                    .take(4)
                    .ifBlank { "mp3" }
                val output = File(soundsDir, "$base.$extension")
                media.file.copyTo(output, overwrite = true)
                durationMs = track.durationMs
                audioFile = output
            } else {
                update(job.id) { it.copy(stage = Stage.EXTRACTING, progress = 0.75f) }

                val output = File(soundsDir, "$base.m4a")
                val result = try {
                    AudioExtractor.extractAudio(media.file, output)
                } catch (t: Throwable) {
                    output.delete()
                    throw t
                }
                durationMs = result.durationMs
                audioFile = output
            }

            val audio = audioFile ?: throw ImportException("Nothing was saved for that post")
            savedAudio = audio

            if (track.coverUrl != null) {
                val cover = File(coversDir, "$base.jpg")
                val downloaded = runCatching {
                    resolver.downloadSmall(track.coverUrl, cover, 4L * 1024 * 1024)
                    cover
                }.getOrNull()
                if (downloaded != null && downloaded.exists() && downloaded.length() > 0) {
                    savedCover = downloaded
                } else {
                    downloaded?.delete()
                }
            }

            update(job.id) { it.copy(stage = Stage.SAVING, progress = 0.9f) }

            // Dedupe 1: the exact same post was imported before.
            repository.findBySource(track.canonicalUrl)?.let { existing ->
                savedAudio?.delete()
                savedCover?.delete()
                update(job.id) {
                    it.copy(
                        stage = Stage.DUPLICATE,
                        progress = 1f,
                        message = "Already saved as \"${existing.title}\""
                    )
                }
                autoDismiss(job.id)
                return
            }

            // Dedupe 2: the same sound shared from a different video.
            val fingerprint = runCatching { AudioFingerprint.compute(audio, durationMs) }.getOrNull()
            if (fingerprint != null) {
                val match = repository.withFingerprints().firstOrNull { candidate ->
                    FingerprintMath.isMatch(candidate.fingerprint, fingerprint) &&
                        (durationMs <= 0L || candidate.durationMs <= 0L ||
                            abs(candidate.durationMs - durationMs) < 2500L)
                }
                if (match != null) {
                    savedAudio?.delete()
                    savedCover?.delete()
                    update(job.id) {
                        it.copy(
                            stage = Stage.DUPLICATE,
                            progress = 1f,
                            message = "Same sound as \"${match.title}\""
                        )
                    }
                    autoDismiss(job.id)
                    return
                }
            }

            val newId = repository.addSound(
                Sound(
                    title = displayTitle,
                    author = track.author,
                    sourceUrl = track.canonicalUrl,
                    audioPath = audio.absolutePath,
                    coverPath = savedCover?.absolutePath,
                    durationMs = durationMs,
                    createdAt = System.currentTimeMillis(),
                    tags = "",
                    playCount = 0,
                    lastPlayedAt = 0L,
                    fingerprint = fingerprint,
                    caption = track.caption
                )
            )

            update(job.id) { it.copy(stage = Stage.DONE, progress = 1f, message = "Saved to your library") }

            // Warm the waveform cache so the player draws instantly.
            runCatching { WaveformStore.build(context, newId, audio.absolutePath, durationMs) }

            autoDismiss(job.id)
        } catch (t: Throwable) {
            savedAudio?.delete()
            savedCover?.delete()
            update(job.id) {
                it.copy(
                    stage = Stage.FAILED,
                    progress = 0f,
                    message = t.message ?: "Import failed. Check your connection and try again.",
                    title = it.title ?: label
                )
            }
        } finally {
            cacheVideo.delete()
            cacheMedia.delete()
        }
    }

    private suspend fun autoDismiss(id: Long) {
        delay(5000)
        dismiss(id)
    }

    private fun update(id: Long, block: (Job) -> Job) {
        _jobs.update { jobs -> jobs.map { if (it.id == id) block(it) else it } }
    }
}
