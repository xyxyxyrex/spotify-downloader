package com.spotdl.android.data.model

import kotlinx.serialization.Serializable

const val LIKED_SONGS_ID = "pl_liked_songs"
const val LASTFM_PLACEHOLDER = "2a96cbd8b46e442fc41c2b86b821562f"

fun normalizeKeyPart(value: String): String =
    value.trim().lowercase().replace(Regex("\\s+"), " ")

fun trackKey(artist: String, title: String): String =
    "${normalizeKeyPart(artist)}|${normalizeKeyPart(title)}"

fun sanitizeFilename(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(120)
        .ifEmpty { "track" }

fun isUsableArtworkUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val lower = url.trim().lowercase()
    return (lower.startsWith("http://") || lower.startsWith("https://")) &&
        !lower.contains(LASTFM_PLACEHOLDER) &&
        !lower.contains("default_avatar") &&
        !lower.contains("placeholder")
}

fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "0:00"
    val mins = seconds / 60
    val secs = seconds % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

@Serializable
data class Song(
    val id: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationSecs: Long = 0L,
    val videoId: String? = null,
    val spotifyUrl: String? = null,
    val trackNumber: Int? = null,
    val playCount: Int = 0,
    val localPath: String? = null,
) {
    val key: String get() = trackKey(artist, title)
}

@Serializable
data class AlbumSummary(
    val id: String = "",
    val name: String,
    val artist: String,
    val artworkUrl: String = "",
    val year: String = "",
    val browseId: String? = null,
    val spotifyUrl: String? = null,
)

@Serializable
data class ArtistSummary(
    val id: String = "",
    val name: String,
    val artworkUrl: String = "",
    val subtitle: String = "",
    val channelId: String? = null,
    val spotifyUrl: String? = null,
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val tracks: List<Song> = emptyList(),
    val customImage: String? = null,
    val description: String = "",
)

@Serializable
data class DownloadedTrack(
    val key: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationSecs: Long = 0L,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long = 0L,
    val downloadedAt: Long = System.currentTimeMillis(),
) {
    fun toSong(): Song = Song(
        id = key,
        title = title,
        artist = artist,
        album = album,
        artworkUrl = artworkUrl,
        durationSecs = durationSecs,
        localPath = filePath,
    )
}

@Serializable
data class TrackHistoryEntry(
    val key: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationSecs: Long = 0L,
    val playTimestamps: List<Long> = emptyList(),
) {
    val playCount: Int get() = playTimestamps.size
    val lastPlayedAt: Long get() = playTimestamps.maxOrNull() ?: 0L

    fun toSong(): Song = Song(
        id = key,
        title = title,
        artist = artist,
        album = album,
        artworkUrl = artworkUrl,
        durationSecs = durationSecs,
        playCount = playCount,
    )
}

data class LyricLine(
    val timeMs: Long,
    val text: String,
)

data class LyricsPayload(
    val source: String,
    val plain: String,
    val synced: List<LyricLine> = emptyList(),
)

data class TrackMetadata(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSecs: Long = 0L,
    val listeners: String = "",
    val playcount: String = "",
    val tags: List<String> = emptyList(),
    val summary: String = "",
    val artworkUrl: String = "",
)

data class DownloadTagMetadata(
    val title: String,
    val artist: String,
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val year: String = "",
    val trackNumber: Int? = null,
    val trackCount: Int? = null,
    val durationSecs: Long = 0L,
    val artworkUrl: String = "",
)

data class SearchResults(
    val tracks: List<Song> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val importedPlaylist: Playlist? = null,
    val importedAlbum: Pair<AlbumSummary, List<Song>>? = null,
)

data class DownloadTaskState(
    val key: String,
    val song: Song,
    val progress: Float = 0f,
    val status: String = "Queued",
    val error: String? = null,
)

enum class RepeatMode { OFF, ALL, ONE }

@Serializable
enum class AppThemeId(val displayName: String, val accentHex: Long, val bgHex: Long, val surfaceHex: Long) {
    SPOTDL_GREEN("SpotDL Green", 0xFF1DB954, 0xFF0A0D0B, 0xFF141916),
    MIDNIGHT_INDIGO("Midnight Indigo", 0xFF6C8CFF, 0xFF090B12, 0xFF131724),
    CRIMSON_VELVET("Crimson Velvet", 0xFFFF4D6D, 0xFF100A0C, 0xFF1B1215),
    AMBER_TERMINAL("Amber Terminal", 0xFFF5A623, 0xFF0E0C08, 0xFF1A1610),
    PURE_OLED("Pure OLED", 0xFF1DB954, 0xFF000000, 0xFF0D0F0E),
}

@Serializable
data class EqualizerSettings(
    val enabled: Boolean = false,
    val presetName: String = "Flat",
    val bandLevelsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
)

@Serializable
data class AppSettings(
    val profileName: String = "Listener",
    val themeId: AppThemeId = AppThemeId.SPOTDL_GREEN,
    val customAccentHex: Long? = null,
    val lastfmApiKey: String = "",
    val spotifyClientId: String = "",
    val spotifyClientSecret: String = "",
    val autoplaySimilar: Boolean = true,
    val equalizer: EqualizerSettings = EqualizerSettings(),
)

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: AppSettings = AppSettings(),
    val playlists: List<Playlist> = emptyList(),
    val history: Map<String, TrackHistoryEntry> = emptyMap(),
    val recentSearches: List<String> = emptyList(),
)

data class HomeCollection(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String, // "geo_tracks", "global_tracks", "tag_tracks", "tag_albums"
    val param: String = "",
    val accentHex: Long = 0xFF1DB954,
    val previewArtUrls: List<String> = emptyList(),
)

data class TarotReading(
    val numeral: String,
    val cardName: String,
    val archetype: String,
    val reading: String,
    val auraColorHex: Long,
)
