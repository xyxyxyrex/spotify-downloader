package com.spotdl.android.data.storage

import android.content.Context
import com.spotdl.android.data.model.AppSettings
import com.spotdl.android.data.model.BackupPayload
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.LIKED_SONGS_ID
import com.spotdl.android.data.model.Playlist
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.TrackHistoryEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class LocalStore(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val downloadsDir: File = File(context.filesDir, "downloads").apply { mkdirs() }
    val audioCacheDir: File = File(context.cacheDir, "audio-cache").apply { mkdirs() }

    private val settingsFile = File(context.filesDir, "settings.json")
    private val playlistsFile = File(context.filesDir, "playlists.json")
    private val historyFile = File(context.filesDir, "history.json")
    private val downloadsFile = File(context.filesDir, "downloads_index.json")
    private val recentSearchesFile = File(context.filesDir, "recent_searches.json")

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _playlists = MutableStateFlow(ensureLikedPlaylist(readPlaylists()))
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _history = MutableStateFlow(readHistory())
    val history: StateFlow<Map<String, TrackHistoryEntry>> = _history.asStateFlow()

    private val _downloads = MutableStateFlow(readDownloads())
    val downloads: StateFlow<Map<String, DownloadedTrack>> = _downloads.asStateFlow()

    private val _recentSearches = MutableStateFlow(readRecentSearches())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private fun readSettings(): AppSettings =
        runCatching { json.decodeFromString<AppSettings>(settingsFile.readText()) }
            .getOrElse { AppSettings() }

    private fun readPlaylists(): List<Playlist> =
        runCatching { json.decodeFromString<List<Playlist>>(playlistsFile.readText()) }
            .getOrElse { emptyList() }

    private fun ensureLikedPlaylist(list: List<Playlist>): List<Playlist> {
        if (list.any { it.id == LIKED_SONGS_ID }) return list
        return listOf(Playlist(id = LIKED_SONGS_ID, name = "Liked Songs")) + list
    }

    private fun readHistory(): Map<String, TrackHistoryEntry> =
        runCatching { json.decodeFromString<Map<String, TrackHistoryEntry>>(historyFile.readText()) }
            .getOrElse { emptyMap() }

    private fun readDownloads(): Map<String, DownloadedTrack> {
        val raw = runCatching {
            json.decodeFromString<Map<String, DownloadedTrack>>(downloadsFile.readText())
        }.getOrElse { emptyMap() }
        return raw.filterValues { File(it.filePath).isFile }
    }

    private fun readRecentSearches(): List<String> =
        runCatching { json.decodeFromString<List<String>>(recentSearchesFile.readText()) }
            .getOrElse { emptyList() }

    private fun writeAtomic(file: File, content: String) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(file)) {
            file.writeText(content)
            tmp.delete()
        }
    }

    // ---------- Settings ----------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        writeAtomic(settingsFile, json.encodeToString(updated))
    }

    // ---------- Playlists & Likes ----------

    private fun savePlaylists(list: List<Playlist>) {
        val ensured = ensureLikedPlaylist(list)
        _playlists.value = ensured
        writeAtomic(playlistsFile, json.encodeToString(ensured))
    }

    fun isLiked(song: Song): Boolean =
        _playlists.value.firstOrNull { it.id == LIKED_SONGS_ID }
            ?.tracks?.any { it.key == song.key } == true

    fun toggleLike(song: Song): Boolean {
        val list = _playlists.value.toMutableList()
        val idx = list.indexOfFirst { it.id == LIKED_SONGS_ID }.takeIf { it >= 0 } ?: 0
        val liked = list[idx]
        val exists = liked.tracks.any { it.key == song.key }
        val updatedTracks = if (exists) {
            liked.tracks.filterNot { it.key == song.key }
        } else {
            listOf(song) + liked.tracks
        }
        list[idx] = liked.copy(tracks = updatedTracks)
        savePlaylists(list)
        return !exists
    }

    fun createPlaylist(name: String, tracks: List<Song> = emptyList(), image: String? = null): Playlist {
        val pl = Playlist(
            id = "pl_${System.currentTimeMillis()}_${(100..999).random()}",
            name = name.trim().ifEmpty { "New Playlist" },
            tracks = tracks,
            customImage = image,
        )
        savePlaylists(_playlists.value + pl)
        return pl
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        if (playlistId == LIKED_SONGS_ID || newName.isBlank()) return
        savePlaylists(_playlists.value.map {
            if (it.id == playlistId) it.copy(name = newName.trim()) else it
        })
    }

    fun deletePlaylist(playlistId: String) {
        if (playlistId == LIKED_SONGS_ID) return
        savePlaylists(_playlists.value.filterNot { it.id == playlistId })
    }

    fun addTrackToPlaylist(playlistId: String, song: Song) {
        savePlaylists(_playlists.value.map { pl ->
            if (pl.id == playlistId && pl.tracks.none { it.key == song.key }) {
                pl.copy(tracks = pl.tracks + song)
            } else {
                pl
            }
        })
    }

    fun removeTrackFromPlaylist(playlistId: String, trackKey: String) {
        savePlaylists(_playlists.value.map { pl ->
            if (pl.id == playlistId) {
                pl.copy(tracks = pl.tracks.filterNot { it.key == trackKey })
            } else {
                pl
            }
        })
    }

    /**
     * Repairs previously imported Spotify playlists (and history entries) where the playlist's
     * customImage was mistakenly stamped onto individual tracks instead of per-track album art.
     * Returns playlist IDs that now have tracks needing real album art resolution.
     */
    fun repairInheritedPlaylistArtwork(): Set<String> {
        val playlistCoverUrls = _playlists.value
            .mapNotNull { it.customImage?.trim()?.takeIf(String::isNotBlank) }
            .toSet()
        if (playlistCoverUrls.isEmpty()) return emptySet()

        val affectedPlaylistIds = mutableSetOf<String>()
        var playlistsChanged = false
        val cleanedPlaylists = _playlists.value.map { pl ->
            val plCover = pl.customImage?.trim().orEmpty()
            if (plCover.isEmpty()) return@map pl
            val hasStale = pl.tracks.any { it.artworkUrl.trim() == plCover }
            if (!hasStale) return@map pl
            playlistsChanged = true
            affectedPlaylistIds.add(pl.id)
            pl.copy(
                tracks = pl.tracks.map { track ->
                    if (track.artworkUrl.trim() == plCover) track.copy(artworkUrl = "") else track
                },
            )
        }
        if (playlistsChanged) {
            savePlaylists(cleanedPlaylists)
        }

        // Also clear inherited playlist cover art from listening history (Jump Back In)
        var historyChanged = false
        val cleanedHistory = _history.value.mapValues { (_, entry) ->
            if (entry.artworkUrl.trim() in playlistCoverUrls) {
                historyChanged = true
                entry.copy(artworkUrl = "")
            } else {
                entry
            }
        }
        if (historyChanged) {
            _history.value = cleanedHistory
            writeAtomic(historyFile, json.encodeToString(cleanedHistory))
        }
        return affectedPlaylistIds
    }

    fun updatePlaylistTrackArtwork(playlistId: String, artByKey: Map<String, String>) {
        if (artByKey.isEmpty()) return
        var changed = false
        val updated = _playlists.value.map { pl ->
            if (pl.id != playlistId) return@map pl
            pl.copy(
                tracks = pl.tracks.map { t ->
                    val newArt = artByKey[t.key]
                    if (!newArt.isNullOrBlank() && t.artworkUrl != newArt) {
                        changed = true
                        t.copy(artworkUrl = newArt)
                    } else t
                },
            )
        }
        if (changed) savePlaylists(updated)
    }

    fun updateTrackArtworkEverywhere(key: String, artworkUrl: String) {
        if (artworkUrl.isBlank()) return
        var plChanged = false
        val updatedPlaylists = _playlists.value.map { pl ->
            val plCover = pl.customImage?.trim().orEmpty()
            var thisChanged = false
            val newTracks = pl.tracks.map { t ->
                if (t.key == key && (t.artworkUrl.isBlank() || (plCover.isNotEmpty() && t.artworkUrl.trim() == plCover))) {
                    thisChanged = true
                    t.copy(artworkUrl = artworkUrl)
                } else t
            }
            if (thisChanged) {
                plChanged = true
                pl.copy(tracks = newTracks)
            } else pl
        }
        if (plChanged) savePlaylists(updatedPlaylists)

        val curHist = _history.value[key]
        if (curHist != null && curHist.artworkUrl != artworkUrl) {
            val map = _history.value.toMutableMap()
            map[key] = curHist.copy(artworkUrl = artworkUrl)
            _history.value = map
            writeAtomic(historyFile, json.encodeToString(map))
        }
    }

    // ---------- History ----------

    fun recordPlay(song: Song) {
        val now = System.currentTimeMillis() / 1000L
        val current = _history.value.toMutableMap()
        val existing = current[song.key]
        val updated = if (existing != null) {
            existing.copy(
                artworkUrl = song.artworkUrl.ifBlank { existing.artworkUrl },
                album = song.album.ifBlank { existing.album },
                durationSecs = if (song.durationSecs > 0L) song.durationSecs else existing.durationSecs,
                playTimestamps = existing.playTimestamps + now,
            )
        } else {
            TrackHistoryEntry(
                key = song.key,
                title = song.title,
                artist = song.artist,
                album = song.album,
                artworkUrl = song.artworkUrl,
                durationSecs = song.durationSecs,
                playTimestamps = listOf(now),
            )
        }
        current[song.key] = updated
        _history.value = current
        writeAtomic(historyFile, json.encodeToString(current))
    }

    fun clearHistory() {
        _history.value = emptyMap()
        writeAtomic(historyFile, json.encodeToString(emptyMap<String, TrackHistoryEntry>()))
    }

    // ---------- Downloads ----------

    fun registerDownload(item: DownloadedTrack) {
        val map = _downloads.value.toMutableMap()
        map[item.key] = item
        _downloads.value = map
        writeAtomic(downloadsFile, json.encodeToString(map))
    }

    fun removeDownload(key: String) {
        val map = _downloads.value.toMutableMap()
        val removed = map.remove(key)
        removed?.let { File(it.filePath).delete() }
        _downloads.value = map
        writeAtomic(downloadsFile, json.encodeToString(map))
    }

    fun clearAllDownloads() {
        _downloads.value.values.forEach { File(it.filePath).delete() }
        _downloads.value = emptyMap()
        writeAtomic(downloadsFile, json.encodeToString(emptyMap<String, DownloadedTrack>()))
    }

    fun getDownloadedPath(key: String): String? {
        val item = _downloads.value[key] ?: return null
        return item.filePath.takeIf { File(it).isFile }
    }

    fun getCachedAudioFile(key: String): File? {
        val hash = key.hashCode().toUInt().toString(16)
        return audioCacheDir.listFiles()?.firstOrNull {
            it.isFile && it.nameWithoutExtension == hash && it.length() > 4096L
        }
    }

    fun cacheSizeBytes(): Long =
        audioCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearAudioCache() {
        audioCacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    // ---------- Recent Searches ----------

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val next = (listOf(q) + _recentSearches.value.filterNot { it.equals(q, ignoreCase = true) }).take(12)
        _recentSearches.value = next
        writeAtomic(recentSearchesFile, json.encodeToString(next))
    }

    fun removeRecentSearch(query: String) {
        val next = _recentSearches.value.filterNot { it.equals(query, ignoreCase = true) }
        _recentSearches.value = next
        writeAtomic(recentSearchesFile, json.encodeToString(next))
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        writeAtomic(recentSearchesFile, "[]")
    }

    // ---------- Backup / Import / Wipe ----------

    fun exportBackupJson(): String {
        val payload = BackupPayload(
            settings = _settings.value,
            playlists = _playlists.value,
            history = _history.value,
            recentSearches = _recentSearches.value,
        )
        return json.encodeToString(payload)
    }

    fun importBackupJson(rawJson: String) {
        val payload = json.decodeFromString<BackupPayload>(rawJson)
        updateSettings { payload.settings }
        // Merge playlists cleanly
        val merged = _playlists.value.toMutableList()
        for (incoming in payload.playlists) {
            val idx = merged.indexOfFirst {
                it.id == incoming.id || it.name.equals(incoming.name, ignoreCase = true)
            }
            if (idx >= 0) {
                val existing = merged[idx]
                val keys = existing.tracks.map { it.key }.toSet()
                val added = incoming.tracks.filterNot { it.key in keys }
                merged[idx] = existing.copy(tracks = existing.tracks + added)
            } else {
                merged.add(incoming)
            }
        }
        savePlaylists(merged)
        val mergedHistory = _history.value.toMutableMap()
        for ((k, v) in payload.history) {
            val existing = mergedHistory[k]
            mergedHistory[k] = if (existing == null) v else existing.copy(
                playTimestamps = (existing.playTimestamps + v.playTimestamps).distinct().sorted(),
            )
        }
        _history.value = mergedHistory
        writeAtomic(historyFile, json.encodeToString(mergedHistory))
        val searches = (_recentSearches.value + payload.recentSearches).distinct().take(12)
        _recentSearches.value = searches
        writeAtomic(recentSearchesFile, json.encodeToString(searches))
    }

    fun wipeAllData(deleteDownloads: Boolean) {
        if (deleteDownloads) clearAllDownloads()
        clearAudioCache()
        clearHistory()
        clearRecentSearches()
        savePlaylists(listOf(Playlist(id = LIKED_SONGS_ID, name = "Liked Songs")))
        updateSettings { AppSettings() }
    }
}
