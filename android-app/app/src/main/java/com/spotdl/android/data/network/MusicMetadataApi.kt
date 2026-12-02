package com.spotdl.android.data.network

import android.util.Base64
import com.spotdl.android.data.model.AlbumSummary
import com.spotdl.android.data.model.ArtistSummary
import com.spotdl.android.data.model.DownloadTagMetadata
import com.spotdl.android.data.model.LyricLine
import com.spotdl.android.data.model.LyricsPayload
import com.spotdl.android.data.model.Playlist
import com.spotdl.android.data.model.SearchResults
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.TrackMetadata
import com.spotdl.android.data.model.isUsableArtworkUrl
import com.spotdl.android.data.model.trackKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class MusicMetadataApi(
    private val http: OkHttpClient,
    private val ytExtractor: YouTubeExtractor,
) {
    companion object {
        private const val DEFAULT_LASTFM_KEY = "feb8efb1f28c53e4e93b6eda06176016"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val artCache = ConcurrentHashMap<String, String>()
    private var spotifyToken: Pair<String, Long>? = null
    private var spotifyTokenKey: String = ""

    @Volatile
    private var lastGeoCountryCode: String = "us"

    private val deezerGenreIds = mapOf(
        "pop" to 132,
        "hip-hop" to 116,
        "rap" to 116,
        "indie" to 85,
        "alternative" to 85,
        "rnb" to 165,
        "soul" to 169,
        "funk" to 169,
        "electronic" to 106,
        "dance" to 113,
        "rock" to 152,
        "jazz" to 129,
        "metal" to 464,
        "classical" to 98,
        "folk" to 466,
        "latin" to 197,
        "country" to 84,
        "afrobeats" to 2,
    )

    private val genreSearchOverrides = mapOf(
        "opm" to "OPM Philippines hits",
        "k-pop" to "K-Pop hits",
        "j-pop" to "J-Pop Anime hits",
        "lo-fi" to "lofi chill beats",
    )

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun effectiveLastFmKey(customKey: String): String =
        customKey.trim().ifEmpty { DEFAULT_LASTFM_KEY }

    private fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonObject? {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "SpotDL-Android/1.0")
        for ((k, v) in headers) reqBuilder.header(k, v)
        return try {
            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                json.parseToJsonElement(body).jsonObject
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getGeoCountry(): String = withContext(Dispatchers.IO) {
        val obj = getJson("https://ipapi.co/json/")
        val code = obj?.get("country_code")?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
        if (!code.isNullOrBlank() && code.length == 2) {
            lastGeoCountryCode = code
        }
        obj?.get("country_name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "United States"
    }

    // ---------- Artwork Resolution (iTunes + Deezer fallback) ----------

    suspend fun resolveArtwork(artist: String, title: String, album: String = ""): String =
        withContext(Dispatchers.IO) {
            val key = trackKey(artist, title.ifBlank { album })
            artCache[key]?.let { if (isUsableArtworkUrl(it)) return@withContext it }

            val term = listOf(artist, title.ifBlank { album }).filter { it.isNotBlank() }.joinToString(" ")
            if (term.isBlank()) return@withContext ""

            // 1. Deezer Search API (fast, crisp 500x500/1000x1000 covers, generous rate limits)
            val deezer = getJson("https://api.deezer.com/search?q=${enc(term)}&limit=1")
            val deezerTrack = deezer?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
            val deezerArt = deezerTrack?.get("album")?.jsonObject?.let { alb ->
                alb["cover_xl"]?.jsonPrimitive?.contentOrNull
                    ?: alb["cover_big"]?.jsonPrimitive?.contentOrNull
                    ?: alb["cover_medium"]?.jsonPrimitive?.contentOrNull
            }
            if (isUsableArtworkUrl(deezerArt)) {
                artCache[key] = deezerArt!!
                return@withContext deezerArt
            }

            // 2. YouTube Music thumbnail fallback (fast lh3.googleusercontent.com CDN — covers local/indie tracks!)
            val ytArt = runCatching {
                ytExtractor.searchTracks(term, limit = 1).firstOrNull()?.artworkUrl
            }.getOrNull()
            if (isUsableArtworkUrl(ytArt)) {
                artCache[key] = ytArt!!
                return@withContext ytArt
            }

            // 3. iTunes Search API fallback (600x600 square covers)
            val itunes = getJson("https://itunes.apple.com/search?term=${enc(term)}&entity=song&limit=1")
            val itunesArt = itunes?.get("results")?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("artworkUrl100")?.jsonPrimitive?.contentOrNull
                ?.replace("100x100bb.jpg", "600x600bb.jpg")
                ?.replace("100x100.jpg", "600x600.jpg")
            if (isUsableArtworkUrl(itunesArt)) {
                artCache[key] = itunesArt!!
                return@withContext itunesArt
            }

            ""
        }

    suspend fun resolveArtistArtwork(artist: String): String = withContext(Dispatchers.IO) {
        val key = "artist|${artist.trim().lowercase()}"
        artCache[key]?.let { if (isUsableArtworkUrl(it)) return@withContext it }
        val deezer = getJson("https://api.deezer.com/search/artist?q=${enc(artist)}&limit=1")
        val art = deezer?.get("data")?.jsonArray?.firstOrNull()?.jsonObject?.let { a ->
            a["picture_xl"]?.jsonPrimitive?.contentOrNull
                ?: a["picture_big"]?.jsonPrimitive?.contentOrNull
                ?: a["picture_medium"]?.jsonPrimitive?.contentOrNull
        }
        if (isUsableArtworkUrl(art)) {
            artCache[key] = art!!
            return@withContext art
        }
        resolveArtwork(artist, "")
    }

    // ---------- Last.fm Charts, Discovery & Metadata ----------

    private fun extractLastFmImage(images: JsonArray?): String {
        if (images == null) return ""
        val order = listOf("mega", "extralarge", "large", "medium", "small")
        for (size in order) {
            val found = images.firstOrNull {
                it.jsonObject["size"]?.jsonPrimitive?.contentOrNull == size
            }?.jsonObject?.get("#text")?.jsonPrimitive?.contentOrNull
            if (isUsableArtworkUrl(found)) return found!!
        }
        return ""
    }

    private fun parseLastFmTracks(arr: JsonArray?): List<Song> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val artist = when (val a = obj["artist"]) {
                is JsonObject -> a["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                else -> a?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            }
            if (title.isEmpty() || artist.isEmpty()) return@mapNotNull null
            val durRaw = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val durSecs = if (durRaw > 10000L) durRaw / 1000L else durRaw
            val art = extractLastFmImage(obj["image"]?.jsonArray)
            Song(
                id = trackKey(artist, title),
                title = title,
                artist = artist,
                artworkUrl = art,
                durationSecs = durSecs,
            )
        }
    }

    private fun parseDeezerTrackList(arr: JsonArray?): List<Song> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val artist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isEmpty() || artist.isEmpty()) return@mapNotNull null
            val albObj = obj["album"]?.jsonObject
            val album = albObj?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val art = albObj?.get("cover_big")?.jsonPrimitive?.contentOrNull
                ?: albObj?.get("cover_xl")?.jsonPrimitive?.contentOrNull
                ?: albObj?.get("cover_medium")?.jsonPrimitive?.contentOrNull
                ?: ""
            val dur = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L
            Song(
                id = trackKey(artist, title),
                title = title,
                artist = artist,
                album = album,
                artworkUrl = art,
                durationSecs = dur,
            )
        }
    }

    private fun fetchAppleRssTopTracks(countryCode: String, limit: Int): List<Song> {
        val cc = countryCode.trim().lowercase().takeIf { it.length == 2 } ?: "us"
        val count = limit.coerceIn(10, 50)
        val root = getJson("https://rss.marketingtools.apple.com/api/v2/$cc/music/most-played/$count/songs.json")
            ?: return emptyList()
        val results = root["feed"]?.jsonObject?.get("results")?.jsonArray ?: return emptyList()
        return results.mapNotNull { el ->
            val o = el.jsonObject
            val title = o["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val artist = o["artistName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isEmpty() || artist.isEmpty()) return@mapNotNull null
            val rawArt = o["artworkUrl100"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val art = rawArt.replace(Regex("\\d+x\\d+bb"), "300x300bb")
            Song(
                id = trackKey(artist, title),
                title = title,
                artist = artist,
                artworkUrl = art,
            )
        }
    }

    suspend fun fetchGlobalTopTracks(apiKey: String, limit: Int = 30): List<Song> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNotBlank()) {
                val root = getJson("https://ws.audioscrobbler.com/2.0/?method=chart.gettoptracks&api_key=${apiKey.trim()}&format=json&limit=$limit")
                val lfm = parseLastFmTracks(root?.get("tracks")?.jsonObject?.get("track")?.jsonArray)
                if (lfm.isNotEmpty()) return@withContext lfm
            }
            val deezer = getJson("https://api.deezer.com/chart/0/tracks?limit=$limit")
            val dzTracks = parseDeezerTrackList(deezer?.get("data")?.jsonArray)
            if (dzTracks.isNotEmpty()) return@withContext dzTracks

            val fallback = getJson("https://ws.audioscrobbler.com/2.0/?method=chart.gettoptracks&api_key=$DEFAULT_LASTFM_KEY&format=json&limit=$limit")
            parseLastFmTracks(fallback?.get("tracks")?.jsonObject?.get("track")?.jsonArray)
        }

    suspend fun fetchGeoTopTracks(country: String, apiKey: String, limit: Int = 30): List<Song> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNotBlank()) {
                val root = getJson("https://ws.audioscrobbler.com/2.0/?method=geo.gettoptracks&country=${enc(country)}&api_key=${apiKey.trim()}&format=json&limit=$limit")
                val lfm = parseLastFmTracks(root?.get("tracks")?.jsonObject?.get("track")?.jsonArray)
                if (lfm.isNotEmpty()) return@withContext lfm
            }
            val apple = fetchAppleRssTopTracks(lastGeoCountryCode, limit)
            if (apple.isNotEmpty()) return@withContext apple

            val deezer = getJson("https://api.deezer.com/chart/0/tracks?limit=$limit")
            parseDeezerTrackList(deezer?.get("data")?.jsonArray)
        }

    suspend fun fetchTagTopTracks(tag: String, apiKey: String, limit: Int = 30): List<Song> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNotBlank()) {
                val root = getJson("https://ws.audioscrobbler.com/2.0/?method=tag.gettoptracks&tag=${enc(tag)}&api_key=${apiKey.trim()}&format=json&limit=$limit")
                val lfm = parseLastFmTracks(root?.get("tracks")?.jsonObject?.get("track")?.jsonArray)
                if (lfm.isNotEmpty()) return@withContext lfm
            }
            val normalized = tag.trim().lowercase()
            val customQuery = genreSearchOverrides[normalized]
            if (customQuery != null) {
                val dzSearch = getJson("https://api.deezer.com/search?q=${enc(customQuery)}&limit=$limit")
                val tracks = parseDeezerTrackList(dzSearch?.get("data")?.jsonArray)
                if (tracks.size >= 8) return@withContext tracks
                val ytTracks = ytExtractor.searchTracks(customQuery, limit)
                if (ytTracks.isNotEmpty()) return@withContext ytTracks
            }
            val genreId = deezerGenreIds[normalized]
            if (genreId != null) {
                val dzChart = getJson("https://api.deezer.com/chart/$genreId/tracks?limit=$limit")
                val tracks = parseDeezerTrackList(dzChart?.get("data")?.jsonArray)
                if (tracks.isNotEmpty()) return@withContext tracks
            }
            val dzSearch = getJson("https://api.deezer.com/search?q=${enc(tag)}&limit=$limit")
            val searched = parseDeezerTrackList(dzSearch?.get("data")?.jsonArray)
            if (searched.isNotEmpty()) return@withContext searched
            ytExtractor.searchTracks("$tag top hits", limit)
        }

    suspend fun fetchTagTopAlbums(tag: String, apiKey: String, limit: Int = 20): List<AlbumSummary> =
        withContext(Dispatchers.IO) {
            val k = effectiveLastFmKey(apiKey)
            val root = getJson("https://ws.audioscrobbler.com/2.0/?method=tag.gettopalbums&tag=${enc(tag)}&api_key=$k&format=json&limit=$limit")
            val arr = root?.get("albums")?.jsonObject?.get("album")?.jsonArray
            if (arr != null && arr.isNotEmpty()) {
                return@withContext arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val artist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty()) return@mapNotNull null
                    AlbumSummary(
                        id = "$artist|$name",
                        name = name,
                        artist = artist,
                        artworkUrl = extractLastFmImage(obj["image"]?.jsonArray),
                    )
                }
            }
            val genreId = deezerGenreIds[tag.trim().lowercase()] ?: 0
            val dz = getJson("https://api.deezer.com/chart/$genreId/albums?limit=$limit")
            dz?.get("data")?.jsonArray?.mapNotNull { el ->
                val obj = el.jsonObject
                val name = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val artist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val art = obj["cover_big"]?.jsonPrimitive?.contentOrNull
                    ?: obj["cover_medium"]?.jsonPrimitive?.contentOrNull.orEmpty()
                AlbumSummary(id = "$artist|$name", name = name, artist = artist, artworkUrl = art)
            } ?: emptyList()
        }

    suspend fun fetchSimilarTracks(artist: String, title: String, apiKey: String, limit: Int = 12): List<Song> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNotBlank()) {
                val root = getJson("https://ws.audioscrobbler.com/2.0/?method=track.getsimilar&artist=${enc(artist)}&track=${enc(title)}&api_key=${apiKey.trim()}&format=json&limit=$limit")
                val lfm = parseLastFmTracks(root?.get("similartracks")?.jsonObject?.get("track")?.jsonArray)
                if (lfm.isNotEmpty()) return@withContext lfm
            }
            // Keyless Deezer Artist Radio fallback (fast, curated similar tracks with full cover art)
            val artistSearch = getJson("https://api.deezer.com/search/artist?q=${enc(artist)}&limit=1")
            val artistId = artistSearch?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("id")?.jsonPrimitive?.longOrNull
            if (artistId != null) {
                val radio = getJson("https://api.deezer.com/artist/$artistId/radio?limit=$limit")
                val tracks = parseDeezerTrackList(radio?.get("data")?.jsonArray)
                    .filterNot { it.title.equals(title, ignoreCase = true) }
                if (tracks.isNotEmpty()) return@withContext tracks
            }
            emptyList()
        }

    suspend fun fetchTrackMetadata(artist: String, title: String, apiKey: String): TrackMetadata =
        withContext(Dispatchers.IO) {
            val k = effectiveLastFmKey(apiKey)
            val root = getJson("https://ws.audioscrobbler.com/2.0/?method=track.getInfo&artist=${enc(artist)}&track=${enc(title)}&api_key=$k&format=json")
            val t = root?.get("track")?.jsonObject
            val album = t?.get("album")?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val art = extractLastFmImage(t?.get("album")?.jsonObject?.get("image")?.jsonArray)
                .ifEmpty { resolveArtwork(artist, title, album) }
            val durMs = t?.get("duration")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val tags = t?.get("toptags")?.jsonObject?.get("tag")?.jsonArray
                ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                ?.take(6)
                ?: emptyList()
            val rawWiki = t?.get("wiki")?.jsonObject?.get("summary")?.jsonPrimitive?.contentOrNull.orEmpty()
            val cleanWiki = rawWiki.substringBefore("<a ").trim()

            TrackMetadata(
                title = t?.get("name")?.jsonPrimitive?.contentOrNull ?: title,
                artist = t?.get("artist")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: artist,
                album = album,
                durationSecs = if (durMs > 1000L) durMs / 1000L else durMs,
                listeners = t?.get("listeners")?.jsonPrimitive?.contentOrNull.orEmpty(),
                playcount = t?.get("playcount")?.jsonPrimitive?.contentOrNull.orEmpty(),
                tags = tags,
                summary = cleanWiki,
                artworkUrl = art,
            )
        }

    /**
     * Resolves complete, canonical ID3/MP4 download metadata (Album, Album Artist, Genre,
     * Release Year, Track Number/Total, Duration, High-Res Cover Art) by combining scored
     * iTunes catalog matching, Deezer, and Last.fm so offline M4A files have crisp, accurate tags.
     */
    suspend fun fetchRichDownloadMetadata(song: Song, apiKey: String): DownloadTagMetadata =
        withContext(Dispatchers.IO) {
            val term = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" ")
            val itunesDef = async { queryBestItunesTrack(song.artist, song.title, song.album) }
            val deezerDef = async { queryBestDeezerTrack(song.artist, song.title, song.album) }
            val lfmDef = async { runCatching { fetchTrackMetadata(song.artist, song.title, apiKey) }.getOrNull() }

            val itunesRes = itunesDef.await()
            val deezerRes = deezerDef.await()
            val lfm = lfmDef.await()

            // Pick the higher-scoring catalog match as primary (e.g. exact studio album beats acoustic EP)
            val (primary, secondary) = when {
                itunesRes != null && deezerRes != null -> {
                    if (deezerRes.second > itunesRes.second + 0.5) deezerRes.first to itunesRes.first
                    else itunesRes.first to deezerRes.first
                }
                itunesRes != null -> itunesRes.first to null
                deezerRes != null -> deezerRes.first to null
                else -> null to null
            }

            val cleanSongAlbum = song.album.trim().takeIf { it.length >= 2 && it.any(Char::isLetterOrDigit) }
            val album = primary?.album?.takeIf { it.isNotBlank() }
                ?: cleanSongAlbum
                ?: secondary?.album?.takeIf { it.isNotBlank() }
                ?: lfm?.album.orEmpty()

            val albumArtist = primary?.albumArtist?.takeIf { it.isNotBlank() }
                ?: secondary?.albumArtist?.takeIf { it.isNotBlank() }
                ?: song.artist
            val genre = primary?.genre?.takeIf { it.isNotBlank() }
                ?: secondary?.genre?.takeIf { it.isNotBlank() }
                ?: lfm?.tags?.firstOrNull()?.replaceFirstChar { it.uppercase() }.orEmpty()
            val year = primary?.year?.takeIf { it.isNotBlank() }
                ?: secondary?.year.orEmpty()
            val trackNumber = song.trackNumber ?: primary?.trackNumber ?: secondary?.trackNumber
            val trackCount = primary?.trackCount ?: secondary?.trackCount
            val durationSecs = when {
                song.durationSecs > 0L -> song.durationSecs
                (primary?.durationSecs ?: 0L) > 0L -> primary!!.durationSecs
                (secondary?.durationSecs ?: 0L) > 0L -> secondary!!.durationSecs
                (lfm?.durationSecs ?: 0L) > 0L -> lfm!!.durationSecs
                else -> 0L
            }
            val artworkUrl = listOf(
                primary?.artworkUrl,
                secondary?.artworkUrl,
                song.artworkUrl,
                lfm?.artworkUrl,
            ).firstOrNull { isUsableArtworkUrl(it) }.orEmpty()

            DownloadTagMetadata(
                title = song.title,
                artist = song.artist,
                album = album,
                albumArtist = albumArtist,
                genre = genre,
                year = year,
                trackNumber = trackNumber,
                trackCount = trackCount,
                durationSecs = durationSecs,
                artworkUrl = artworkUrl,
            )
        }

    private fun normalizeCatalogTokens(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(text.lowercase()).map { it.value }.toSet()

    private fun scoreCatalogCandidate(
        candTitle: String,
        candArtist: String,
        candAlbum: String,
        targetTitle: String,
        targetArtist: String,
        targetAlbum: String,
    ): Double {
        val tNorm = targetTitle.trim().lowercase()
        val cNorm = candTitle.trim().lowercase()
        val aNorm = targetArtist.trim().lowercase()
        val caNorm = candArtist.trim().lowercase()

        // Hard guard: never accept metadata from an unrelated artist (e.g. cello/karaoke covers)
        var artistScore = 0.0
        if (aNorm.isNotBlank()) {
            val aw = normalizeCatalogTokens(aNorm)
            val caw = normalizeCatalogTokens(caNorm)
            val overlap = if (aw.isNotEmpty() && caw.isNotEmpty()) aw.intersect(caw).size else 0
            if (caNorm == aNorm) {
                artistScore = 8.0
            } else if (caNorm.contains(aNorm) || aNorm.contains(caNorm)) {
                artistScore = 6.0
            } else if (overlap > 0 && overlap.toDouble() / aw.size.toDouble() >= 0.5) {
                artistScore = 4.0
            } else {
                return Double.NEGATIVE_INFINITY
            }
        }

        var score = artistScore
        if (cNorm == tNorm) score += 7.0
        else if (cNorm.startsWith("$tNorm ") || cNorm.startsWith("$tNorm(") || cNorm.startsWith("$tNorm[")) score += 3.5
        else {
            val tw = normalizeCatalogTokens(tNorm)
            val cw = normalizeCatalogTokens(cNorm)
            if (tw.isNotEmpty() && cw.isNotEmpty()) {
                val jacc = tw.intersect(cw).size.toDouble() / tw.union(cw).size.toDouble()
                if (jacc < 0.35) return Double.NEGATIVE_INFINITY
                score += 4.5 * jacc
            }
        }

        if (targetAlbum.isNotBlank() && candAlbum.equals(targetAlbum, ignoreCase = true)) {
            score += 3.5
        }

        // Penalize alternate versions/compilations unless explicitly requested
        val variantWords = listOf(
            "acoustic", "live", "remix", "karaoke", "instrumental",
            "cover", "sped up", "slowed", "tribute", "commentary", "radio edit",
        )
        for (vw in variantWords) {
            if ((cNorm.contains(vw) || candAlbum.lowercase().contains(vw)) && !tNorm.contains(vw)) {
                score -= 4.5
            }
        }
        val albLower = candAlbum.lowercase()
        if (albLower.endsWith(" - ep") || albLower.endsWith(" - single") || albLower.contains("greatest hits") || albLower.contains("best of")) {
            score -= 0.75
        }
        return score
    }

    private fun queryBestItunesTrack(artist: String, title: String, albumHint: String): Pair<DownloadTagMetadata, Double>? {
        val term = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (term.isBlank()) return null
        val root = getJson("https://itunes.apple.com/search?term=${enc(term)}&entity=song&limit=25") ?: return null
        val results = root["results"]?.jsonArray?.mapNotNull { it as? JsonObject } ?: return null
        if (results.isEmpty()) return null

        val scored = results.map { obj ->
            val sc = scoreCatalogCandidate(
                candTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                candArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                candAlbum = obj["collectionName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                targetTitle = title,
                targetArtist = artist,
                targetAlbum = albumHint,
            )
            obj to sc
        }.filter { it.second > 5.0 }

        val (best, bestScore) = scored.maxByOrNull { it.second } ?: return null

        val art = best["artworkUrl100"]?.jsonPrimitive?.contentOrNull
            ?.replace("100x100bb.jpg", "600x600bb.jpg")
            ?.replace("100x100.jpg", "600x600.jpg")
            .orEmpty()
        val releaseYear = best["releaseDate"]?.jsonPrimitive?.contentOrNull?.take(4)
            ?.takeIf { Regex("^\\d{4}$").matches(it) }.orEmpty()
        val durMs = best["trackTimeMillis"]?.jsonPrimitive?.longOrNull ?: 0L

        return DownloadTagMetadata(
            title = best["trackName"]?.jsonPrimitive?.contentOrNull ?: title,
            artist = best["artistName"]?.jsonPrimitive?.contentOrNull ?: artist,
            album = best["collectionName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            albumArtist = best["collectionArtistName"]?.jsonPrimitive?.contentOrNull
                ?: best["artistName"]?.jsonPrimitive?.contentOrNull ?: artist,
            genre = best["primaryGenreName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            year = releaseYear,
            trackNumber = best["trackNumber"]?.jsonPrimitive?.intOrNull,
            trackCount = best["trackCount"]?.jsonPrimitive?.intOrNull,
            durationSecs = durMs / 1000L,
            artworkUrl = art,
        ) to bestScore
    }

    private fun queryBestDeezerTrack(artist: String, title: String, albumHint: String): Pair<DownloadTagMetadata, Double>? {
        val term = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (term.isBlank()) return null
        val root = getJson("https://api.deezer.com/search?q=${enc(term)}&limit=15") ?: return null
        val items = root["data"]?.jsonArray?.mapNotNull { it as? JsonObject } ?: return null
        if (items.isEmpty()) return null

        val scored = items.map { obj ->
            val sc = scoreCatalogCandidate(
                candTitle = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                candArtist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(),
                candAlbum = obj["album"]?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty(),
                targetTitle = title,
                targetArtist = artist,
                targetAlbum = albumHint,
            )
            obj to sc
        }.filter { it.second > 5.0 }

        val (best, bestScore) = scored.maxByOrNull { it.second } ?: return null

        val albObj = best["album"]?.jsonObject
        val albumId = albObj?.get("id")?.jsonPrimitive?.longOrNull
        val trackId = best["id"]?.jsonPrimitive?.longOrNull
        val art = albObj?.get("cover_xl")?.jsonPrimitive?.contentOrNull
            ?: albObj?.get("cover_big")?.jsonPrimitive?.contentOrNull
            ?: albObj?.get("cover_medium")?.jsonPrimitive?.contentOrNull
            ?: ""

        // Enrich release year, genre, trackCount from Deezer album endpoint when available
        var year = ""
        var genre = ""
        var trackCount: Int? = null
        var trackNum: Int? = null
        if (albumId != null) {
            val fullAlb = getJson("https://api.deezer.com/album/$albumId")
            year = fullAlb?.get("release_date")?.jsonPrimitive?.contentOrNull?.take(4)
                ?.takeIf { Regex("^\\d{4}$").matches(it) }.orEmpty()
            genre = fullAlb?.get("genres")?.jsonObject?.get("data")?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            trackCount = fullAlb?.get("nb_tracks")?.jsonPrimitive?.intOrNull
        }
        if (trackId != null) {
            val fullTrack = getJson("https://api.deezer.com/track/$trackId")
            trackNum = fullTrack?.get("track_position")?.jsonPrimitive?.intOrNull
        }

        return DownloadTagMetadata(
            title = best["title"]?.jsonPrimitive?.contentOrNull ?: title,
            artist = best["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: artist,
            album = albObj?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty(),
            albumArtist = best["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: artist,
            genre = genre,
            year = year,
            trackNumber = trackNum,
            trackCount = trackCount,
            durationSecs = best["duration"]?.jsonPrimitive?.longOrNull ?: 0L,
            artworkUrl = art,
        ) to bestScore
    }

    suspend fun fetchArtistProfile(artistName: String, apiKey: String): Triple<String, List<Song>, List<AlbumSummary>> =
        withContext(Dispatchers.IO) {
            val k = effectiveLastFmKey(apiKey)
            val infoDeferred = async {
                getJson("https://ws.audioscrobbler.com/2.0/?method=artist.getinfo&artist=${enc(artistName)}&api_key=$k&format=json")
            }
            val tracksDeferred = async {
                getJson("https://ws.audioscrobbler.com/2.0/?method=artist.gettoptracks&artist=${enc(artistName)}&api_key=$k&format=json&limit=25")
            }
            val albumsDeferred = async {
                getJson("https://ws.audioscrobbler.com/2.0/?method=artist.gettopalbums&artist=${enc(artistName)}&api_key=$k&format=json&limit=16")
            }

            val bio = infoDeferred.await()
                ?.get("artist")?.jsonObject
                ?.get("bio")?.jsonObject
                ?.get("summary")?.jsonPrimitive?.contentOrNull
                ?.substringBefore("<a ")
                ?.trim()
                .orEmpty()

            val tracks = parseLastFmTracks(
                tracksDeferred.await()?.get("toptracks")?.jsonObject?.get("track")?.jsonArray,
            )

            val albums = albumsDeferred.await()
                ?.get("topalbums")?.jsonObject
                ?.get("album")?.jsonArray
                ?.mapNotNull { el ->
                    val obj = el.jsonObject
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty() || name.equals("(null)", true)) return@mapNotNull null
                    AlbumSummary(
                        id = "$artistName|$name",
                        name = name,
                        artist = artistName,
                        artworkUrl = extractLastFmImage(obj["image"]?.jsonArray),
                    )
                }
                ?: emptyList()

            if (tracks.isNotEmpty() || albums.isNotEmpty()) {
                return@withContext Triple(bio, tracks, albums)
            }

            // Keyless Deezer Artist profile fallback (top tracks + discography)
            val dzArtist = getJson("https://api.deezer.com/search/artist?q=${enc(artistName)}&limit=1")
                ?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
            val artistId = dzArtist?.get("id")?.jsonPrimitive?.longOrNull
            if (artistId != null) {
                val topDef = async { getJson("https://api.deezer.com/artist/$artistId/top?limit=25") }
                val albDef = async { getJson("https://api.deezer.com/artist/$artistId/albums?limit=16") }
                val dzTracks = parseDeezerTrackList(topDef.await()?.get("data")?.jsonArray)
                val dzAlbums = albDef.await()?.get("data")?.jsonArray?.mapNotNull { el ->
                    val o = el.jsonObject
                    val name = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty()) return@mapNotNull null
                    val art = o["cover_big"]?.jsonPrimitive?.contentOrNull
                        ?: o["cover_medium"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val year = o["release_date"]?.jsonPrimitive?.contentOrNull?.take(4).orEmpty()
                    AlbumSummary(id = "$artistName|$name", name = name, artist = artistName, artworkUrl = art, year = year)
                } ?: emptyList()
                return@withContext Triple(bio, dzTracks, dzAlbums)
            }

            Triple(bio, tracks, albums)
        }

    suspend fun fetchAlbumTracks(artist: String, albumName: String, apiKey: String): Pair<String, List<Song>> =
        withContext(Dispatchers.IO) {
            val k = effectiveLastFmKey(apiKey)
            val root = getJson("https://ws.audioscrobbler.com/2.0/?method=album.getinfo&artist=${enc(artist)}&album=${enc(albumName)}&api_key=$k&format=json")
            val alb = root?.get("album")?.jsonObject
            val art = extractLastFmImage(alb?.get("image")?.jsonArray)
                .ifEmpty { resolveArtwork(artist, albumName) }
            val rawTracks = alb?.get("tracks")?.jsonObject?.get("track")
            val trackObjs = when (rawTracks) {
                is JsonArray -> rawTracks.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(rawTracks)
                else -> emptyList()
            }
            val songs = trackObjs.mapIndexedNotNull { idx, obj ->
                val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isEmpty()) return@mapIndexedNotNull null
                val dur = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                Song(
                    id = trackKey(artist, title),
                    title = title,
                    artist = artist,
                    album = albumName,
                    artworkUrl = art,
                    durationSecs = dur,
                    trackNumber = idx + 1,
                )
            }
            if (songs.isNotEmpty()) {
                return@withContext Pair(art, songs)
            }
            // Keyless Deezer album tracklist fallback before YouTube search
            val dzSearch = getJson("https://api.deezer.com/search/album?q=${enc("$artist $albumName")}&limit=3")
            val dzAlbumId = dzSearch?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("id")?.jsonPrimitive?.longOrNull
            if (dzAlbumId != null) {
                val dzAlb = getJson("https://api.deezer.com/album/$dzAlbumId")
                val dzArt = dzAlb?.get("cover_xl")?.jsonPrimitive?.contentOrNull
                    ?: dzAlb?.get("cover_big")?.jsonPrimitive?.contentOrNull
                    ?: art
                val dzTracks = dzAlb?.get("tracks")?.jsonObject?.get("data")?.jsonArray
                    ?.mapIndexedNotNull { idx, el ->
                        val o = el.jsonObject
                        val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (title.isEmpty()) return@mapIndexedNotNull null
                        val tArtist = o["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: artist
                        Song(
                            id = trackKey(tArtist, title),
                            title = title,
                            artist = tArtist,
                            album = albumName,
                            artworkUrl = dzArt,
                            durationSecs = o["duration"]?.jsonPrimitive?.longOrNull ?: 0L,
                            trackNumber = idx + 1,
                        )
                    } ?: emptyList()
                if (dzTracks.isNotEmpty()) return@withContext Pair(dzArt, dzTracks)
            }
            // Final fallback via YouTube Music search
            val ytSongs = ytExtractor.searchTracks("$artist $albumName", limit = 15)
            Pair(art.ifEmpty { ytSongs.firstOrNull()?.artworkUrl.orEmpty() }, ytSongs)
        }

    // ---------- Synced Lyrics (LRCLIB + lyrics.ovh) ----------

    suspend fun fetchLyrics(artist: String, title: String, durationSecs: Long = 0L): LyricsPayload =
        withContext(Dispatchers.IO) {
            // 1. LRCLIB exact match
            val exactUrl = buildString {
                append("https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}")
                if (durationSecs > 0L) append("&duration=$durationSecs")
            }
            parseLrcLibObject(getJson(exactUrl))?.let { return@withContext it }

            // 2. LRCLIB search fallback
            val searchReq = Request.Builder()
                .url("https://lrclib.net/api/search?q=${enc("$artist $title")}")
                .header("User-Agent", "SpotDL-Android/1.0")
                .build()
            try {
                http.newCall(searchReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = json.parseToJsonElement(resp.body?.string() ?: "[]").jsonArray
                        for (el in arr.take(5)) {
                            parseLrcLibObject(el as? JsonObject)?.let { return@withContext it }
                        }
                    }
                }
            } catch (_: Exception) {
                // continue to fallback
            }

            // 3. lyrics.ovh plain lyrics fallback
            val ovh = getJson("https://api.lyrics.ovh/v1/${enc(artist)}/${enc(title)}")
            val ovhText = ovh?.get("lyrics")?.jsonPrimitive?.contentOrNull?.trim()
            if (!ovhText.isNullOrEmpty()) {
                return@withContext LyricsPayload(source = "lyrics.ovh", plain = ovhText)
            }

            throw IllegalStateException("No lyrics found for \"$title\"")
        }

    private fun parseLrcLibObject(obj: JsonObject?): LyricsPayload? {
        if (obj == null) return null
        val syncedRaw = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val plainRaw = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (syncedRaw.isEmpty() && plainRaw.isEmpty()) return null
        val parsed = if (syncedRaw.isNotEmpty()) parseLrc(syncedRaw) else emptyList()
        val plain = plainRaw.ifEmpty { parsed.joinToString("\n") { it.text } }
        return LyricsPayload(source = "LRCLIB", plain = plain, synced = parsed)
    }

    private fun parseLrc(raw: String): List<LyricLine> {
        val tagRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]")
        val lines = mutableListOf<LyricLine>()
        for (line in raw.lines()) {
            val matches = tagRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val text = line.replace(tagRegex, "").trim()
            if (text.isEmpty()) continue
            for (m in matches) {
                val mins = m.groupValues[1].toLongOrNull() ?: 0L
                val secs = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val millis = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                lines.add(LyricLine(timeMs = mins * 60_000L + secs * 1_000L + millis, text = text))
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    // ---------- Unified Search + Spotify URL Resolver ----------

    fun parseSpotifyLink(query: String): Pair<String, String>? {
        val q = query.trim()
        if (q.startsWith("playlist:")) {
            return "playlist" to q.removePrefix("playlist:").trim()
        }
        if (q.startsWith("spotify:")) {
            val parts = q.split(":")
            if (parts.size >= 3 && parts[1] in setOf("track", "album", "playlist", "artist")) {
                return parts[1] to parts[2]
            }
        }
        val m = Regex("open\\.spotify\\.com/(track|album|playlist|artist)/([A-Za-z0-9]+)").find(q)
        if (m != null) {
            return m.groupValues[1] to m.groupValues[2]
        }
        return null
    }

    suspend fun searchCatalog(
        query: String,
        spotifyClientId: String,
        spotifyClientSecret: String,
    ): SearchResults = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext SearchResults()

        // 1. Check for Spotify URL / URI
        parseSpotifyLink(trimmed)?.let { (kind, id) ->
            resolveSpotifyEntity(kind, id, spotifyClientId, spotifyClientSecret)?.let {
                return@withContext it
            }
        }

        // 2. If Spotify credentials are configured, search Spotify Web API first
        if (spotifyClientId.isNotBlank() && spotifyClientSecret.isNotBlank()) {
            getSpotifyToken(spotifyClientId, spotifyClientSecret)?.let { token ->
                searchSpotifyApi(trimmed, token)?.let { return@withContext it }
            }
        }

        // 3. Default zero-key search via YouTube Music InnerTube (concurrent tracks/albums/artists)
        val tracksDef = async { ytExtractor.searchTracks(trimmed, 20) }
        val albumsDef = async { ytExtractor.searchAlbums(trimmed, 10) }
        val artistsDef = async { ytExtractor.searchArtists(trimmed, 10) }
        SearchResults(
            tracks = tracksDef.await(),
            albums = albumsDef.await(),
            artists = artistsDef.await(),
        )
    }

    suspend fun resolveSpotifyPlaylist(
        url: String,
        spotifyClientId: String,
        spotifyClientSecret: String,
    ): Playlist = withContext(Dispatchers.IO) {
        val (kind, id) = parseSpotifyLink(url)
            ?: throw IllegalArgumentException("Paste a valid Spotify playlist or album URL")
        val res = resolveSpotifyEntity(kind, id, spotifyClientId, spotifyClientSecret)
            ?: throw IllegalStateException("Could not load Spotify $kind ($id)")
        res.importedPlaylist
            ?: res.importedAlbum?.let { (alb, tracks) ->
                Playlist(
                    id = "pl_${System.currentTimeMillis()}",
                    name = alb.name,
                    tracks = tracks,
                    customImage = alb.artworkUrl.ifBlank { null },
                )
            }
            ?: if (res.tracks.isNotEmpty()) {
                Playlist(
                    id = "pl_${System.currentTimeMillis()}",
                    name = res.tracks.first().title,
                    tracks = res.tracks,
                    customImage = res.tracks.first().artworkUrl.ifBlank { null },
                )
            } else {
                throw IllegalStateException("No tracks found in Spotify link")
            }
    }

    private fun getSpotifyToken(clientId: String, clientSecret: String): String? {
        val key = "$clientId:$clientSecret"
        val cached = spotifyToken
        if (cached != null && spotifyTokenKey == key && System.currentTimeMillis() < cached.second) {
            return cached.first
        }
        val basic = Base64.encodeToString(key.toByteArray(), Base64.NO_WRAP)
        val req = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .header("Authorization", "Basic $basic")
            .post(FormBody.Builder().add("grant_type", "client_credentials").build())
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = json.parseToJsonElement(resp.body?.string() ?: return null).jsonObject
                val token = obj["access_token"]?.jsonPrimitive?.contentOrNull ?: return null
                val expiresIn = (obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L) - 60L
                spotifyTokenKey = key
                spotifyToken = token to (System.currentTimeMillis() + expiresIn * 1000L)
                token
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun searchSpotifyApi(query: String, token: String): SearchResults? {
        val root = getJson(
            "https://api.spotify.com/v1/search?q=${enc(query)}&type=track,album,artist&limit=15",
            headers = mapOf("Authorization" to "Bearer $token"),
        ) ?: return null

        val tracks = root["tracks"]?.jsonObject?.get("items")?.jsonArray
            ?.mapNotNull { parseSpotifyTrack(it.jsonObject) } ?: emptyList()
        val albums = root["albums"]?.jsonObject?.get("items")?.jsonArray?.mapNotNull { el ->
            val o = el.jsonObject
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            AlbumSummary(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: name,
                name = name,
                artist = o["artists"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(),
                artworkUrl = bestSpotifyImg(o["images"]?.jsonArray),
                year = o["release_date"]?.jsonPrimitive?.contentOrNull?.take(4).orEmpty(),
                spotifyUrl = o["external_urls"]?.jsonObject?.get("spotify")?.jsonPrimitive?.contentOrNull,
            )
        } ?: emptyList()
        val artists = root["artists"]?.jsonObject?.get("items")?.jsonArray?.mapNotNull { el ->
            val o = el.jsonObject
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ArtistSummary(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: name,
                name = name,
                artworkUrl = bestSpotifyImg(o["images"]?.jsonArray),
                spotifyUrl = o["external_urls"]?.jsonObject?.get("spotify")?.jsonPrimitive?.contentOrNull,
            )
        } ?: emptyList()

        return SearchResults(tracks = tracks, albums = albums, artists = artists)
    }

    private fun resolveSpotifyEntity(
        kind: String,
        id: String,
        clientId: String,
        clientSecret: String,
    ): SearchResults? {
        // Official API when configured
        if (clientId.isNotBlank() && clientSecret.isNotBlank()) {
            getSpotifyToken(clientId, clientSecret)?.let { token ->
                val headers = mapOf("Authorization" to "Bearer $token")
                when (kind) {
                    "track" -> {
                        val obj = getJson("https://api.spotify.com/v1/tracks/$id", headers)
                        val song = obj?.let { parseSpotifyTrack(it) }
                        if (song != null) return SearchResults(tracks = listOf(song))
                    }
                    "album" -> {
                        val obj = getJson("https://api.spotify.com/v1/albums/$id", headers) ?: return@let
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val artist = obj["artists"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val art = bestSpotifyImg(obj["images"]?.jsonArray)
                        val tracks = obj["tracks"]?.jsonObject?.get("items")?.jsonArray
                            ?.mapNotNull { parseSpotifyTrack(it.jsonObject, name, art) } ?: emptyList()
                        return SearchResults(
                            tracks = tracks,
                            importedAlbum = AlbumSummary(id = id, name = name, artist = artist, artworkUrl = art) to tracks,
                        )
                    }
                    "playlist" -> {
                        val obj = getJson("https://api.spotify.com/v1/playlists/$id", headers) ?: return@let
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Spotify Playlist"
                        val art = bestSpotifyImg(obj["images"]?.jsonArray)
                        val tracks = obj["tracks"]?.jsonObject?.get("items")?.jsonArray
                            ?.mapNotNull { it.jsonObject["track"] as? JsonObject }
                            ?.mapNotNull { parseSpotifyTrack(it) } ?: emptyList()
                        return SearchResults(
                            tracks = tracks,
                            importedPlaylist = Playlist(
                                id = "pl_${System.currentTimeMillis()}",
                                name = name,
                                tracks = tracks,
                                customImage = art.ifBlank { null },
                            ),
                        )
                    }
                }
            }
        }

        // Keyless fallback via Spotify public embed page (__NEXT_DATA__)
        return fetchSpotifyEmbed(kind, id)
    }

    private fun fetchSpotifyEmbed(kind: String, id: String): SearchResults? {
        val req = Request.Builder()
            .url("https://open.spotify.com/embed/$kind/$id")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .build()
        val html = try {
            http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        } catch (_: Exception) {
            null
        } ?: return null

        val marker = """id="__NEXT_DATA__" type="application/json">"""
        val start = html.indexOf(marker).takeIf { it >= 0 }?.plus(marker.length) ?: return null
        val end = html.indexOf("</script>", start).takeIf { it > start } ?: return null
        val root = try {
            json.parseToJsonElement(html.substring(start, end)).jsonObject
        } catch (_: Exception) {
            return null
        }

        val entity = root["props"]?.jsonObject
            ?.get("pageProps")?.jsonObject
            ?.get("state")?.jsonObject
            ?.get("data")?.jsonObject
            ?.get("entity")?.jsonObject
            ?: return null

        val name = entity["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val cover = entity["visualIdentity"]?.jsonObject?.get("image")?.jsonArray
            ?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            ?: entity["coverArt"]?.jsonObject?.get("sources")?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            ?: ""

        if (kind == "track") {
            val artist = entity["artists"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val dur = (entity["duration"]?.jsonPrimitive?.longOrNull ?: 0L) / 1000L
            return SearchResults(
                tracks = listOf(
                    Song(
                        id = id,
                        title = name,
                        artist = artist,
                        artworkUrl = cover,
                        durationSecs = dur,
                        spotifyUrl = "https://open.spotify.com/track/$id",
                    ),
                ),
            )
        }

        val list = entity["trackList"]?.jsonArray ?: return null
        val tracks = list.mapIndexedNotNull { idx, el ->
            val o = el.jsonObject
            val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val artist = o["subtitle"]?.jsonPrimitive?.contentOrNull?.split(",")?.firstOrNull()?.trim().orEmpty()
            if (title.isEmpty()) return@mapIndexedNotNull null
            val dur = (o["duration"]?.jsonPrimitive?.longOrNull ?: 0L) / 1000L
            // Only albums share one cover across all tracks; playlists must NEVER stamp the
            // playlist cover image onto individual tracks (per-track album art is resolved cleanly).
            val trackArt = if (kind == "album") cover else ""
            Song(
                id = trackKey(artist, title),
                title = title,
                artist = artist,
                album = if (kind == "album") name else "",
                artworkUrl = trackArt,
                durationSecs = dur,
                trackNumber = idx + 1,
            )
        }

        return if (kind == "album") {
            val artist = entity["subtitle"]?.jsonPrimitive?.contentOrNull.orEmpty()
            SearchResults(
                tracks = tracks,
                importedAlbum = AlbumSummary(id = id, name = name, artist = artist, artworkUrl = cover) to tracks,
            )
        } else {
            SearchResults(
                tracks = tracks,
                importedPlaylist = Playlist(
                    id = "pl_${System.currentTimeMillis()}",
                    name = name.ifBlank { "Imported Playlist" },
                    tracks = tracks,
                    customImage = cover.ifBlank { null },
                ),
            )
        }
    }

    private fun bestSpotifyImg(images: JsonArray?): String {
        if (images == null) return ""
        return images.maxByOrNull {
            val o = it.jsonObject
            (o["width"]?.jsonPrimitive?.intOrNull ?: 0) * (o["height"]?.jsonPrimitive?.intOrNull ?: 0)
        }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    private fun parseSpotifyTrack(
        obj: JsonObject,
        albumOverride: String? = null,
        imageOverride: String? = null,
    ): Song? {
        val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty()) return null
        val artist = obj["artists"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val albumObj = obj["album"] as? JsonObject
        val album = albumOverride ?: albumObj?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
        val img = imageOverride?.takeIf { it.isNotBlank() } ?: bestSpotifyImg(albumObj?.get("images")?.jsonArray)
        val durSecs = ((obj["duration_ms"]?.jsonPrimitive?.doubleOrNull ?: 0.0) / 1000.0).toLong()
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: trackKey(artist, title)
        return Song(
            id = id,
            title = title,
            artist = artist,
            album = album,
            artworkUrl = img,
            durationSecs = durSecs,
            spotifyUrl = obj["external_urls"]?.jsonObject?.get("spotify")?.jsonPrimitive?.contentOrNull,
            trackNumber = obj["track_number"]?.jsonPrimitive?.intOrNull,
        )
    }
}
