package com.spotdl.android.data.network

import com.spotdl.android.data.model.AlbumSummary
import com.spotdl.android.data.model.ArtistSummary
import com.spotdl.android.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class ExtractedAudio(
    val videoId: String,
    val url: String,
    val userAgent: String,
    val mimeType: String,
    val extension: String,
    val bitrate: Int,
    val contentLength: Long,
    val expiresAtMs: Long = System.currentTimeMillis() + 12 * 60 * 1000L,
)

class YouTubeExtractor {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val videoIdCache = ConcurrentHashMap<String, String>()
    private val streamCache = ConcurrentHashMap<String, ExtractedAudio>()

    @Volatile
    private var cachedVisitorData: Pair<String, Long>? = null

    @Volatile
    private var newPipeInitialized = false

    private data class ClientSpec(
        val name: String,
        val clientName: String,
        val clientId: String,
        val clientVersion: String,
        val userAgent: String,
        val extraFields: Map<String, Any> = emptyMap(),
    )

    // VISIONOS with visitorData serves unthrottled, non-PO-token direct itag=140 M4A
    // passing both un-ranged full streams and mid-file Range requests without HTTP 403.
    private val playerClients = listOf(
        ClientSpec(
            name = "VISIONOS",
            clientName = "VISIONOS",
            clientId = "101",
            clientVersion = "1.02",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            extraFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "RealityDevice17,1",
                "osName" to "visionOS",
                "osVersion" to "26.5.23O471",
                "userAgent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
                "timeZone" to "UTC",
                "utcOffsetMinutes" to 0,
            ),
        ),
        ClientSpec(
            name = "ANDROID_VR",
            clientName = "ANDROID_VR",
            clientId = "28",
            clientVersion = "1.65.10",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            extraFields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32,
                "userAgent" to "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                "timeZone" to "UTC",
                "utcOffsetMinutes" to 0,
            ),
        ),
        ClientSpec(
            name = "IOS",
            clientName = "IOS",
            clientId = "5",
            clientVersion = "21.26.4",
            userAgent = "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            extraFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "18.3.2.22D82",
                "userAgent" to "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                "timeZone" to "UTC",
                "utcOffsetMinutes" to 0,
            ),
        ),
    )

    fun invalidateStream(videoId: String) {
        streamCache.remove(videoId)
    }

    private fun ensureNewPipeInitialized() {
        if (newPipeInitialized) return
        synchronized(this) {
            if (newPipeInitialized) return
            NewPipe.init(OkHttpNewPipeDownloader(httpClient))
            newPipeInitialized = true
        }
    }

    private fun getVisitorData(videoIdHint: String? = null, forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedVisitorData?.let { (vd, exp) ->
                if (vd.isNotBlank() && now < exp) return vd
            }
        }

        // 1. Fast JSON visitor_id endpoint (~1KB)
        try {
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260708.00.00")
                        put("hl", "en")
                    }
                }
            }.toString()
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                .post(payload.toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Origin", "https://www.youtube.com")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val vd = json.parseToJsonElement(body).jsonObject["responseContext"]
                        ?.jsonObject?.get("visitorData")?.jsonPrimitive?.contentOrNull
                    if (!vd.isNullOrBlank()) {
                        cachedVisitorData = vd to (now + 25 * 60 * 1000L)
                        return vd
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to webpage fallback
        }

        // 2. Fallback: extract VISITOR_DATA from watch page
        try {
            val targetUrl = if (!videoIdHint.isNullOrBlank()) {
                "https://www.youtube.com/watch?v=$videoIdHint"
            } else {
                "https://www.youtube.com/"
            }
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    val match = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""").find(html)
                    val vd = match?.groupValues?.getOrNull(1).orEmpty()
                    if (vd.isNotBlank()) {
                        cachedVisitorData = vd to (now + 25 * 60 * 1000L)
                        return vd
                    }
                }
            }
        } catch (_: Exception) {
            // ignore
        }

        return ""
    }

    fun extractVideoIdFromInput(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.length == 11 && trimmed.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            return trimmed
        }
        val patterns = listOf(
            Regex("[?&]v=([A-Za-z0-9_-]{11})"),
            Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
            Regex("/shorts/([A-Za-z0-9_-]{11})"),
            Regex("/embed/([A-Za-z0-9_-]{11})"),
        )
        for (p in patterns) {
            p.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    suspend fun searchTracks(query: String, limit: Int = 20): List<Song> = withContext(Dispatchers.IO) {
        val root = postYtmSearch(query, "EgWKAQIIAWoMEAMQBBAJEAoQBRAV") ?: return@withContext emptyList()
        val items = mutableListOf<Song>()
        collectMusicResponsiveItems(root) { item ->
            if (items.size >= limit) return@collectMusicResponsiveItems
            parseTrackRenderer(item)?.let { items.add(it) }
        }
        items.distinctBy { it.videoId ?: it.key }
    }

    suspend fun searchAlbums(query: String, limit: Int = 10): List<AlbumSummary> = withContext(Dispatchers.IO) {
        val root = postYtmSearch(query, "EgWKAQIYAWoMEAMQBBAJEAoQBRAV") ?: return@withContext emptyList()
        val items = mutableListOf<AlbumSummary>()
        collectMusicResponsiveItems(root) { item ->
            if (items.size >= limit) return@collectMusicResponsiveItems
            parseAlbumRenderer(item)?.let { items.add(it) }
        }
        items.distinctBy { it.browseId ?: "${it.artist}|${it.name}" }
    }

    suspend fun searchArtists(query: String, limit: Int = 10): List<ArtistSummary> = withContext(Dispatchers.IO) {
        val root = postYtmSearch(query, "EgWKAQIgAWoMEAMQBBAJEAoQBRAV") ?: return@withContext emptyList()
        val items = mutableListOf<ArtistSummary>()
        collectMusicResponsiveItems(root) { item ->
            if (items.size >= limit) return@collectMusicResponsiveItems
            parseArtistRenderer(item)?.let { items.add(it) }
        }
        items.distinctBy { it.channelId ?: it.name.lowercase() }
    }

    suspend fun resolveVideoId(
        query: String,
        title: String = "",
        artist: String = "",
        durationSecs: Long = 0L,
    ): String = withContext(Dispatchers.IO) {
        extractVideoIdFromInput(query)?.let { return@withContext it }

        val cacheKey = "${title.trim().lowercase()}|${artist.trim().lowercase()}|${query.trim().lowercase()}|$durationSecs"
        videoIdCache[cacheKey]?.let { return@withContext it }

        val searchTerm = if (title.isNotBlank() && artist.isNotBlank()) "$title $artist" else query.trim()
        val candidates = searchTracks(searchTerm, limit = 10)
        if (candidates.isNotEmpty()) {
            val best = pickBestCandidate(candidates, title.ifBlank { query }, artist, durationSecs)
            val id = best.videoId
            if (!id.isNullOrBlank()) {
                videoIdCache[cacheKey] = id
                return@withContext id
            }
        }

        // Fallback: general YouTube Music search without filter
        val unfiltered = postYtmSearch("$searchTerm audio", null)
        if (unfiltered != null) {
            val found = mutableListOf<Song>()
            collectMusicResponsiveItems(unfiltered) { item ->
                if (found.size < 8) parseTrackRenderer(item)?.let { found.add(it) }
            }
            if (found.isNotEmpty()) {
                val best = pickBestCandidate(found, title.ifBlank { query }, artist, durationSecs)
                best.videoId?.let { id ->
                    videoIdCache[cacheKey] = id
                    return@withContext id
                }
            }
        }

        throw IllegalStateException("No playable YouTube match found for \"$searchTerm\"")
    }

    suspend fun extractAudioStream(videoId: String, forceRefresh: Boolean = false): ExtractedAudio =
        withContext(Dispatchers.IO) {
            if (forceRefresh) {
                streamCache.remove(videoId)
            } else {
                streamCache[videoId]?.let { cached ->
                    if (System.currentTimeMillis() < cached.expiresAtMs) {
                        return@withContext cached
                    }
                    streamCache.remove(videoId)
                }
            }

            var lastError = "No audio streams returned"
            val visitorData = getVisitorData(videoId, forceRefresh = forceRefresh)

            // 1. Primary path: InnerTube clients (VISIONOS first!) verified with deep mid-file probe
            for (client in playerClients) {
                try {
                    val extracted = tryExtractWithClient(videoId, client, visitorData)
                    if (extracted != null) {
                        streamCache[videoId] = extracted
                        return@withContext extracted
                    }
                } catch (e: Exception) {
                    lastError = "${client.name}: ${e.message}"
                }
            }

            // 2. Retry VISIONOS once with freshly fetched watch-page visitorData if first pass missed
            if (!forceRefresh) {
                val freshVd = getVisitorData(videoId, forceRefresh = true)
                if (freshVd.isNotBlank() && freshVd != visitorData) {
                    try {
                        val extracted = tryExtractWithClient(videoId, playerClients.first(), freshVd)
                        if (extracted != null) {
                            streamCache[videoId] = extracted
                            return@withContext extracted
                        }
                    } catch (e: Exception) {
                        lastError = "VISIONOS refresh: ${e.message}"
                    }
                }
            }

            // 3. Automatic fallback: NewPipeExtractor (handles JS signature/n-param decryption)
            try {
                ensureNewPipeInitialized()
                val info = StreamInfo.getInfo(
                    ServiceList.YouTube,
                    "https://www.youtube.com/watch?v=$videoId",
                )
                val audioStreams = info.audioStreams
                    .filter { !it.content.isNullOrBlank() }
                    .sortedWith(
                        compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                            it.format?.suffix?.equals("m4a", ignoreCase = true) == true
                        }.thenByDescending { it.averageBitrate },
                    )

                val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36"
                for (stream in audioStreams.take(3)) {
                    val url = stream.content ?: continue
                    if (probeAudioUrl(url, ua, contentLength = 0L)) {
                        val isM4a = stream.format?.suffix?.equals("m4a", ignoreCase = true) == true
                        val extracted = ExtractedAudio(
                            videoId = videoId,
                            url = url,
                            userAgent = ua,
                            mimeType = if (isM4a) "audio/mp4" else "audio/webm",
                            extension = if (isM4a) "m4a" else "webm",
                            bitrate = (stream.averageBitrate.coerceAtLeast(128)) * 1000,
                            contentLength = 0L,
                        )
                        streamCache[videoId] = extracted
                        return@withContext extracted
                    }
                }
            } catch (e: Exception) {
                lastError = "NewPipe fallback failed: ${e.message}"
            }

            throw IllegalStateException("Could not extract playable audio ($videoId): $lastError")
        }

    private fun tryExtractWithClient(
        videoId: String,
        spec: ClientSpec,
        visitorData: String,
    ): ExtractedAudio? {
        val payload = buildJsonObject {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") {
                    put("html5Preference", "HTML5_PREF_WANTS")
                }
            }
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", spec.clientName)
                    put("clientVersion", spec.clientVersion)
                    put("hl", "en")
                    for ((k, v) in spec.extraFields) {
                        when (v) {
                            is String -> put(k, v)
                            is Int -> put(k, v)
                            is Boolean -> put(k, v)
                        }
                    }
                }
            }
        }.toString()

        val reqBuilder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("User-Agent", spec.userAgent)
            .header("X-Youtube-Client-Name", spec.clientId)
            .header("X-Youtube-Client-Version", spec.clientVersion)
            .header("Origin", "https://www.youtube.com")

        if (visitorData.isNotBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        val bodyText = httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string() ?: return null
        }

        val root = json.parseToJsonElement(bodyText).jsonObject
        val status = root["playabilityStatus"]?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != "OK") return null

        val formats = root["streamingData"]
            ?.jsonObject
            ?.get("adaptiveFormats")
            ?.jsonArray
            ?: return null

        val candidates = formats.mapNotNull { el ->
            val obj = el.jsonObject
            val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (!mime.startsWith("audio/")) return@mapNotNull null
            val bitrate = obj["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
            val contentLength = obj["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            Triple(url, mime, Pair(bitrate, contentLength))
        }.sortedWith(
            compareByDescending<Triple<String, String, Pair<Int, Long>>> {
                it.second.contains("mp4", ignoreCase = true)
            }.thenByDescending { it.third.first },
        )

        for ((url, rawMime, stats) in candidates.take(3)) {
            if (probeAudioUrl(url, spec.userAgent, stats.second)) {
                val isMp4 = rawMime.contains("mp4", ignoreCase = true)
                return ExtractedAudio(
                    videoId = videoId,
                    url = url,
                    userAgent = spec.userAgent,
                    mimeType = if (isMp4) "audio/mp4" else "audio/webm",
                    extension = if (isMp4) "m4a" else "webm",
                    bitrate = stats.first,
                    contentLength = stats.second,
                )
            }
        }
        return null
    }

    /**
     * Proves the stream is genuinely playable and NOT a YouTube PO-token 403 trap
     * (which passes Range: bytes=0-1 with 206 but returns 403 on real playback offsets).
     */
    private fun probeAudioUrl(url: String, userAgent: String, contentLength: Long): Boolean {
        val rangeHeader = if (contentLength > 300_000L) {
            "bytes=262144-278527"
        } else {
            "bytes=0-32767"
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", rangeHeader)
            .get()
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val stream = resp.body?.byteStream() ?: return false
                val buf = ByteArray(8192)
                var total = 0
                while (total < 4096) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    total += n
                }
                total >= 1024
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun postYtmSearch(query: String, params: String?): JsonObject? {
        val payload = buildJsonObject {
            put("query", query)
            if (params != null) put("params", params)
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20260301.01.00")
                    put("hl", "en")
                    put("gl", "US")
                }
            }
        }.toString()

        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body?.string() ?: return null
                json.parseToJsonElement(text).jsonObject
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun collectMusicResponsiveItems(element: JsonElement, onItem: (JsonObject) -> Unit) {
        when (element) {
            is JsonObject -> {
                element["musicResponsiveListItemRenderer"]?.let {
                    if (it is JsonObject) onItem(it)
                }
                for (value in element.values) {
                    collectMusicResponsiveItems(value, onItem)
                }
            }
            is JsonArray -> {
                for (child in element) {
                    collectMusicResponsiveItems(child, onItem)
                }
            }
            else -> Unit
        }
    }

    private fun extractThumbnail(item: JsonObject): String {
        val thumbs = item["thumbnail"]
            ?.jsonObject
            ?.get("musicThumbnailRenderer")
            ?.jsonObject
            ?.get("thumbnail")
            ?.jsonObject
            ?.get("thumbnails")
            ?.jsonArray
            ?: return ""
        val best = thumbs.maxByOrNull {
            val o = it.jsonObject
            (o["width"]?.jsonPrimitive?.intOrNull ?: 0) * (o["height"]?.jsonPrimitive?.intOrNull ?: 0)
        }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull ?: return ""
        return best.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
    }

    private fun flexColumnRuns(item: JsonObject, index: Int): List<JsonObject> {
        val cols = item["flexColumns"]?.jsonArray ?: return emptyList()
        val col = cols.getOrNull(index)?.jsonObject ?: return emptyList()
        return col["musicResponsiveListItemFlexColumnRenderer"]
            ?.jsonObject
            ?.get("text")
            ?.jsonObject
            ?.get("runs")
            ?.jsonArray
            ?.mapNotNull { it as? JsonObject }
            ?: emptyList()
    }

    private fun parseDurationText(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0L
        }
    }

    private fun parseTrackRenderer(item: JsonObject): Song? {
        val videoId = item["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: item["overlay"]?.jsonObject
                ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("musicPlayButtonRenderer")?.jsonObject
                ?.get("playNavigationEndpoint")?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: return null

        val titleRuns = flexColumnRuns(item, 0)
        val title = titleRuns.joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull ?: "" }.trim()
        if (title.isEmpty()) return null

        // Split flexColumns[1] runs on bullet separators ("•" / "·") so multi-artist runs
        // like ["Uncle Dags", " & ", "Other"] stay together instead of leaking "&" as the album!
        val rawRuns = flexColumnRuns(item, 1)
        val segments = mutableListOf<MutableList<JsonObject>>()
        var currentSeg = mutableListOf<JsonObject>()
        for (run in rawRuns) {
            val txt = run["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val trimmed = txt.trim()
            if (trimmed == "•" || trimmed == "·") {
                if (currentSeg.isNotEmpty()) {
                    segments.add(currentSeg)
                    currentSeg = mutableListOf()
                }
            } else if (trimmed.isNotEmpty()) {
                currentSeg.add(run)
            }
        }
        if (currentSeg.isNotEmpty()) segments.add(currentSeg)

        var duration = 0L
        var artist = ""
        var album = ""

        for (seg in segments) {
            val joined = seg.joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull ?: "" }.trim()
            if (joined.isEmpty() || joined.equals("Song", true) || joined.equals("Video", true)) continue
            if (Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$").matches(joined)) {
                duration = parseDurationText(joined)
                continue
            }
            if (joined.contains("plays", ignoreCase = true) || joined.contains("views", ignoreCase = true)) {
                continue
            }
            val isAlbumBrowse = seg.any { run ->
                run["navigationEndpoint"]?.jsonObject
                    ?.get("browseEndpoint")?.jsonObject
                    ?.get("browseId")?.jsonPrimitive?.contentOrNull
                    ?.startsWith("MPRE") == true
            }
            when {
                isAlbumBrowse && album.isEmpty() -> album = joined
                artist.isEmpty() -> artist = joined
                album.isEmpty() && joined.any(Char::isLetterOrDigit) -> album = joined
            }
        }

        val finalArtist = artist.ifEmpty { "Unknown Artist" }
        val art = extractThumbnail(item)

        return Song(
            id = videoId,
            title = title,
            artist = finalArtist,
            album = album,
            artworkUrl = art,
            durationSecs = duration,
            videoId = videoId,
        )
    }

    private fun parseAlbumRenderer(item: JsonObject): AlbumSummary? {
        val browseId = item["navigationEndpoint"]?.jsonObject
            ?.get("browseEndpoint")?.jsonObject
            ?.get("browseId")?.jsonPrimitive?.contentOrNull
        val name = flexColumnRuns(item, 0)
            .joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull ?: "" }
            .trim()
        if (name.isEmpty()) return null

        val parts = flexColumnRuns(item, 1)
            .map { it["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
            .filter { it.isNotEmpty() && it != "•" && it != "·" }

        val year = parts.firstOrNull { Regex("^\\d{4}$").matches(it) }.orEmpty()
        val artist = parts.firstOrNull {
            !Regex("^\\d{4}$").matches(it) &&
                !it.equals("Album", true) &&
                !it.equals("Single", true) &&
                !it.equals("EP", true)
        }.orEmpty()

        return AlbumSummary(
            id = browseId ?: "$artist|$name",
            name = name,
            artist = artist,
            artworkUrl = extractThumbnail(item),
            year = year,
            browseId = browseId,
        )
    }

    private fun parseArtistRenderer(item: JsonObject): ArtistSummary? {
        val channelId = item["navigationEndpoint"]?.jsonObject
            ?.get("browseEndpoint")?.jsonObject
            ?.get("browseId")?.jsonPrimitive?.contentOrNull
        val name = flexColumnRuns(item, 0)
            .joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull ?: "" }
            .trim()
        if (name.isEmpty()) return null

        val subtitle = flexColumnRuns(item, 1)
            .joinToString("") { it["text"]?.jsonPrimitive?.contentOrNull ?: "" }
            .trim()

        return ArtistSummary(
            id = channelId ?: name.lowercase(),
            name = name,
            artworkUrl = extractThumbnail(item),
            subtitle = subtitle,
            channelId = channelId,
        )
    }

    private fun cleanWords(text: String): Set<String> {
        val stripped = text.lowercase()
            .replace(Regex("\\[[^\\]]*]|\\([^)]*\\)"), " ")
            .replace(Regex("\\b(official|video|audio|lyrics|lyric|hd|hq|live|cover|remix|version|edit|feat|ft)\\b"), " ")
        return Regex("[\\p{L}\\p{N}]+").findAll(stripped).map { it.value }.toSet()
    }

    private fun pickBestCandidate(
        candidates: List<Song>,
        targetTitle: String,
        targetArtist: String,
        targetDuration: Long,
    ): Song {
        val titleWords = cleanWords(targetTitle)
        val artistWords = cleanWords(targetArtist)

        return candidates.maxByOrNull { cand ->
            val cTitle = cleanWords(cand.title)
            val cArtist = cleanWords(cand.artist)
            val titleScore = if (titleWords.isNotEmpty() && cTitle.isNotEmpty()) {
                titleWords.intersect(cTitle).size.toDouble() / titleWords.union(cTitle).size.toDouble()
            } else 0.5

            var artistScore = if (artistWords.isNotEmpty() && cArtist.isNotEmpty()) {
                artistWords.intersect(cArtist).size.toDouble() / artistWords.size.toDouble()
            } else 0.5
            if (artistWords.isNotEmpty()) {
                artistScore = maxOf(
                    artistScore,
                    artistWords.intersect(cTitle).size.toDouble() / artistWords.size.toDouble(),
                )
            }

            val durMult = if (targetDuration > 0L && cand.durationSecs > 0L) {
                val diff = abs(targetDuration - cand.durationSecs)
                when {
                    diff > 45L -> 0.25
                    diff > 20L -> 0.65
                    diff <= 8L -> 1.15
                    else -> 1.0
                }
            } else 1.0

            val penalty = if (
                cand.title.contains("slowed", true) ||
                cand.title.contains("nightcore", true) ||
                cand.title.contains("8d audio", true)
            ) -0.35 else 0.0

            (titleScore * 0.55 + artistScore * 0.45 + penalty) * durMult
        } ?: candidates.first()
    }

    private class OkHttpNewPipeDownloader(
        private val client: OkHttpClient,
    ) : Downloader() {
        override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): Response {
            val builder = Request.Builder().url(request.url())
            val data = request.dataToSend()
            when (request.httpMethod()) {
                "POST" -> builder.post((data ?: ByteArray(0)).toRequestBody(null))
                "HEAD" -> builder.head()
                else -> builder.get()
            }
            builder.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            for ((k, values) in request.headers()) {
                for (v in values) builder.addHeader(k, v)
            }

            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                val responseBody = resp.body?.string() ?: ""
                return Response(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    responseBody,
                    resp.request.url.toString(),
                )
            }
        }
    }
}
