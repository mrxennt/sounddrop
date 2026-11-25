package com.sounddrop.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class ImportException(message: String) : Exception(message)

/** A failed HTTP call, kept as IOException so the retry policy treats it as transient. */
class ImportHttpException(val code: Int, message: String) : IOException(message)

/** One URL that may hold a post's media; [audioOnly] media is saved as-is. */
data class MediaCandidate(val url: String, val audioOnly: Boolean, val label: String)

/** Where a finished download ended up, and what it holds. */
data class MediaDownload(val file: File, val url: String, val audioOnly: Boolean, val label: String)

/** Everything needed to save one sound. */
data class Track(
    val videoUrl: String?,
    val audioUrl: String?,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val durationMs: Long,
    val canonicalUrl: String,
    val caption: String = "",
    val authorId: String = "",
    val source: String = "tiktok",
    val candidates: List<MediaCandidate> = emptyList()
) {
    val hasMedia: Boolean get() = videoUrl != null || audioUrl != null

    /** Primary media first, then every alternate, with repeats removed. */
    fun orderedCandidates(): List<MediaCandidate> {
        val all = buildList {
            videoUrl?.let { add(MediaCandidate(it, audioOnly = false, label = "video")) }
            audioUrl?.let { add(MediaCandidate(it, audioOnly = true, label = "audio")) }
            addAll(candidates)
        }
        return all.filter { it.url.startsWith("http") }.distinctBy { it.url }
    }
}

/** One way of turning a link into a [Track]. */
interface ResolveStrategy {
    val name: String
    fun supports(url: String): Boolean
    suspend fun resolve(url: String): Track
}

/**
 * Turns a shared link into playable media.
 *
 * Strategies are tried in order and each one is retried on transient network
 * failures with exponential backoff. Every attempt (name, duration, outcome) is
 * recorded in [attempts], which the UI surfaces on failed imports so a broken
 * source is visible instead of silent.
 */
