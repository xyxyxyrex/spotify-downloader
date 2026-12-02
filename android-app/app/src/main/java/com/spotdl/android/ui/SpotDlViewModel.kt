package com.spotdl.android.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.spotdl.android.SpotDlApplication
import com.spotdl.android.data.model.AlbumSummary
import com.spotdl.android.data.model.AppSettings
import com.spotdl.android.data.model.AppThemeId
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.EqualizerSettings
import com.spotdl.android.data.model.HomeCollection
import com.spotdl.android.data.model.LyricsPayload
import com.spotdl.android.data.model.Playlist
import com.spotdl.android.data.model.RepeatMode
import com.spotdl.android.data.model.SearchResults
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.TarotReading
import com.spotdl.android.data.model.TrackHistoryEntry
import com.spotdl.android.data.model.TrackMetadata
import com.spotdl.android.data.model.isUsableArtworkUrl
import com.spotdl.android.player.PlaybackBridge
import com.spotdl.android.player.SpotDlPlaybackService
import com.spotdl.android.player.TransportCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import kotlin.math.abs

enum class MainTab(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    LIBRARY("Library"),
    DOWNLOADS("Offline"),
    PROFILE("Profile"),
}

sealed interface DetailRoute {
    data class PlaylistDetail(val playlistId: String) : DetailRoute
    data class CollectionDetail(val collection: HomeCollection) : DetailRoute
    data class ArtistDetail(val artistName: String, val artworkUrl: String = "") : DetailRoute
    data class AlbumDetail(val album: AlbumSummary) : DetailRoute
    data object Settings : DetailRoute
    data object WrappedStory : DetailRoute
}

data class PlaybackUiState(
    val currentSong: Song? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isResolving: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<Song> = emptyList(),
    val queueIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackError: String? = null,
    val sleepTimerRemainingMs: Long = 0L,
    val isLocalOffline: Boolean = false,
)

data class HomeUiState(
    val geoCountry: String = "Global",
    val isLoading: Boolean = true,
    val filterChip: String = "All",
    val collections: List<HomeCollection> = emptyList(),
    val regionalTopTracks: List<Song> = emptyList(),
    val globalTopTracks: List<Song> = emptyList(),
)

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val activeSegment: Int = 0, // 0=Tracks, 1=Albums, 2=Artists
    val results: SearchResults = SearchResults(),
    val error: String? = null,
)

data class ArtistDetailState(
    val name: String = "",
    val artworkUrl: String = "",
    val bio: String = "",
    val topTracks: List<Song> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val isLoading: Boolean = false,
)

data class AlbumDetailState(
    val album: AlbumSummary? = null,
    val artworkUrl: String = "",
    val tracks: List<Song> = emptyList(),
    val isLoading: Boolean = false,
)

data class CollectionDetailState(
    val collection: HomeCollection? = null,
    val tracks: List<Song> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val isLoading: Boolean = false,
)

data class ListeningInsights(
    val totalPlays: Int = 0,
    val totalMinutes: Long = 0L,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<TrackHistoryEntry> = emptyList(),
    val topArtists: List<Pair<String, Int>> = emptyList(),
    val recentHistory: List<TrackHistoryEntry> = emptyList(),
    val peakHourLabel: String = "Night Owl",
    val tarot: TarotReading = TarotReading(
        numeral = "0",
        cardName = "The Open Vinyl",
        archetype = "Fresh Explorer",
        reading = "Play a few songs to let SpotDL map your sonic signature and reveal your listening archetype.",
        auraColorHex = 0xFF1DB954,
    ),
)

object EqPresets {
    val presets: Map<String, List<Float>> = linkedMapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Bass Boost" to listOf(7f, 4.5f, 0.5f, 0f, 1.5f),
        "Vocal Clarity" to listOf(-1.5f, 1.5f, 5.5f, 4f, 1f),
        "Electronic" to listOf(6f, 2f, -1f, 3.5f, 5.5f),
        "Rock" to listOf(4.5f, 2f, -1.5f, 3f, 4.5f),
        "Acoustic" to listOf(2f, 3f, 2.5f, 2f, 1.5f),
        "Late Night" to listOf(-2f, 1.5f, 2.5f, 1f, -3f),
    )
    val bandLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
}

class SpotDlViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SpotDlApplication
    private val ytExtractor = app.ytExtractor
    private val metadataApi = app.metadataApi
    private val localStore = app.localStore
    private val downloader = app.downloader

    // Store-backed flows
    val settings: StateFlow<AppSettings> = localStore.settings
    val playlists: StateFlow<List<Playlist>> = localStore.playlists
    val history: StateFlow<Map<String, TrackHistoryEntry>> = localStore.history
    val downloads: StateFlow<Map<String, DownloadedTrack>> = localStore.downloads
    val recentSearches: StateFlow<List<String>> = localStore.recentSearches
    val downloadTasks: StateFlow<Map<String, DownloadTaskState>> = downloader.tasks

    // Navigation state
    private val _selectedTab = MutableStateFlow(MainTab.HOME)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _detailStack = MutableStateFlow<List<DetailRoute>>(emptyList())
    val detailStack: StateFlow<List<DetailRoute>> = _detailStack.asStateFlow()

    private val _nowPlayingOpen = MutableStateFlow(false)
    val nowPlayingOpen: StateFlow<Boolean> = _nowPlayingOpen.asStateFlow()

    // Playback & auxiliary player data
    private val _playback = MutableStateFlow(PlaybackUiState())
    val playback: StateFlow<PlaybackUiState> = _playback.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsPayload?>(null)
    val lyrics: StateFlow<LyricsPayload?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _lyricsError = MutableStateFlow<String?>(null)
    val lyricsError: StateFlow<String?> = _lyricsError.asStateFlow()

    private val _currentMetadata = MutableStateFlow<TrackMetadata?>(null)
    val currentMetadata: StateFlow<TrackMetadata?> = _currentMetadata.asStateFlow()

    private val _similarTracks = MutableStateFlow<List<Song>>(emptyList())
    val similarTracks: StateFlow<List<Song>> = _similarTracks.asStateFlow()

    // Screen states
    private val _home = MutableStateFlow(HomeUiState())
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    private val _search = MutableStateFlow(SearchUiState())
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _artistDetail = MutableStateFlow(ArtistDetailState())
    val artistDetail: StateFlow<ArtistDetailState> = _artistDetail.asStateFlow()

    private val _albumDetail = MutableStateFlow(AlbumDetailState())
    val albumDetail: StateFlow<AlbumDetailState> = _albumDetail.asStateFlow()

    private val _collectionDetail = MutableStateFlow(CollectionDetailState())
    val collectionDetail: StateFlow<CollectionDetailState> = _collectionDetail.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _isFixingMetadata = MutableStateFlow(false)
    val isFixingMetadata: StateFlow<Boolean> = _isFixingMetadata.asStateFlow()

    private val _fixMetadataProgress = MutableStateFlow("")
    val fixMetadataProgress: StateFlow<String> = _fixMetadataProgress.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    // Media3 controller
    private var mediaController: MediaController? = null
    private var playJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var searchJob: Job? = null
    private var auxDataJob: Job? = null
    private var playRequestSeq: Long = 0L
    private var retriedStreamForKey: String? = null

    // Small in-memory caches for instant back navigation
    private val collectionTracksCache = mutableMapOf<String, List<Song>>()
    private val collectionAlbumsCache = mutableMapOf<String, List<AlbumSummary>>()
    private val artistCache = mutableMapOf<String, ArtistDetailState>()
    private val albumCache = mutableMapOf<String, AlbumDetailState>()
    private val playlistEnrichJobs = mutableMapOf<String, Job>()

    init {
        PlaybackBridge.equalizerUpdates.value = localStore.settings.value.equalizer
        connectMediaController()
        observePlaybackBridge()
        startPositionPoller()
        loadHomeContent()
        repairAndEnrichLibraryArtwork()
        refreshCacheSize()
    }

    private fun connectMediaController() {
        viewModelScope.launch {
            runCatching {
                val token = SessionToken(app, ComponentName(app, SpotDlPlaybackService::class.java))
                val controller = MediaController.Builder(app, token).buildAsync().await()
                mediaController = controller
                controller.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _playback.update { it.copy(isPlaying = isPlaying) }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        val dur = controller.duration.takeIf { it > 0L } ?: _playback.value.durationMs
                        _playback.update {
                            it.copy(
                                isBuffering = buffering,
                                durationMs = dur,
                            )
                        }
                    }
                })
            }
        }
    }

    private fun observePlaybackBridge() {
        viewModelScope.launch {
            PlaybackBridge.transportCommands.collect { cmd ->
                when (cmd) {
                    TransportCommand.NEXT -> skipNext()
                    TransportCommand.PREVIOUS -> skipPrevious()
                }
            }
        }
        viewModelScope.launch {
            PlaybackBridge.trackEndedEvents.collect {
                handleTrackEnded()
            }
        }
        viewModelScope.launch {
            PlaybackBridge.playbackErrors.collect { err ->
                val cur = _playback.value.currentSong
                val isHttpAuthErr = err.contains("403") || err.contains("410") || err.contains("Response code")
                if (cur != null && !_playback.value.isLocalOffline && isHttpAuthErr && retriedStreamForKey != cur.key) {
                    retriedStreamForKey = cur.key
                    cur.videoId?.let { ytExtractor.invalidateStream(it) }
                    startPlaybackForSong(cur, forceRefresh = true)
                    return@collect
                }
                _playback.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        isResolving = false,
                        playbackError = err,
                    )
                }
                emitMessage("Playback error: $err")
            }
        }
    }

    private fun startPositionPoller() {
        viewModelScope.launch {
            while (isActive) {
                val ctrl = mediaController
                if (ctrl != null) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.takeIf { it > 0L } ?: _playback.value.durationMs
                    val playing = ctrl.isPlaying
                    if (pos != _playback.value.positionMs ||
                        dur != _playback.value.durationMs ||
                        playing != _playback.value.isPlaying
                    ) {
                        _playback.update {
                            it.copy(
                                positionMs = pos,
                                durationMs = dur,
                                isPlaying = playing,
                            )
                        }
                    }
                }
                delay(if (_playback.value.isPlaying) 250L else 850L)
            }
        }
    }

    fun emitMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    // ---------- Navigation ----------

    fun selectTab(tab: MainTab) {
        if (_selectedTab.value == tab && _detailStack.value.isNotEmpty()) {
            _detailStack.value = emptyList()
        } else {
            _selectedTab.value = tab
            _detailStack.value = emptyList()
        }
    }

    fun pushRoute(route: DetailRoute) {
        _nowPlayingOpen.value = false
        _detailStack.update { it + route }
        when (route) {
            is DetailRoute.PlaylistDetail -> enrichPlaylistTracksArtwork(route.playlistId)
            is DetailRoute.CollectionDetail -> loadCollectionDetail(route.collection)
            is DetailRoute.ArtistDetail -> loadArtistDetail(route.artistName, route.artworkUrl)
            is DetailRoute.AlbumDetail -> loadAlbumDetail(route.album)
            else -> Unit
        }
    }

    fun popRoute(): Boolean {
        if (_nowPlayingOpen.value) {
            _nowPlayingOpen.value = false
            return true
        }
        val stack = _detailStack.value
        if (stack.isNotEmpty()) {
            _detailStack.value = stack.dropLast(1)
            return true
        }
        if (_selectedTab.value != MainTab.HOME) {
            _selectedTab.value = MainTab.HOME
            return true
        }
        return false
    }

    fun setNowPlayingOpen(open: Boolean) {
        if (open && _playback.value.currentSong == null) return
        _nowPlayingOpen.value = open
    }

    // ---------- Home Discovery ----------

    fun setHomeFilter(filter: String) {
        _home.update { it.copy(filterChip = filter) }
    }

    fun loadHomeContent(force: Boolean = false) {
        if (!force && _home.value.collections.isNotEmpty() && !_home.value.isLoading) return
        viewModelScope.launch {
            _home.update { it.copy(isLoading = true) }
            val apiKey = settings.value.lastfmApiKey
            val country = runCatching { metadataApi.getGeoCountry() }.getOrDefault("United States")

            val baseCollections = listOf(
                HomeCollection(
                    id = "col_geo",
                    title = "Top 50 $country",
                    subtitle = "Trending near you",
                    kind = "geo_tracks",
                    param = country,
                    accentHex = 0xFF1DB954,
                ),
                HomeCollection(
                    id = "col_global",
                    title = "Global Top 50",
                    subtitle = "Worldwide chart hits",
                    kind = "global_tracks",
                    param = "",
                    accentHex = 0xFF6C8CFF,
                ),
                HomeCollection(
                    id = "col_pop",
                    title = "Pop Pulse",
                    subtitle = "Top Pop charts",
                    kind = "tag_tracks",
                    param = "pop",
                    accentHex = 0xFFFF4D6D,
                ),
                HomeCollection(
                    id = "col_hiphop",
                    title = "Hip-Hop & Rap",
                    subtitle = "Heavy rotation",
                    kind = "tag_tracks",
                    param = "hip-hop",
                    accentHex = 0xFFF5A623,
                ),
                HomeCollection(
                    id = "col_indie",
                    title = "Indie & Alt",
                    subtitle = "Underground favorites",
                    kind = "tag_tracks",
                    param = "indie",
                    accentHex = 0xFF2EC4B6,
                ),
                HomeCollection(
                    id = "col_rnb",
                    title = "R&B & Soul",
                    subtitle = "Late night grooves",
                    kind = "tag_tracks",
                    param = "rnb",
                    accentHex = 0xFF9B5DE5,
                ),
                HomeCollection(
                    id = "col_electronic",
                    title = "Electronic",
                    subtitle = "Club & synth waves",
                    kind = "tag_tracks",
                    param = "electronic",
                    accentHex = 0xFF00BBF9,
                ),
                HomeCollection(
                    id = "col_rock",
                    title = "Rock Anthems",
                    subtitle = "Timeless guitars",
                    kind = "tag_tracks",
                    param = "rock",
                    accentHex = 0xFFE63946,
                ),
            )

            val geoDef = async { runCatching { metadataApi.fetchGeoTopTracks(country, apiKey, 35) }.getOrDefault(emptyList()) }
            val globalDef = async { runCatching { metadataApi.fetchGlobalTopTracks(apiKey, 35) }.getOrDefault(emptyList()) }

            val geoTracks = geoDef.await()
            val globalTracks = globalDef.await()
            collectionTracksCache["col_geo"] = geoTracks
            collectionTracksCache["col_global"] = globalTracks

            val initialGeoArts = geoTracks.mapNotNull { it.artworkUrl.takeIf(::isUsableArtworkUrl) }.take(4)
            val initialGlobalArts = globalTracks.mapNotNull { it.artworkUrl.takeIf(::isUsableArtworkUrl) }.take(4)
            val hydratedCollections = baseCollections.map { c ->
                when (c.id) {
                    "col_geo" -> c.copy(previewArtUrls = initialGeoArts)
                    "col_global" -> c.copy(previewArtUrls = initialGlobalArts)
                    else -> c
                }
            }

            _home.update {
                it.copy(
                    geoCountry = country,
                    isLoading = false,
                    collections = hydratedCollections,
                    regionalTopTracks = geoTracks,
                    globalTopTracks = globalTracks,
                )
            }

            // Enrich visible chart track artwork & genre card collages progressively in background
            launch(Dispatchers.IO) {
                // Prefer fast Deezer/YTM covers when regional tracks come from slow/stalling mzstatic CDN.
                // Enrich first 8 immediately for Home, then progressively enrich ALL remaining tracks!
                val topGeo = enrichSongArtworks(geoTracks.take(8), replaceSlowCdn = true)
                val mergedGeo = topGeo + geoTracks.drop(8)
                collectionTracksCache["col_geo"] = mergedGeo
                val geoArts = topGeo.mapNotNull { it.artworkUrl.takeIf(::isUsableArtworkUrl) }.take(4)
                _home.update { state ->
                    state.copy(
                        regionalTopTracks = mergedGeo,
                        collections = state.collections.map { c ->
                            if (c.id == "col_geo") c.copy(previewArtUrls = geoArts) else c
                        },
                    )
                }
                enrichCollectionArtworkProgressively("col_geo")

                val topGlobal = enrichSongArtworks(globalTracks.take(8), replaceSlowCdn = true)
                val mergedGlobal = topGlobal + globalTracks.drop(8)
                collectionTracksCache["col_global"] = mergedGlobal
                val globalArts = topGlobal.mapNotNull { it.artworkUrl.takeIf(::isUsableArtworkUrl) }.take(4)
                _home.update { state ->
                    state.copy(
                        globalTopTracks = mergedGlobal,
                        collections = state.collections.map { c ->
                            if (c.id == "col_global") c.copy(previewArtUrls = globalArts) else c
                        },
                    )
                }
                enrichCollectionArtworkProgressively("col_global")

                // Hydrate 2x2 collage preview covers for every genre chart card too!
                baseCollections.filter { it.kind == "tag_tracks" }.forEach { col ->
                    launch {
                        artEnrichSemaphore.withPermit {
                            val tagTracks = runCatching {
                                metadataApi.fetchTagTopTracks(col.param, apiKey, 35)
                            }.getOrDefault(emptyList())
                            if (tagTracks.isNotEmpty()) {
                                collectionTracksCache[col.id] = tagTracks
                                val arts = tagTracks
                                    .mapNotNull { it.artworkUrl.takeIf(::isUsableArtworkUrl) }
                                    .distinct()
                                    .take(4)
                                if (arts.isNotEmpty()) {
                                    _home.update { state ->
                                        state.copy(
                                            collections = state.collections.map { c ->
                                                if (c.id == col.id) c.copy(previewArtUrls = arts) else c
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private val artEnrichSemaphore = Semaphore(6)
    private val collectionEnrichJobs = mutableMapOf<String, Job>()

    private fun enrichCollectionArtworkProgressively(collectionId: String) {
        if (collectionEnrichJobs[collectionId]?.isActive == true) return
        val current = collectionTracksCache[collectionId] ?: return
        val hasMissing = current.any {
            !isUsableArtworkUrl(it.artworkUrl) || it.artworkUrl.contains("mzstatic.com", ignoreCase = true)
        }
        if (!hasMissing) return

        collectionEnrichJobs[collectionId] = viewModelScope.launch(Dispatchers.IO) {
            val working = (collectionTracksCache[collectionId] ?: return@launch).toMutableList()
            val indicesToFix = working.indices.filter { idx ->
                val url = working[idx].artworkUrl
                !isUsableArtworkUrl(url) || url.contains("mzstatic.com", ignoreCase = true)
            }
            for (batchIndices in indicesToFix.chunked(8)) {
                val updates = batchIndices.map { idx ->
                    async {
                        val s = working[idx]
                        artEnrichSemaphore.withPermit {
                            val art = runCatching {
                                metadataApi.resolveArtwork(s.artist, s.title, s.album)
                            }.getOrDefault("")
                            if (isUsableArtworkUrl(art)) idx to s.copy(artworkUrl = art) else null
                        }
                    }
                }.awaitAll().filterNotNull()

                if (updates.isNotEmpty()) {
                    for ((idx, updatedSong) in updates) {
                        working[idx] = updatedSong
                    }
                    val snapshot = working.toList()
                    collectionTracksCache[collectionId] = snapshot
                    if (_collectionDetail.value.collection?.id == collectionId) {
                        _collectionDetail.update { it.copy(tracks = snapshot) }
                    }
                    if (collectionId == "col_geo") {
                        _home.update { it.copy(regionalTopTracks = snapshot) }
                    } else if (collectionId == "col_global") {
                        _home.update { it.copy(globalTopTracks = snapshot) }
                    }
                }
            }
        }
    }

    private fun repairAndEnrichLibraryArtwork() {
        val repairedPlaylistIds = localStore.repairInheritedPlaylistArtwork()

        // 1. Immediately enrich any Jump Back In / recent history entries missing album art
        viewModelScope.launch(Dispatchers.IO) {
            val missingHistory = localStore.history.value.values
                .sortedByDescending { it.lastPlayedAt }
                .filter { !isUsableArtworkUrl(it.artworkUrl) }
                .take(16)

            missingHistory.map { entry ->
                async {
                    artEnrichSemaphore.withPermit {
                        val art = runCatching {
                            metadataApi.resolveArtwork(entry.artist, entry.title, entry.album)
                        }.getOrDefault("")
                        if (isUsableArtworkUrl(art)) {
                            localStore.updateTrackArtworkEverywhere(entry.key, art)
                        }
                    }
                }
            }.awaitAll()

            // 2. Also enrich any playlists that were repaired or still have tracks missing album art
            val playlistsToEnrich = (
                repairedPlaylistIds + localStore.playlists.value
                    .filter { pl -> pl.tracks.any { !isUsableArtworkUrl(it.artworkUrl) } }
                    .map { it.id }
                ).distinct()
            playlistsToEnrich.forEach { plId ->
                enrichPlaylistTracksArtwork(plId)
            }
        }
    }

    fun enrichPlaylistTracksArtwork(playlistId: String) {
        if (playlistEnrichJobs[playlistId]?.isActive == true) return
        val pl = localStore.playlists.value.firstOrNull { it.id == playlistId } ?: return
        val missing = pl.tracks.filter { !isUsableArtworkUrl(it.artworkUrl) }
        if (missing.isEmpty()) return

        playlistEnrichJobs[playlistId] = viewModelScope.launch(Dispatchers.IO) {
            // Process in batches of 8 so the visible tracks update within ~1 second!
            for (batch in missing.chunked(8)) {
                val resolved = batch.map { song ->
                    async {
                        artEnrichSemaphore.withPermit {
                            val art = runCatching {
                                metadataApi.resolveArtwork(song.artist, song.title, song.album)
                            }.getOrDefault("")
                            if (isUsableArtworkUrl(art)) song.key to art else null
                        }
                    }
                }.awaitAll().filterNotNull().toMap()

                if (resolved.isNotEmpty()) {
                    localStore.updatePlaylistTrackArtwork(playlistId, resolved)
                    resolved.forEach { (k, art) ->
                        localStore.updateTrackArtworkEverywhere(k, art)
                    }
                }
            }
        }
    }

    private suspend fun enrichSongArtworks(
        songs: List<Song>,
        replaceSlowCdn: Boolean = false,
    ): List<Song> = withContext(Dispatchers.IO) {
        songs.map { song ->
            async {
                val needsResolve = !isUsableArtworkUrl(song.artworkUrl) ||
                    (replaceSlowCdn && song.artworkUrl.contains("mzstatic.com", ignoreCase = true))
                if (!needsResolve) {
                    song
                } else {
                    artEnrichSemaphore.withPermit {
                        val art = runCatching {
                            metadataApi.resolveArtwork(song.artist, song.title, song.album)
                        }.getOrDefault("")
                        if (isUsableArtworkUrl(art)) song.copy(artworkUrl = art) else song
                    }
                }
            }
        }.awaitAll()
    }

    // ---------- Detail Screen Loaders ----------

    private fun loadCollectionDetail(collection: HomeCollection) {
        viewModelScope.launch {
            val cachedTracks = collectionTracksCache[collection.id]
            val cachedAlbums = collectionAlbumsCache[collection.id]
            if (!cachedTracks.isNullOrEmpty() || !cachedAlbums.isNullOrEmpty()) {
                _collectionDetail.value = CollectionDetailState(
                    collection = collection,
                    tracks = cachedTracks.orEmpty(),
                    albums = cachedAlbums.orEmpty(),
                    isLoading = false,
                )
                enrichCollectionArtworkProgressively(collection.id)
                return@launch
            }

            _collectionDetail.value = CollectionDetailState(collection = collection, isLoading = true)
            val apiKey = settings.value.lastfmApiKey
            val tracks = when (collection.kind) {
                "geo_tracks" -> runCatching {
                    metadataApi.fetchGeoTopTracks(collection.param, apiKey, 35)
                }.getOrDefault(emptyList())
                "global_tracks" -> runCatching {
                    metadataApi.fetchGlobalTopTracks(apiKey, 35)
                }.getOrDefault(emptyList())
                "tag_tracks" -> runCatching {
                    metadataApi.fetchTagTopTracks(collection.param, apiKey, 35)
                }.getOrDefault(emptyList())
                else -> emptyList()
            }
            val albums = if (collection.kind == "tag_albums") {
                runCatching { metadataApi.fetchTagTopAlbums(collection.param, apiKey, 20) }
                    .getOrDefault(emptyList())
            } else emptyList()

            collectionTracksCache[collection.id] = tracks
            collectionAlbumsCache[collection.id] = albums
            _collectionDetail.value = CollectionDetailState(
                collection = collection,
                tracks = tracks,
                albums = albums,
                isLoading = false,
            )

            // Resolve artwork for ALL tracks in the chart progressively (never stopping at #10!)
            if (tracks.isNotEmpty()) {
                enrichCollectionArtworkProgressively(collection.id)
            }
        }
    }

    private fun loadArtistDetail(artistName: String, initialArt: String) {
        viewModelScope.launch {
            val key = artistName.trim().lowercase()
            artistCache[key]?.let { cached ->
                _artistDetail.value = cached
                return@launch
            }
            _artistDetail.value = ArtistDetailState(
                name = artistName,
                artworkUrl = initialArt,
                isLoading = true,
            )
            val apiKey = settings.value.lastfmApiKey
            val artDef = async {
                if (isUsableArtworkUrl(initialArt)) initialArt
                else runCatching { metadataApi.resolveArtistArtwork(artistName) }.getOrDefault("")
            }
            val profileDef = async {
                runCatching { metadataApi.fetchArtistProfile(artistName, apiKey) }
                    .getOrDefault(Triple("", emptyList(), emptyList()))
            }

            val art = artDef.await()
            val (bio, rawTracks, albums) = profileDef.await()
            val tracks = if (rawTracks.isNotEmpty()) rawTracks else {
                runCatching { ytExtractor.searchTracks(artistName, 18) }.getOrDefault(emptyList())
            }

            val state = ArtistDetailState(
                name = artistName,
                artworkUrl = art,
                bio = bio,
                topTracks = tracks,
                albums = albums,
                isLoading = false,
            )
            artistCache[key] = state
            _artistDetail.value = state

            launch(Dispatchers.IO) {
                val working = tracks.toMutableList()
                val missingIdx = working.indices.filter { !isUsableArtworkUrl(working[it].artworkUrl) }
                for (batch in missingIdx.chunked(8)) {
                    val resolved = batch.map { idx ->
                        async {
                            val s = working[idx]
                            artEnrichSemaphore.withPermit {
                                val resolvedArt = runCatching {
                                    metadataApi.resolveArtwork(s.artist, s.title, s.album)
                                }.getOrDefault("")
                                if (isUsableArtworkUrl(resolvedArt)) idx to s.copy(artworkUrl = resolvedArt) else null
                            }
                        }
                    }.awaitAll().filterNotNull()
                    if (resolved.isNotEmpty()) {
                        resolved.forEach { (idx, s) -> working[idx] = s }
                        val updated = state.copy(topTracks = working.toList())
                        artistCache[key] = updated
                        if (_artistDetail.value.name.equals(artistName, ignoreCase = true)) {
                            _artistDetail.value = updated
                        }
                    }
                }
            }
        }
    }

    private fun loadAlbumDetail(album: AlbumSummary) {
        viewModelScope.launch {
            val key = "${album.artist.lowercase()}|${album.name.lowercase()}"
            albumCache[key]?.let { cached ->
                _albumDetail.value = cached
                return@launch
            }
            _albumDetail.value = AlbumDetailState(
                album = album,
                artworkUrl = album.artworkUrl,
                isLoading = true,
            )
            val apiKey = settings.value.lastfmApiKey
            val (art, tracks) = runCatching {
                metadataApi.fetchAlbumTracks(album.artist, album.name, apiKey)
            }.getOrDefault(album.artworkUrl to emptyList())

            val resolvedArt = art.ifBlank { album.artworkUrl }
            val state = AlbumDetailState(
                album = album.copy(artworkUrl = resolvedArt),
                artworkUrl = resolvedArt,
                tracks = tracks,
                isLoading = false,
            )
            albumCache[key] = state
            _albumDetail.value = state
        }
    }

    // ---------- Search & Spotify Import ----------

    fun updateSearchQuery(query: String) {
        _search.update { it.copy(query = query) }
        if (query.isBlank()) {
            _search.update { it.copy(hasSearched = false, results = SearchResults(), error = null) }
        }
    }

    fun setSearchSegment(segment: Int) {
        _search.update { it.copy(activeSegment = segment) }
    }

    fun submitSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _search.value.query).trim()
        if (q.isEmpty()) return
        _search.update { it.copy(query = q, isSearching = true, hasSearched = true, error = null) }
        localStore.addRecentSearch(q)

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            try {
                val cfg = settings.value
                val res = metadataApi.searchCatalog(q, cfg.spotifyClientId, cfg.spotifyClientSecret)
                _search.update { it.copy(isSearching = false, results = res, error = null) }
                if (res.importedPlaylist != null) {
                    val saved = localStore.createPlaylist(
                        name = res.importedPlaylist.name,
                        tracks = res.importedPlaylist.tracks,
                        image = res.importedPlaylist.customImage,
                    )
                    emitMessage("Imported playlist \"${saved.name}\" (${saved.tracks.size} tracks)")
                    enrichPlaylistTracksArtwork(saved.id)
                    pushRoute(DetailRoute.PlaylistDetail(saved.id))
                } else if (res.importedAlbum != null) {
                    val (alb, tracks) = res.importedAlbum
                    albumCache["${alb.artist.lowercase()}|${alb.name.lowercase()}"] = AlbumDetailState(
                        album = alb,
                        artworkUrl = alb.artworkUrl,
                        tracks = tracks,
                        isLoading = false,
                    )
                    pushRoute(DetailRoute.AlbumDetail(alb))
                }
            } catch (e: Exception) {
                _search.update {
                    it.copy(isSearching = false, error = e.message ?: "Search failed")
                }
            }
        }
    }

    fun removeRecentSearch(q: String) = localStore.removeRecentSearch(q)
    fun clearRecentSearches() = localStore.clearRecentSearches()

    fun importSpotifyPlaylist(url: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val cfg = settings.value
                val pl = metadataApi.resolveSpotifyPlaylist(url, cfg.spotifyClientId, cfg.spotifyClientSecret)
                val saved = localStore.createPlaylist(pl.name, pl.tracks, pl.customImage)
                emitMessage("Imported \"${saved.name}\" (${saved.tracks.size} tracks)")
                enrichPlaylistTracksArtwork(saved.id)
                onDone(true)
                pushRoute(DetailRoute.PlaylistDetail(saved.id))
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to import Spotify link")
                onDone(false)
            }
        }
    }

    // ---------- Playback Engine ----------

    fun playSong(
        song: Song,
        queue: List<Song>? = null,
        startIndex: Int? = null,
        openPlayer: Boolean = false,
    ) {
        val nextQueue = when {
            queue != null && queue.isNotEmpty() -> queue
            _playback.value.queue.any { it.key == song.key } -> _playback.value.queue
            else -> listOf(song)
        }
        val idx = startIndex?.coerceIn(0, nextQueue.lastIndex)
            ?: nextQueue.indexOfFirst { it.key == song.key }.takeIf { it >= 0 }
            ?: 0

        _playback.update {
            it.copy(
                currentSong = song,
                queue = nextQueue,
                queueIndex = idx,
                positionMs = 0L,
                durationMs = song.durationSecs * 1000L,
                isResolving = true,
                isBuffering = true,
                playbackError = null,
            )
        }
        if (openPlayer) _nowPlayingOpen.value = true
        retriedStreamForKey = null
        startPlaybackForSong(song, forceRefresh = false)
    }

    fun playTrackList(tracks: List<Song>, shuffle: Boolean = false) {
        if (tracks.isEmpty()) {
            emitMessage("No tracks to play")
            return
        }
        val list = if (shuffle) tracks.shuffled() else tracks
        _playback.update { it.copy(shuffleEnabled = shuffle) }
        playSong(list.first(), queue = list, startIndex = 0)
    }

    private fun startPlaybackForSong(song: Song, forceRefresh: Boolean = false) {
        val seq = ++playRequestSeq
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                val localPath = song.localPath?.takeIf { File(it).isFile }
                    ?: localStore.getDownloadedPath(song.key)

                val mediaUri: Uri
                val isOffline: Boolean
                var enrichedSong = song

                if (localPath != null) {
                    mediaUri = Uri.fromFile(File(localPath))
                    isOffline = true
                } else {
                    isOffline = false
                    val videoId = song.videoId?.takeIf { it.isNotBlank() }
                        ?: ytExtractor.resolveVideoId(
                            query = "${song.title} ${song.artist}",
                            title = song.title,
                            artist = song.artist,
                            durationSecs = song.durationSecs,
                        )
                    if (seq != playRequestSeq) return@launch
                    val extracted = ytExtractor.extractAudioStream(videoId, forceRefresh = forceRefresh)
                    if (seq != playRequestSeq) return@launch

                    enrichedSong = song.copy(videoId = videoId)
                    PlaybackBridge.currentUserAgent = extracted.userAgent
                    mediaUri = Uri.parse(extracted.url)
                }

                // Wait briefly if MediaController is still connecting on cold start
                var ctrl = mediaController
                var attempts = 0
                while (ctrl == null && attempts < 20) {
                    delay(100L)
                    ctrl = mediaController
                    attempts++
                }
                if (ctrl == null) {
                    throw IllegalStateException("Audio service not ready yet")
                }

                val metadata = MediaMetadata.Builder()
                    .setTitle(enrichedSong.title)
                    .setArtist(enrichedSong.artist)
                    .setAlbumTitle(enrichedSong.album.ifBlank { null })
                    .apply {
                        if (isUsableArtworkUrl(enrichedSong.artworkUrl)) {
                            setArtworkUri(Uri.parse(enrichedSong.artworkUrl))
                        }
                    }
                    .build()

                val mediaItem = MediaItem.Builder()
                    .setMediaId(enrichedSong.key)
                    .setUri(mediaUri)
                    .setMediaMetadata(metadata)
                    .build()

                ctrl.setMediaItem(mediaItem)
                ctrl.prepare()
                ctrl.play()

                _playback.update {
                    it.copy(
                        currentSong = enrichedSong,
                        isResolving = false,
                        isLocalOffline = isOffline,
                        playbackError = null,
                    )
                }

                localStore.recordPlay(enrichedSong)
                loadAuxiliaryTrackData(enrichedSong, seq)
            } catch (e: Exception) {
                if (seq != playRequestSeq) return@launch
                val msg = e.message ?: "Unable to stream track"
                _playback.update {
                    it.copy(
                        isResolving = false,
                        isBuffering = false,
                        isPlaying = false,
                        playbackError = msg,
                    )
                }
                emitMessage(msg)
            }
        }
    }

    private fun loadAuxiliaryTrackData(song: Song, seq: Long) {
        auxDataJob?.cancel()
        auxDataJob = viewModelScope.launch {
            _lyrics.value = null
            _lyricsError.value = null
            _lyricsLoading.value = true
            _currentMetadata.value = null

            val apiKey = settings.value.lastfmApiKey

            // 1. Resolve missing artwork & update active song + queue + persisted library/history
            launch(Dispatchers.IO) {
                if (!isUsableArtworkUrl(song.artworkUrl)) {
                    val art = runCatching {
                        metadataApi.resolveArtwork(song.artist, song.title, song.album)
                    }.getOrDefault("")
                    if (isUsableArtworkUrl(art)) {
                        localStore.updateTrackArtworkEverywhere(song.key, art)
                        if (seq == playRequestSeq) {
                            withContext(Dispatchers.Main) {
                                _playback.update { state ->
                                    if (state.currentSong?.key == song.key) {
                                        state.copy(
                                            currentSong = state.currentSong.copy(artworkUrl = art),
                                            queue = state.queue.map {
                                                if (it.key == song.key) it.copy(artworkUrl = art) else it
                                            },
                                        )
                                    } else state
                                }
                            }
                        }
                    }
                }
            }

            // 2. Fetch Track Info / Tags / Wiki
            launch(Dispatchers.IO) {
                val meta = runCatching {
                    metadataApi.fetchTrackMetadata(song.artist, song.title, apiKey)
                }.getOrNull()
                if (seq == playRequestSeq && meta != null) {
                    _currentMetadata.value = meta
                    if (meta.album.isNotBlank() && _playback.value.currentSong?.album.isNullOrBlank()) {
                        _playback.update { state ->
                            state.currentSong?.let { cur ->
                                state.copy(currentSong = cur.copy(album = meta.album))
                            } ?: state
                        }
                    }
                }
            }

            // 3. Fetch Synced Lyrics (LRCLIB -> lyrics.ovh)
            launch(Dispatchers.IO) {
                try {
                    val payload = metadataApi.fetchLyrics(song.artist, song.title, song.durationSecs)
                    if (seq == playRequestSeq) {
                        _lyrics.value = payload
                        _lyricsLoading.value = false
                    }
                } catch (e: Exception) {
                    if (seq == playRequestSeq) {
                        _lyricsError.value = e.message ?: "No lyrics found"
                        _lyricsLoading.value = false
                    }
                }
            }

            // 4. Fetch Similar Tracks for Autoplay Radio
            launch(Dispatchers.IO) {
                val similar = runCatching {
                    metadataApi.fetchSimilarTracks(song.artist, song.title, apiKey, limit = 12)
                }.getOrDefault(emptyList())
                if (seq == playRequestSeq) {
                    _similarTracks.value = similar
                }
            }
        }
    }

    fun togglePlayPause() {
        val ctrl = mediaController ?: return
        if (ctrl.isPlaying) {
            ctrl.pause()
        } else {
            if (ctrl.playbackState == Player.STATE_IDLE && _playback.value.currentSong != null) {
                startPlaybackForSong(_playback.value.currentSong!!)
            } else {
                ctrl.play()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        mediaController?.seekTo(clamped)
        _playback.update { it.copy(positionMs = clamped) }
    }

    fun skipNext() {
        val state = _playback.value
        val queue = state.queue
        if (queue.isEmpty()) return

        val nextIdx = when {
            state.shuffleEnabled && queue.size > 1 -> {
                val candidates = queue.indices.filter { it != state.queueIndex }
                candidates.random()
            }
            state.queueIndex + 1 < queue.size -> state.queueIndex + 1
            state.repeatMode == RepeatMode.ALL -> 0
            else -> -1
        }

        if (nextIdx >= 0) {
            playSong(queue[nextIdx], queue = queue, startIndex = nextIdx)
        } else if (settings.value.autoplaySimilar) {
            autoplayNextSimilar()
        }
    }

    fun skipPrevious() {
        val state = _playback.value
        if (state.positionMs > 3_500L) {
            seekTo(0L)
            return
        }
        val queue = state.queue
        if (queue.isEmpty()) return
        val prevIdx = when {
            state.queueIndex - 1 >= 0 -> state.queueIndex - 1
            state.repeatMode == RepeatMode.ALL -> queue.lastIndex
            else -> 0
        }
        playSong(queue[prevIdx], queue = queue, startIndex = prevIdx)
    }

    private fun handleTrackEnded() {
        val state = _playback.value
        if (state.repeatMode == RepeatMode.ONE && state.currentSong != null) {
            seekTo(0L)
            mediaController?.play()
            return
        }
        skipNext()
    }

    private fun autoplayNextSimilar() {
        val existingKeys = _playback.value.queue.map { it.key }.toSet()
        val candidate = _similarTracks.value.firstOrNull { it.key !in existingKeys }
        if (candidate != null) {
            val updated = _playback.value.queue + candidate
            playSong(candidate, queue = updated, startIndex = updated.lastIndex)
            emitMessage("Autoplay: ${candidate.title} — ${candidate.artist}")
        }
    }

    fun toggleShuffle() {
        _playback.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _playback.update { state ->
            val next = when (state.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            state.copy(repeatMode = next)
        }
    }

    // ---------- Queue Operations ----------

    fun playNext(song: Song) {
        val state = _playback.value
        if (state.currentSong == null || state.queue.isEmpty()) {
            playSong(song)
            return
        }
        val insertAt = (state.queueIndex + 1).coerceIn(0, state.queue.size)
        val updated = state.queue.toMutableList().apply { add(insertAt, song) }
        _playback.update { it.copy(queue = updated) }
        emitMessage("Playing next: ${song.title}")
    }

    fun addToQueue(song: Song) {
        val state = _playback.value
        if (state.currentSong == null || state.queue.isEmpty()) {
            playSong(song)
            return
        }
        _playback.update { it.copy(queue = it.queue + song) }
        emitMessage("Added to queue: ${song.title}")
    }

    fun removeFromQueue(index: Int) {
        val state = _playback.value
        if (index !in state.queue.indices) return
        val updated = state.queue.toMutableList().apply { removeAt(index) }
        val nextIndex = when {
            updated.isEmpty() -> -1
            index < state.queueIndex -> state.queueIndex - 1
            index == state.queueIndex -> state.queueIndex.coerceAtMost(updated.lastIndex)
            else -> state.queueIndex
        }
        _playback.update { it.copy(queue = updated, queueIndex = nextIndex) }
    }

    fun moveQueueItem(from: Int, to: Int) {
        val state = _playback.value
        if (from !in state.queue.indices || to !in state.queue.indices || from == to) return
        val updated = state.queue.toMutableList()
        val moved = updated.removeAt(from)
        updated.add(to, moved)
        val currentKey = state.currentSong?.key
        val newIdx = updated.indexOfFirst { it.key == currentKey }.takeIf { it >= 0 } ?: state.queueIndex
        _playback.update { it.copy(queue = updated, queueIndex = newIdx) }
    }

    fun clearUpcomingQueue() {
        val state = _playback.value
        val cur = state.currentSong ?: return
        _playback.update { it.copy(queue = listOf(cur), queueIndex = 0) }
        emitMessage("Cleared upcoming queue")
    }

    // ---------- Sleep Timer ----------

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _playback.update { it.copy(sleepTimerRemainingMs = 0L) }
            emitMessage("Sleep timer cancelled")
            return
        }
        val totalMs = minutes * 60_000L
        _playback.update { it.copy(sleepTimerRemainingMs = totalMs) }
        emitMessage("Sleep timer set for $minutes min")
        sleepTimerJob = viewModelScope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1_000L)
                remaining = (remaining - 1_000L).coerceAtLeast(0L)
                _playback.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                mediaController?.pause()
                emitMessage("Sleep timer paused playback")
            }
        }
    }

    // ---------- Playlists, Likes & Downloads ----------

    fun isLiked(song: Song): Boolean = localStore.isLiked(song)

    fun toggleLike(song: Song) {
        val liked = localStore.toggleLike(song)
        emitMessage(if (liked) "Saved to Liked Songs" else "Removed from Liked Songs")
    }

    fun createPlaylist(name: String): Playlist {
        val pl = localStore.createPlaylist(name)
        emitMessage("Created playlist \"${pl.name}\"")
        return pl
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        localStore.renamePlaylist(playlistId, newName)
        emitMessage("Renamed playlist")
    }

    fun deletePlaylist(playlistId: String) {
        localStore.deletePlaylist(playlistId)
        emitMessage("Playlist deleted")
    }

    fun addTrackToPlaylist(playlistId: String, song: Song) {
        val pl = playlists.value.firstOrNull { it.id == playlistId }
        localStore.addTrackToPlaylist(playlistId, song)
        emitMessage("Added to ${pl?.name ?: "playlist"}")
    }

    fun removeTrackFromPlaylist(playlistId: String, trackKey: String) {
        localStore.removeTrackFromPlaylist(playlistId, trackKey)
        emitMessage("Removed from playlist")
    }

    fun downloadTrack(song: Song) {
        if (localStore.getDownloadedPath(song.key) != null) {
            emitMessage("Already saved offline")
            return
        }
        if (downloader.enqueue(song, settings.value.lastfmApiKey)) {
            emitMessage("Downloading \"${song.title}\"...")
        }
    }

    fun downloadTracks(songs: List<Song>) {
        val started = downloader.enqueueBatch(songs, settings.value.lastfmApiKey)
        emitMessage(
            if (started > 0) "Queued $started track${if (started == 1) "" else "s"} for offline download"
            else "All tracks are already downloaded",
        )
    }

    fun dismissDownloadTask(key: String) = downloader.dismissTask(key)

    fun removeDownload(key: String) {
        localStore.removeDownload(key)
        emitMessage("Removed offline file")
    }

    fun clearAllDownloads() {
        localStore.clearAllDownloads()
        emitMessage("Cleared all offline downloads")
    }

    fun fixAllDownloadedMetadata() {
        if (_isFixingMetadata.value) return
        viewModelScope.launch {
            _isFixingMetadata.value = true
            _fixMetadataProgress.value = "Scanning library..."
            val fixed = downloader.fixAllDownloadedMetadata(settings.value.lastfmApiKey) { cur, total ->
                _fixMetadataProgress.value = "Tagging $cur / $total..."
            }
            _isFixingMetadata.value = false
            _fixMetadataProgress.value = ""
            emitMessage("Updated tags & cover art for $fixed track${if (fixed == 1) "" else "s"}")
        }
    }

    // ---------- Settings, Equalizer, Backup & Profile ----------

    fun updateProfileName(name: String) {
        localStore.updateSettings { it.copy(profileName = name.trim().ifEmpty { "Listener" }) }
        emitMessage("Profile updated")
    }

    fun setTheme(themeId: AppThemeId) {
        localStore.updateSettings { it.copy(themeId = themeId, customAccentHex = null) }
    }

    fun setCustomAccent(accentHex: Long?) {
        localStore.updateSettings { it.copy(customAccentHex = accentHex) }
    }

    fun setAutoplaySimilar(enabled: Boolean) {
        localStore.updateSettings { it.copy(autoplaySimilar = enabled) }
    }

    fun updateApiKeys(lastfmKey: String, spotifyClientId: String, spotifyClientSecret: String) {
        localStore.updateSettings {
            it.copy(
                lastfmApiKey = lastfmKey.trim(),
                spotifyClientId = spotifyClientId.trim(),
                spotifyClientSecret = spotifyClientSecret.trim(),
            )
        }
        emitMessage("API keys saved")
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        val next = settings.value.equalizer.copy(enabled = enabled)
        applyEqualizerSettings(next)
    }

    fun selectEqualizerPreset(presetName: String) {
        val levels = EqPresets.presets[presetName] ?: return
        val next = settings.value.equalizer.copy(
            enabled = true,
            presetName = presetName,
            bandLevelsDb = levels,
        )
        applyEqualizerSettings(next)
    }

    fun updateEqualizerBand(bandIndex: Int, db: Float) {
        val current = settings.value.equalizer
        val bands = current.bandLevelsDb.toMutableList()
        while (bands.size < 5) bands.add(0f)
        if (bandIndex in bands.indices) {
            bands[bandIndex] = db.coerceIn(-12f, 12f)
        }
        val next = current.copy(
            enabled = true,
            presetName = "Custom",
            bandLevelsDb = bands,
        )
        applyEqualizerSettings(next)
    }

    private fun applyEqualizerSettings(next: EqualizerSettings) {
        localStore.updateSettings { it.copy(equalizer = next) }
        PlaybackBridge.equalizerUpdates.value = next
    }

    fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val audioBytes = localStore.cacheSizeBytes()
            val coilDir = File(app.cacheDir, "coil-image-cache")
            val imgBytes = coilDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            _cacheSizeBytes.value = audioBytes + imgBytes
        }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            localStore.clearAudioCache()
            File(app.cacheDir, "coil-image-cache").listFiles()?.forEach { it.deleteRecursively() }
            refreshCacheSize()
            emitMessage("Cache cleared")
        }
    }

    fun clearHistory() {
        localStore.clearHistory()
        emitMessage("Listening history cleared")
    }

    fun exportBackupJson(): String = localStore.exportBackupJson()

    fun importBackupJson(rawJson: String) {
        runCatching {
            localStore.importBackupJson(rawJson)
            PlaybackBridge.equalizerUpdates.value = localStore.settings.value.equalizer
            emitMessage("Backup restored successfully")
        }.onFailure { e ->
            emitMessage("Invalid backup file: ${e.message}")
        }
    }

    fun wipeAllData(deleteDownloads: Boolean) {
        localStore.wipeAllData(deleteDownloads)
        PlaybackBridge.equalizerUpdates.value = EqualizerSettings()
        refreshCacheSize()
        emitMessage("All app data reset")
    }

    // ---------- Listening Insights, Wrapped & Tarot Archetype ----------

    fun computeInsights(historyMap: Map<String, TrackHistoryEntry>): ListeningInsights {
        if (historyMap.isEmpty()) return ListeningInsights()

        val entries = historyMap.values.toList()
        val totalPlays = entries.sumOf { it.playCount }
        val totalSecs = entries.sumOf { entry ->
            val dur = if (entry.durationSecs > 0L) entry.durationSecs else 210L
            dur * entry.playCount
        }
        val topTracks = entries.sortedByDescending { it.playCount }.take(10)
        val artistCounts = entries.groupBy { it.artist.ifBlank { "Unknown" } }
            .mapValues { (_, list) -> list.sumOf { it.playCount } }
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
        val recentHistory = entries.sortedByDescending { it.lastPlayedAt }.take(25)

        val hourBuckets = IntArray(4) // 0=Night(0-5), 1=Morning(6-11), 2=Afternoon(12-17), 3=Evening(18-23)
        val cal = Calendar.getInstance()
        entries.flatMap { it.playTimestamps }.forEach { ts ->
            cal.timeInMillis = ts * 1000L
            val h = cal.get(Calendar.HOUR_OF_DAY)
            hourBuckets[h / 6]++
        }
        val peakBucket = hourBuckets.indices.maxByOrNull { hourBuckets[it] } ?: 3
        val peakLabel = when (peakBucket) {
            0 -> "After Midnight"
            1 -> "Morning Ritual"
            2 -> "Daylight Flow"
            else -> "Evening Sessions"
        }

        val topArtistName = artistCounts.firstOrNull()?.first ?: "Sound"
        val diversityRatio = entries.size.toFloat() / totalPlays.coerceAtLeast(1).toFloat()
        val seed = abs(topArtistName.hashCode() + entries.size * 31 + peakBucket * 7)

        val tarotDeck = listOf(
            TarotReading(
                numeral = "I",
                cardName = "The Midnight Alchemist",
                archetype = "Deep-Cut Devotee",
                reading = "Anchored by $topArtistName, you loop tracks until every layer reveals itself. Your sessions peak during $peakLabel.",
                auraColorHex = 0xFF6C8CFF,
            ),
            TarotReading(
                numeral = "VII",
                cardName = "The Neon Wanderer",
                archetype = "Genre Nomad",
                reading = "With ${artistCounts.size} artists across $totalPlays spins, you refuse to stay in one lane. Expect sudden obsessions soon.",
                auraColorHex = 0xFF2EC4B6,
            ),
            TarotReading(
                numeral = "IX",
                cardName = "The Velvet Archivist",
                archetype = "Curator of Moods",
                reading = "You build sonic sanctuaries around $topArtistName. Every track in your rotation carries deliberate emotional gravity.",
                auraColorHex = 0xFFFF4D6D,
            ),
            TarotReading(
                numeral = "XIV",
                cardName = "The Pulse Weaver",
                archetype = "Momentum Seeker",
                reading = "Your $peakLabel cadence keeps energy moving forward. When a hook clicks, it owns your queue for days.",
                auraColorHex = 0xFFF5A623,
            ),
            TarotReading(
                numeral = "XVII",
                cardName = "The Echo Oracle",
                archetype = "Atmospheric Dreamer",
                reading = "Drawn to texture and resonance, $topArtistName guides your frequency across ${totalSecs / 60L} minutes of listening.",
                auraColorHex = 0xFF9B5DE5,
            ),
            TarotReading(
                numeral = "XXI",
                cardName = "The Horizon Chaser",
                archetype = "Soundtrack Architect",
                reading = "High curiosity meets sharp taste. Your discovery ratio (${(diversityRatio * 100).toInt()}%) keeps your library alive.",
                auraColorHex = 0xFF1DB954,
            ),
        )

        val chosenTarot = when {
            diversityRatio > 0.72f -> tarotDeck[1]
            peakBucket == 0 -> tarotDeck[0]
            else -> tarotDeck[seed % tarotDeck.size]
        }

        return ListeningInsights(
            totalPlays = totalPlays,
            totalMinutes = (totalSecs / 60L).coerceAtLeast(1L),
            uniqueTracks = entries.size,
            uniqueArtists = artistCounts.size,
            topTracks = topTracks,
            topArtists = artistCounts.take(8),
            recentHistory = recentHistory,
            peakHourLabel = peakLabel,
            tarot = chosenTarot,
        )
    }

    override fun onCleared() {
        mediaController?.release()
        mediaController = null
        super.onCleared()
    }
}
