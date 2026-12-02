package com.spotdl.android.data.download

import android.content.Context
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.isUsableArtworkUrl
import com.spotdl.android.data.model.sanitizeFilename
import com.spotdl.android.data.network.MusicMetadataApi
import com.spotdl.android.data.network.YouTubeExtractor
import com.spotdl.android.data.storage.LocalStore
import com.spotdl.android.data.storage.Mp4MetadataTagger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

class TrackDownloader(
    private val context: Context,
    private val ytExtractor: YouTubeExtractor,
    private val metadataApi: MusicMetadataApi,
    private val localStore: LocalStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(2)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _tasks = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTaskState>> = _tasks.asStateFlow()

    fun isDownloading(key: String): Boolean = activeJobs[key]?.isActive == true

    fun enqueue(song: Song, lastFmApiKey: String = ""): Boolean {
        val key = song.key
        if (localStore.getDownloadedPath(key) != null) return false
        if (activeJobs[key]?.isActive == true) return false

        updateTask(
            DownloadTaskState(
                key = key,
                song = song,
                progress = 0.02f,
                status = "Queued",
            ),
        )

        val job = scope.launch {
            try {
                semaphore.withPermit {
                    performDownload(song, lastFmApiKey)
                }
            } catch (e: Exception) {
                updateTask(
                    DownloadTaskState(
                        key = key,
                        song = song,
                        progress = 0f,
                        status = "Failed",
                        error = e.message ?: "Download failed",
                    ),
                )
            } finally {
                activeJobs.remove(key)
            }
        }
        activeJobs[key] = job
        return true
    }

    fun enqueueBatch(songs: List<Song>, lastFmApiKey: String = ""): Int {
        var started = 0
        for (song in songs) {
            if (enqueue(song, lastFmApiKey)) started++
        }
        return started
    }

    fun dismissTask(key: String) {
        activeJobs.remove(key)?.cancel()
        _tasks.update { it - key }
    }

    private fun updateTask(state: DownloadTaskState) {
        _tasks.update { it + (state.key to state) }
    }

    private suspend fun performDownload(song: Song, lastFmApiKey: String) = withContext(Dispatchers.IO) {
        val key = song.key
        updateTask(DownloadTaskState(key, song, 0.06f, "Resolving audio & metadata..."))

        // Fetch canonical metadata (album, album artist, genre, year, track #/total, cover art)
        // in parallel with YouTube audio extraction so embedded MP4 tags are complete & fast!
        val metaDef = async {
            runCatching { metadataApi.fetchRichDownloadMetadata(song, lastFmApiKey) }.getOrNull()
        }

        val videoId = song.videoId?.takeIf { it.isNotBlank() }
            ?: ytExtractor.resolveVideoId(
                query = "${song.title} ${song.artist}",
                title = song.title,
                artist = song.artist,
                durationSecs = song.durationSecs,
            )

        updateTask(DownloadTaskState(key, song, 0.12f, "Extracting stream..."))
        val extracted = ytExtractor.extractAudioStream(videoId)

        val safeBase = sanitizeFilename("${song.artist} - ${song.title}")
        val ext = extracted.extension.ifBlank { "m4a" }
        val finalFile = File(localStore.downloadsDir, "$safeBase.$ext")
        val partFile = File(localStore.downloadsDir, "$safeBase.$ext.part")

        updateTask(DownloadTaskState(key, song, 0.16f, "Downloading..."))

        val totalExpected = extracted.contentLength
        downloadChunked(
            url = extracted.url,
            userAgent = extracted.userAgent,
            totalLength = totalExpected,
            destFile = partFile,
        ) { downloadedBytes, knownTotal ->
            val ratio = if (knownTotal > 0L) {
                (downloadedBytes.toFloat() / knownTotal.toFloat()).coerceIn(0f, 1f)
            } else {
                0.5f
            }
            val uiProgress = 0.16f + ratio * 0.72f
            val pct = (ratio * 100).toInt()
            updateTask(
                DownloadTaskState(
                    key = key,
                    song = song,
                    progress = uiProgress,
                    status = if (knownTotal > 0L) "Downloading $pct%" else "Downloading...",
                ),
            )
        }

        if (!partFile.isFile || partFile.length() < 4096L) {
            partFile.delete()
            throw IllegalStateException("Downloaded file was empty or incomplete")
        }
        if (totalExpected > 0L && partFile.length() < (totalExpected * 95L) / 100L) {
            partFile.delete()
            throw IllegalStateException("Download interrupted before completion")
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }

        val richMeta = metaDef.await()
        val albumName = richMeta?.album?.takeIf { it.isNotBlank() } ?: song.album
        val albumArtist = richMeta?.albumArtist?.takeIf { it.isNotBlank() } ?: song.artist
        val genre = richMeta?.genre.orEmpty()
        val year = richMeta?.year.orEmpty()
        val trackNumber = richMeta?.trackNumber ?: song.trackNumber
        val trackCount = richMeta?.trackCount
        val durationSecs = (richMeta?.durationSecs ?: 0L).takeIf { it > 0L } ?: song.durationSecs
        val artUrl = richMeta?.artworkUrl?.takeIf(::isUsableArtworkUrl) ?: song.artworkUrl

        // Embed full iTunes/MP4 metadata atoms + JPEG/PNG cover art directly into M4A container
        if (ext.equals("m4a", ignoreCase = true)) {
            updateTask(DownloadTaskState(key, song, 0.91f, "Embedding metadata & cover art..."))
            val coverBytes = if (isUsableArtworkUrl(artUrl)) fetchBytes(artUrl) else null
            Mp4MetadataTagger.embedM4aTags(
                file = finalFile,
                title = song.title,
                artist = song.artist,
                album = albumName,
                albumArtist = albumArtist,
                genre = genre,
                year = year,
                trackNumber = trackNumber,
                trackCount = trackCount,
                coverBytes = coverBytes,
            )
        }

        // Export tagged copy to public Music/SpotDL via Android MediaStore with full columns
        updateTask(DownloadTaskState(key, song, 0.96f, "Exporting to Music/SpotDL..."))
        Mp4MetadataTagger.exportToPublicMusic(
            context = context,
            srcFile = finalFile,
            title = song.title,
            artist = song.artist,
            album = albumName,
            year = year,
            trackNumber = trackNumber,
            durationSecs = durationSecs,
            mimeType = extracted.mimeType,
        )

        val record = DownloadedTrack(
            key = key,
            title = song.title,
            artist = song.artist,
            album = albumName,
            artworkUrl = artUrl,
            durationSecs = durationSecs,
            fileName = finalFile.name,
            filePath = finalFile.absolutePath,
            sizeBytes = finalFile.length(),
            downloadedAt = System.currentTimeMillis(),
        )
        localStore.registerDownload(record)

        updateTask(DownloadTaskState(key, song, 1f, "Saved offline"))
        delay(2200L)
        _tasks.update { it - key }
    }

    private fun downloadChunked(
        url: String,
        userAgent: String,
        totalLength: Long,
        destFile: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val chunkSize = 2L * 1024L * 1024L // 2MB chunks run at full unthrottled YouTube CDN speed
        FileOutputStream(destFile).use { out ->
            if (totalLength > 0L) {
                var offset = 0L
                val buffer = ByteArray(64 * 1024)
                while (offset < totalLength) {
                    val end = (offset + chunkSize - 1L).coerceAtMost(totalLength - 1L)
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", userAgent)
                        .header("Range", "bytes=$offset-$end")
                        .get()
                        .build()

                    ytExtractor.httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code} while downloading audio")
                        }
                        val body = resp.body ?: throw IllegalStateException("Empty download body")
                        var chunkBytes = 0L
                        body.byteStream().use { input ->
                            var read = input.read(buffer)
                            while (read >= 0) {
                                out.write(buffer, 0, read)
                                offset += read
                                chunkBytes += read
                                onProgress(offset, totalLength)
                                read = input.read(buffer)
                            }
                        }
                        if (chunkBytes == 0L) {
                            throw IllegalStateException("Unexpected EOF at byte $offset of $totalLength")
                        }
                    }
                }
            } else {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .get()
                    .build()
                ytExtractor.httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code} while downloading audio")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty download body")
                    val contentLen = body.contentLength()
                    var downloaded = 0L
                    val buffer = ByteArray(64 * 1024)
                    body.byteStream().use { input ->
                        var read = input.read(buffer)
                        while (read >= 0) {
                            out.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, contentLen)
                            read = input.read(buffer)
                        }
                    }
                }
            }
        }
    }

    private fun fetchBytes(url: String): ByteArray? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SpotDL-Android/1.0")
                .get()
                .build()
            ytExtractor.httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fixAllDownloadedMetadata(
        lastFmApiKey: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        val items = localStore.downloads.value.values.toList()
        if (items.isEmpty()) return@withContext 0
        var fixed = 0
        items.forEachIndexed { index, track ->
            onProgress(index + 1, items.size)
            val file = File(track.filePath)
            if (!file.isFile) return@forEachIndexed

            val rich = runCatching {
                metadataApi.fetchRichDownloadMetadata(track.toSong(), lastFmApiKey)
            }.getOrNull() ?: return@forEachIndexed

            val album = rich.album.ifBlank { track.album }
            val art = rich.artworkUrl.takeIf(::isUsableArtworkUrl) ?: track.artworkUrl
            val coverBytes = if (isUsableArtworkUrl(art)) fetchBytes(art) else null

            val tagged = Mp4MetadataTagger.embedM4aTags(
                file = file,
                title = track.title,
                artist = track.artist,
                album = album,
                albumArtist = rich.albumArtist.ifBlank { track.artist },
                genre = rich.genre,
                year = rich.year,
                trackNumber = rich.trackNumber,
                trackCount = rich.trackCount,
                coverBytes = coverBytes,
            )

            if (tagged) {
                Mp4MetadataTagger.exportToPublicMusic(
                    context = context,
                    srcFile = file,
                    title = track.title,
                    artist = track.artist,
                    album = album,
                    year = rich.year,
                    trackNumber = rich.trackNumber,
                    durationSecs = rich.durationSecs.takeIf { it > 0L } ?: track.durationSecs,
                    mimeType = "audio/mp4",
                )
            }

            if (tagged || art != track.artworkUrl || album != track.album) {
                localStore.registerDownload(
                    track.copy(
                        album = album,
                        artworkUrl = art,
                        durationSecs = rich.durationSecs.takeIf { it > 0L } ?: track.durationSecs,
                        sizeBytes = file.length(),
                    ),
                )
                fixed++
            }
        }
        fixed
    }
}