class MediaResolver(
    private val client: OkHttpClient,
    strategies: List<ResolveStrategy> = defaultStrategies(client)
) {

    data class Attempt(
        val strategy: String,
        val ok: Boolean,
        val elapsedMs: Long,
        val error: String? = null
    )

    private val strategies = strategies

    /** Header set used for one download attempt. */
    private data class HeaderProfile(val name: String, val userAgent: String, val referer: String?)

    /** Asked for fresh media URLs when the page's own ones get refused. */
    private val mirror: TikwmStrategy =
        strategies.filterIsInstance<TikwmStrategy>().firstOrNull() ?: TikwmStrategy(client)

    private val _attempts = MutableStateFlow<List<Attempt>>(emptyList())
    val attempts: StateFlow<List<Attempt>> = _attempts.asStateFlow()

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    fun extractUrl(text: String): String? = extractUrls(text).firstOrNull()

    fun extractUrls(text: String): List<String> =
        urlRegex.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ']', '}', '>', '"', '\'') }
            .filter { it.startsWith("http") }
            .distinct()
            .toList()

    suspend fun resolve(sharedText: String): Track {
        val links = extractUrls(sharedText)
        if (links.isEmpty()) {
            throw ImportException(
                "That share didn't include a link. Copy a video link and try again."
            )
        }
        var last: Throwable? = null
        for (link in links) {
            try {
                return resolveUrl(link)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: ImportException("Couldn't read that link.")
    }

    suspend fun resolveUrl(url: String): Track = withContext(Dispatchers.IO) {
        val applicable = strategies.filter { it.supports(url) }
        if (applicable.isEmpty()) {
            throw ImportException("SoundDrop doesn't know how to read that kind of link yet.")
        }

        val log = mutableListOf<Attempt>()
        for (strategy in applicable) {
            val started = System.currentTimeMillis()
            val attempt = runCatching {
                val track = withRetry {
                    withTimeout(STRATEGY_TIMEOUT_MS) { strategy.resolve(url) }
                }
                if (!track.hasMedia) throw ImportException("That post had no playable audio.")
                track
            }
            val elapsed = System.currentTimeMillis() - started
            attempt.onSuccess { track ->
                log += Attempt(strategy.name, ok = true, elapsedMs = elapsed)
                publish(log)
                return@withContext track
            }
            attempt.onFailure { error ->
                log += Attempt(
                    strategy.name,
                    ok = false,
                    elapsedMs = elapsed,
                    error = error.message ?: error.javaClass.simpleName
                )
            }
        }
        publish(log)

        val tried = log.joinToString(", ") { it.strategy }
        throw ImportException(
            "Couldn't read that video (tried $tried). It may be private, region-locked, " +
                "or not a video post."
        )
    }

    private fun publish(log: List<Attempt>) {
        _attempts.value = (log + _attempts.value).take(20)
    }

    /** Retries only transient failures; a 404 or a parse miss fails straight away. */
    private suspend fun <T> withRetry(block: suspend () -> T): T {
        var last: Throwable? = null
        for (attempt in 0 until MAX_RETRIES) {
            try {
                return block()
            } catch (t: Throwable) {
                last = t
                val transient = t is IOException && (t !is ImportHttpException || t.code >= 500)
                if (!transient || attempt == MAX_RETRIES - 1) throw t
                delay(BACKOFF_MS * (1L shl attempt))
            }
        }
        throw last ?: ImportException("Lookup failed")
    }

    // ---------------------------------------------------------------- downloads

    /**
     * Downloads whatever holds the sound for [track], trying every URL the
     * source offered before giving up.
     *
     * TikTok hands the page an already-signed media URL, and that URL answers
     * 403 to anything but the exact session that asked for it. When every
     * candidate is refused, the mirror is asked for a fresh URL and the
     * download is retried instead of failing the whole import.
     */
    suspend fun downloadMedia(
        track: Track,
        dest: File,
        onProgress: (Float) -> Unit = {}
    ): MediaDownload = withContext(Dispatchers.IO) {
        val failures = mutableListOf<String>()

        attemptDownloads(track.orderedCandidates(), dest, onProgress, failures)
            ?.let { return@withContext it }

        if (MediaResolver.isTikTok(track.canonicalUrl)) {
            val fresh = runCatching { mirror.mediaOnly(track.canonicalUrl) }.getOrNull().orEmpty()
            attemptDownloads(fresh, dest, onProgress, failures)?.let { return@withContext it }
        }

        dest.delete()
        val refused = failures.any { it == "403" }
        throw ImportException(
            if (refused) {
                "TikTok refused the media download (403) on every mirror. Open the post once " +
                    "in TikTok, then share it again."
            } else {
                "Couldn't download that media (${failures.distinct().take(3).joinToString(", ")})."
            }
        )
    }

    private fun attemptDownloads(
        candidates: List<MediaCandidate>,
        dest: File,
        onProgress: (Float) -> Unit,
        failures: MutableList<String>
    ): MediaDownload? {
        for (candidate in candidates) {
            for (profile in HEADER_PROFILES) {
                try {
                    downloadTo(candidate.url, dest, profile, onProgress)
                    return MediaDownload(dest, candidate.url, candidate.audioOnly, candidate.label)
                } catch (t: Throwable) {
                    dest.delete()
                    val code = (t as? ImportHttpException)?.code
                    failures += code?.toString() ?: (t.message ?: t.javaClass.simpleName)
                    // A refusal is about the URL, not the headers: move on to the next one.
                    if (code != null && code in URL_REFUSED_CODES) break
                }
            }
        }
        return null
    }

    fun download(url: String, dest: File, onProgress: (Float) -> Unit = {}) {
        downloadTo(url, dest, HEADER_PROFILES.first(), onProgress)
    }

    private fun downloadTo(url: String, dest: File, profile: HeaderProfile, onProgress: (Float) -> Unit) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", profile.userAgent)
            .header("Accept", "*/*")
            .header("Accept-Language", "en-US,en;q=0.9")
        profile.referer?.let { builder.header("Referer", it) }

        dest.parentFile?.mkdirs()
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw ImportHttpException(response.code, "Download failed (${response.code})")
            val body = response.body ?: throw ImportException("Empty download")
            val total = body.contentLength()

            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (dest.length() == 0L) throw ImportException("The download was empty")
    }

    /** Used for cover art, where a hard size cap keeps memory use predictable. */
    fun downloadSmall(url: String, dest: File, maxBytes: Long) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", "https://www.tiktok.com/")

        dest.parentFile?.mkdirs()
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw ImportHttpException(response.code, "Cover download failed (${response.code})")
            val body = response.body ?: throw ImportException("Empty cover download")
            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (total < maxBytes) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val allowed = minOf(read.toLong(), maxBytes - total).toInt()
                        output.write(buffer, 0, allowed)
                        total += allowed
                        if (allowed < read) break
                    }
                }
            }
        }
    }

    companion object {

        private const val MAX_RETRIES = 3
        private const val BACKOFF_MS = 600L
        private const val STRATEGY_TIMEOUT_MS = 45_000L

        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"

        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"

        private const val TIKTOK_REFERER = "https://www.tiktok.com/"

        /** Tried in order when a host answers with something other than the file. */
        private val HEADER_PROFILES = listOf(
            HeaderProfile("app", MOBILE_UA, TIKTOK_REFERER),
            HeaderProfile("plain", MOBILE_UA, null),
            HeaderProfile("desktop", DESKTOP_UA, TIKTOK_REFERER)
        )

        /** Codes that mean "this URL is not for you", where another URL may still work. */
        private val URL_REFUSED_CODES = setOf(401, 403, 404, 410, 429)

        fun defaultStrategies(client: OkHttpClient): List<ResolveStrategy> = listOf(
            DirectMediaStrategy(client),
            TikTokPageStrategy(client),
            TikwmStrategy(client),
            OpenGraphStrategy(client)
        )

        fun hostOf(url: String): String =
            runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")

        fun isTikTok(url: String): Boolean {
            val host = hostOf(url)
            return host.endsWith("tiktok.com")
        }

        fun httpGet(client: OkHttpClient, url: String, referer: String = "https://www.tiktok.com/"): String {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", referer)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ImportHttpException(response.code, "Server answered ${response.code}")
                }
                return response.body?.string().orEmpty()
            }
        }

        fun clean(value: String): String =
            value.replace(Regex("\\s+"), " ").trim().take(200)

        fun normalizeUrl(value: String?): String? {
            if (value.isNullOrBlank()) return null
            val cleaned = value
                .replace("&amp;", "&")
                .replace("\\u002F", "/")
                .replace("\\/", "/")
                .trim()
            return cleaned.takeIf { it.startsWith("http") }
        }
    }
}

