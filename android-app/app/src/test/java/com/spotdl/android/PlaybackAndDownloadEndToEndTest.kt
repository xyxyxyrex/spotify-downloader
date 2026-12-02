package com.spotdl.android

import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.isUsableArtworkUrl
import com.spotdl.android.data.network.MusicMetadataApi
import com.spotdl.android.data.network.YouTubeExtractor
import com.spotdl.android.data.storage.Mp4MetadataTagger
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class PlaybackAndDownloadEndToEndTest {

    @Test
    fun verifyStreamingExtractionDownloadAndMp4Metadata() = runBlocking {
        val yt = YouTubeExtractor()
        val api = MusicMetadataApi(yt.httpClient, yt)

        val testSongs = listOf(
            Song(title = "Creep", artist = "Radiohead"),
            Song(title = "About You", artist = "The 1975"),
            Song(title = "Earrings", artist = "Malcolm Todd"),
        )

        for (song in testSongs) {
            val videoId = yt.resolveVideoId(
                query = "${song.title} ${song.artist}",
                title = song.title,
                artist = song.artist,
            )
            assertEquals("VideoId should be 11 chars for ${song.title}", 11, videoId.length)

            val extracted = yt.extractAudioStream(videoId)
            println("STREAM OK [${song.artist} - ${song.title}]: id=$videoId ext=${extracted.extension} clen=${extracted.contentLength} bitrate=${extracted.bitrate}")
            assertTrue("Content length should be > 1MB for ${song.title}", extracted.contentLength > 1_000_000L)

            // Verify start, middle, and tail Range reads (exact ChunkedYouTubeHttpDataSource access pattern!)
            val probes = listOf(
                0L to 65_535L,
                (extracted.contentLength / 2L) to ((extracted.contentLength / 2L) + 65_535L),
                (extracted.contentLength - 32_768L) to (extracted.contentLength - 1L),
            )
            for ((start, end) in probes) {
                val req = Request.Builder()
                    .url(extracted.url)
                    .header("User-Agent", extracted.userAgent)
                    .header("Range", "bytes=$start-$end")
                    .get()
                    .build()
                yt.httpClient.newCall(req).execute().use { resp ->
                    assertTrue(
                        "Range $start-$end for ${song.title} failed with HTTP ${resp.code}",
                        resp.code == 206 || resp.code == 200,
                    )
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    assertTrue("Expected bytes for range $start-$end", bytes.size >= 16_384)
                }
            }

            // Verify rich canonical metadata enrichment
            val rich = api.fetchRichDownloadMetadata(song, "")
            println(
                "META OK [${song.artist} - ${song.title}]: album='${rich.album}' albumArtist='${rich.albumArtist}' genre='${rich.genre}' year='${rich.year}' trkn=${rich.trackNumber}/${rich.trackCount} art='${rich.artworkUrl}'",
            )
            assertTrue("Album should be resolved for ${song.title}", rich.album.isNotBlank())
            assertTrue("Year should be 4 digits for ${song.title}", Regex("^\\d{4}$").matches(rich.year))
            assertTrue("Genre should be resolved for ${song.title}", rich.genre.isNotBlank())
            assertTrue("Artwork URL should be usable for ${song.title}", isUsableArtworkUrl(rich.artworkUrl))
        }

        // Full chunked download + real Kotlin Mp4MetadataTagger test on "Creep - Radiohead"
        val creep = Song(title = "Creep", artist = "Radiohead")
        val vid = yt.resolveVideoId("Creep Radiohead", creep.title, creep.artist)
        val ext = yt.extractAudioStream(vid)
        val rich = api.fetchRichDownloadMetadata(creep, "")
        assertTrue(
            "Creep should resolve to Pablo Honey (not Creep Acoustic EP), got '${rich.album}'",
            rich.album.contains("Pablo Honey", ignoreCase = true),
        )

        val outFile = File.createTempFile("spotdl_creep_tagged_", ".m4a")
        outFile.deleteOnExit()

        val chunkSize = 2L * 1024L * 1024L
        var offset = 0L
        FileOutputStream(outFile).use { fos ->
            val buf = ByteArray(64 * 1024)
            while (offset < ext.contentLength) {
                val end = (offset + chunkSize - 1L).coerceAtMost(ext.contentLength - 1L)
                val req = Request.Builder()
                    .url(ext.url)
                    .header("User-Agent", ext.userAgent)
                    .header("Range", "bytes=$offset-$end")
                    .get()
                    .build()
                yt.httpClient.newCall(req).execute().use { resp ->
                    assertTrue("Download chunk failed with HTTP ${resp.code}", resp.isSuccessful)
                    val input = resp.body!!.byteStream()
                    var n = input.read(buf)
                    while (n >= 0) {
                        fos.write(buf, 0, n)
                        offset += n
                        n = input.read(buf)
                    }
                }
            }
        }
        assertEquals("Downloaded file size should match Content-Length", ext.contentLength, outFile.length())

        val coverBytes = yt.httpClient.newCall(
            Request.Builder().url(rich.artworkUrl).header("User-Agent", "SpotDL-Android/1.0").get().build(),
        ).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
        assertTrue("Cover art bytes should download cleanly", (coverBytes?.size ?: 0) > 5_000)

        val tagged = Mp4MetadataTagger.embedM4aTags(
            file = outFile,
            title = creep.title,
            artist = creep.artist,
            album = rich.album,
            albumArtist = rich.albumArtist,
            genre = rich.genre,
            year = rich.year,
            trackNumber = rich.trackNumber,
            trackCount = rich.trackCount,
            coverBytes = coverBytes,
        )
        assertTrue("Mp4MetadataTagger.embedM4aTags must succeed", tagged)
        assertTrue("Tagged M4A should be larger than raw stream due to embedded cover art", outFile.length() > ext.contentLength)
        println("FULL KOTLIN DOWNLOAD + TAGGER OK: ${outFile.absolutePath} (${outFile.length()} bytes)")
    }
}
