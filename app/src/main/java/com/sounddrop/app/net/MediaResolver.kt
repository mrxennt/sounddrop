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
    val source: String = "tiktok"
) {
    val hasMedia: Boolean get() = videoUrl != null || audioUrl != null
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

    fun download(url: String, dest: File, onProgress: (Float) -> Unit = {}) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", "https://www.tiktok.com/")
            .build()

        dest.parentFile?.mkdirs()
        client.newCall(request).execute().use { response ->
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
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", "https://www.tiktok.com/")
            .build()

        dest.parentFile?.mkdirs()
        client.newCall(request).execute().use { response ->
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
        val encoded = URLEncoder.encode(url, StandardCharsets.UTF_8.name())
        val body = MediaResolver.httpGet(client, "https://tikwm.com/api/?url=$encoded&hd=1")
        val data = JSONObject(body).optJSONObject("data") ?: throw ImportException("No video data")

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
            source = "tiktok"
        )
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