private const val MOBILE_UA = MediaResolver.MOBILE_UA

// ---------------------------------------------------------------------- TikTok

/** Reads TikTok's own server-rendered page payload. */
class TikTokPageStrategy(private val client: OkHttpClient) : ResolveStrategy {

    override val name = "tiktok-page"

    override fun supports(url: String) = MediaResolver.isTikTok(url)

    override suspend fun resolve(url: String): Track = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Referer", "https://www.tiktok.com/")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ImportHttpException(response.code, "TikTok answered ${response.code}")
            }
            val canonicalUrl = response.request.url.toString()
            val html = response.body?.string().orEmpty()
            val item = parseItemStruct(html) ?: throw ImportException("No video data on that page")

            val video = item.optJSONObject("video")
            val music = item.optJSONObject("music")
            val author = item.optJSONObject("author")
            val stats = item.optJSONObject("stats")

            val videoUrl = firstNonBlank(
                video?.optString("playAddr"),
                video?.optString("downloadAddr"),
                video?.optJSONArray("bitrateInfo")?.let { bitrateUrl(it) }
            )
            val audioUrl = music?.optString("playUrl")
            val coverUrl = firstNonBlank(
                video?.optString("cover"),
                video?.optString("originCover"),
                video?.optString("dynamicCover"),
                music?.optString("coverLarge"),
                music?.optString("coverMedium")
            )
            val caption = item.optString("desc")
            val musicTitle = music?.optString("title").orEmpty()
            val title = caption.ifBlank { musicTitle }
            val authorName = firstNonBlank(
                author?.optString("nickname"),
                author?.optString("uniqueId"),
                "tiktok"
            ).orEmpty()

            val videoCandidates = listOfNotNull(
                video?.optString("playAddr")?.takeIf { it.startsWith("http") },
                video?.optString("downloadAddr")?.takeIf { it.startsWith("http") },
                video?.optJSONArray("bitrateInfo")?.let { bitrateUrl(it) }
            ).map { MediaResolver.normalizeUrl(it).orEmpty() }.filter { it.isNotEmpty() }.distinct()

            Track(
                videoUrl = MediaResolver.normalizeUrl(videoUrl),
                audioUrl = MediaResolver.normalizeUrl(audioUrl),
                title = MediaResolver.clean(title).ifBlank { "TikTok sound" },
                author = MediaResolver.clean(authorName),
                authorId = author?.optString("uniqueId").orEmpty(),
                caption = MediaResolver.clean(caption),
                coverUrl = MediaResolver.normalizeUrl(coverUrl),
                durationMs = (video?.optLong("duration") ?: 0L) * 1000L,
                canonicalUrl = canonicalUrl,
                source = "tiktok",
                candidates = videoCandidates.map {
                    MediaCandidate(it, audioOnly = false, label = "page-video")
                } + listOfNotNull(
                    MediaResolver.normalizeUrl(audioUrl)?.let {
                        MediaCandidate(it, audioOnly = true, label = "page-audio")
                    }
                )
                // stats is read so a future "saves/likes" sort has the data available.
            ).also { stats?.optLong("playCount") }
        }
    }

    private fun parseItemStruct(html: String): JSONObject? {
        val marker = html.indexOf("__UNIVERSAL_DATA_FOR_REHYDRATION__")
        if (marker < 0) return null
        val open = html.indexOf('>', marker)
        if (open < 0) return null
        val start = open + 1
        val end = html.indexOf("</script>", start)
        if (end < 0) return null
        val raw = html.substring(start, end)

        val root: JSONObject = try {
            JSONObject(raw)
        } catch (t: Throwable) {
            try {
                JSONObject(raw.replace("&quot;", "\""))
            } catch (t2: Throwable) {
                return null
            }
        }

        val scope: JSONObject = root.optJSONObject("__DEFAULT_SCOPE__") ?: return null
        val candidates = listOf("webapp.video-detail", "webapp.reflow.video.detail")
        for (key in candidates) {
            val detail = scope.optJSONObject(key) ?: continue
            val itemInfo = detail.optJSONObject("itemInfo") ?: continue
            val itemStruct = itemInfo.optJSONObject("itemStruct")
            if (itemStruct != null) return itemStruct
        }
        return null
    }

    private fun bitrateUrl(bitrates: JSONArray): String? {
        for (i in 0 until bitrates.length()) {
            val entry = bitrates.optJSONObject(i) ?: continue
            val playAddr = entry.optJSONObject("PlayAddr") ?: entry.optJSONObject("playAddr") ?: continue
            val urls = playAddr.optJSONArray("UrlList") ?: playAddr.optJSONArray("urlList") ?: continue
            for (j in 0 until urls.length()) {
                val candidate = urls.optString(j)
                if (candidate.isNotBlank()) return candidate
            }
        }
        return null
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }
}

/** Third-party resolution endpoint, used when TikTok changes its page markup. */
class TikwmStrategy(private val client: OkHttpClient) : ResolveStrategy {

    override val name = "tikwm"

    override fun supports(url: String) = MediaResolver.isTikTok(url)

    override suspend fun resolve(url: String): Track = withContext(Dispatchers.IO) {
        val data = fetchData(url)
        val musicInfo = data.optJSONObject("music_info")
        val author = data.optJSONObject("author")
        Track(
            videoUrl = data.optString("play").takeIf { it.startsWith("http") },
            audioUrl = musicInfo?.optString("play")?.takeIf { it.startsWith("http") },
            title = MediaResolver.clean(data.optString("title")).ifBlank { "TikTok sound" },
            author = MediaResolver.clean(author?.optString("unique_id").orEmpty()),
            authorId = author?.optString("unique_id").orEmpty(),
            caption = MediaResolver.clean(data.optString("title")),
            coverUrl = data.optString("cover").takeIf { it.startsWith("http") },
            durationMs = data.optLong("duration") * 1000L,
            canonicalUrl = url,
            source = "tiktok",
            candidates = candidatesFrom(data)
        )
    }

    /**
     * Fresh, plainly downloadable media URLs for a post, with no metadata.
     * Used when TikTok refuses the URLs its own page handed out.
     */
    suspend fun mediaOnly(url: String): List<MediaCandidate> = withContext(Dispatchers.IO) {
        candidatesFrom(fetchData(url))
    }

    private fun fetchData(url: String): JSONObject {
        val encoded = URLEncoder.encode(url, StandardCharsets.UTF_8.name())
        val body = MediaResolver.httpGet(client, "https://tikwm.com/api/?url=$encoded&hd=1")
        return JSONObject(body).optJSONObject("data") ?: throw ImportException("No video data")
    }

    private fun candidatesFrom(data: JSONObject): List<MediaCandidate> {
        val video = listOf("play", "hdplay", "wmplay").mapNotNull { key ->
            data.optString(key).takeIf { it.startsWith("http") }
                ?.let { MediaCandidate(it, audioOnly = false, label = "mirror-$key") }
        }
        val audio = data.optJSONObject("music_info")?.optString("play")
            ?.takeIf { it.startsWith("http") }
            ?.let { MediaCandidate(it, audioOnly = true, label = "mirror-audio") }
        return (video + listOfNotNull(audio)).distinctBy { it.url }
    }
}

// ------------------------------------------------------------------ other sources

/**
 * Any post that advertises its media through OpenGraph tags. This covers a lot
 * of sites that publish a direct mp4/mp3 in `og:video` / `og:audio`.
 */
class OpenGraphStrategy(private val client: OkHttpClient) : ResolveStrategy {

    override val name = "opengraph"

    override fun supports(url: String) = url.startsWith("http")

    override suspend fun resolve(url: String): Track = withContext(Dispatchers.IO) {
        val html = MediaResolver.httpGet(client, url, referer = url)
        val tags = parseTags(html)

        val video = tags["og:video:secure_url"] ?: tags["og:video:url"] ?: tags["og:video"]
        val audio = tags["og:audio:secure_url"] ?: tags["og:audio:url"] ?: tags["og:audio"]
        if (video == null && audio == null) throw ImportException("No media on that page")

        val title = tags["og:title"]
            ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)
        Track(
            videoUrl = MediaResolver.normalizeUrl(video),
            audioUrl = MediaResolver.normalizeUrl(audio),
            title = MediaResolver.clean(title.orEmpty()).ifBlank { "Saved sound" },
            author = MediaResolver.clean(
                tags["og:site_name"] ?: MediaResolver.hostOf(url).removePrefix("www.")
            ),
            coverUrl = MediaResolver.normalizeUrl(tags["og:image"] ?: tags["og:image:url"]),
            durationMs = parseDuration(tags["music:duration"] ?: tags["video:duration"]),
            canonicalUrl = url,
            caption = MediaResolver.clean(tags["og:description"].orEmpty()),
            source = MediaResolver.hostOf(url).removePrefix("www.").ifBlank { "web" }
        )
    }

    private fun parseTags(html: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val propertyFirst = Regex(
            """<meta[^>]+(?:property|name)=["'](og:[a-z:_]+|music:duration|video:duration)["'][^>]*content=["']([^"']*)["']""",
            RegexOption.IGNORE_CASE
        )
        val contentFirst = Regex(
            """<meta[^>]+content=["']([^"']*)["'][^>]*(?:property|name)=["'](og:[a-z:_]+|music:duration|video:duration)["']""",
            RegexOption.IGNORE_CASE
        )
        for (match in propertyFirst.findAll(html)) {
            result[match.groupValues[1].lowercase()] = unescape(match.groupValues[2])
        }
        for (match in contentFirst.findAll(html)) {
            result.putIfAbsent(match.groupValues[2].lowercase(), unescape(match.groupValues[1]))
        }
        return result
    }

    private fun unescape(value: String) = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun parseDuration(value: String?): Long {
        val seconds = value?.toLongOrNull() ?: return 0L
        return seconds * 1000L
    }
}

/** A link that already points at a media file, e.g. an exported TikTok sound. */
class DirectMediaStrategy(private val client: OkHttpClient) : ResolveStrategy {

    override val name = "direct-media"

    override fun supports(url: String): Boolean {
        val path = runCatching { java.net.URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return AUDIO_EXTENSIONS.any { path.endsWith(it) } || VIDEO_EXTENSIONS.any { path.endsWith(it) }
    }

    override suspend fun resolve(url: String): Track = withContext(Dispatchers.IO) {
        val path = runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("")
        val file = path.substringAfterLast('/').ifBlank { "sound" }
        val isAudio = AUDIO_EXTENSIONS.any { path.lowercase().endsWith(it) }
        Track(
            videoUrl = if (isAudio) null else url,
            audioUrl = if (isAudio) url else null,
            title = MediaResolver.clean(file.substringBeforeLast('.').replace('_', ' ')),
            author = MediaResolver.clean(MediaResolver.hostOf(url).removePrefix("www.")),
            coverUrl = null,
            durationMs = 0L,
            canonicalUrl = url,
            source = "link"
        )
    }

    companion object {
        private val AUDIO_EXTENSIONS = listOf(".mp3", ".m4a", ".aac", ".wav", ".ogg", ".opus", ".flac")
        private val VIDEO_EXTENSIONS = listOf(".mp4", ".mov", ".webm", ".mkv")
    }
}
