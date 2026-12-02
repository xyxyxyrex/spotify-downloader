package com.spotdl.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spotdl.android.data.model.Song
import com.spotdl.android.ui.DetailRoute
import com.spotdl.android.ui.MainTab
import com.spotdl.android.ui.SpotDlViewModel
import com.spotdl.android.ui.components.AddToPlaylistSheet
import com.spotdl.android.ui.components.CreatePlaylistDialog
import com.spotdl.android.ui.components.EqualizerSheet
import com.spotdl.android.ui.components.ImportSpotifyDialog
import com.spotdl.android.ui.components.LiquidGlassNavBar
import com.spotdl.android.ui.components.LiquidMiniPlayerBar
import com.spotdl.android.ui.components.SleepTimerSheet
import com.spotdl.android.ui.components.TrackActionSheet
import com.spotdl.android.ui.components.TrackInfoSheet
import com.spotdl.android.ui.screens.AlbumDetailScreen
import com.spotdl.android.ui.screens.ArtistDetailScreen
import com.spotdl.android.ui.screens.CollectionDetailScreen
import com.spotdl.android.ui.screens.DownloadsScreen
import com.spotdl.android.ui.screens.HomeScreen
import com.spotdl.android.ui.screens.LibraryScreen
import com.spotdl.android.ui.screens.NowPlayingSheet
import com.spotdl.android.ui.screens.PlaylistDetailScreen
import com.spotdl.android.ui.screens.ProfileScreen
import com.spotdl.android.ui.screens.SearchScreen
import com.spotdl.android.ui.screens.SettingsScreen
import com.spotdl.android.ui.screens.WrappedStoryScreen
import com.spotdl.android.ui.theme.SpotDlTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SpotDlViewModel by viewModels()

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* optional notification permission */ }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(viewModel.exportBackupJson().toByteArray(Charsets.UTF_8))
                }
                viewModel.emitMessage("Backup exported")
            }.onFailure { e ->
                viewModel.emitMessage("Export failed: ${e.message}")
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    viewModel.importBackupJson(raw)
                }
            }.onFailure { e ->
                viewModel.emitMessage("Import failed: ${e.message}")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        requestNotificationPermissionIfNeeded()

        setContent {
            SpotDlAppRoot(
                viewModel = viewModel,
                onExportBackup = { exportBackupLauncher.launch("spotdl-backup.json") },
                onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun SpotDlAppRoot(
    viewModel: SpotDlViewModel,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val history by viewModel.history.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val downloadTasks by viewModel.downloadTasks.collectAsState()

    val selectedTab by viewModel.selectedTab.collectAsState()
    val detailStack by viewModel.detailStack.collectAsState()
    val nowPlayingOpen by viewModel.nowPlayingOpen.collectAsState()
    val playback by viewModel.playback.collectAsState()

    val lyrics by viewModel.lyrics.collectAsState()
    val lyricsLoading by viewModel.lyricsLoading.collectAsState()
    val lyricsError by viewModel.lyricsError.collectAsState()
    val currentMetadata by viewModel.currentMetadata.collectAsState()
    val similarTracks by viewModel.similarTracks.collectAsState()

    val homeState by viewModel.home.collectAsState()
    val searchState by viewModel.search.collectAsState()
    val artistState by viewModel.artistDetail.collectAsState()
    val albumState by viewModel.albumDetail.collectAsState()
    val collectionState by viewModel.collectionDetail.collectAsState()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsState()
    val isFixingMetadata by viewModel.isFixingMetadata.collectAsState()
    val fixProgress by viewModel.fixMetadataProgress.collectAsState()

    val insights = remember(history) { viewModel.computeInsights(history) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Global modal states
    var actionSheetSong by remember { mutableStateOf<Pair<Song, String?>?>(null) }
    var addToPlaylistSong by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var showImportSpotify by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showTrackInfo by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val topRoute = detailStack.lastOrNull()
    val canPop = nowPlayingOpen || detailStack.isNotEmpty() || selectedTab != MainTab.HOME
    BackHandler(enabled = canPop) {
        viewModel.popRoute()
    }

    val navItems = remember {
        listOf(
            MainTab.HOME to Icons.Rounded.Home,
            MainTab.SEARCH to Icons.Rounded.Search,
            MainTab.LIBRARY to Icons.Rounded.LibraryMusic,
            MainTab.DOWNLOADS to Icons.Rounded.Download,
            MainTab.PROFILE to Icons.Rounded.Person,
        )
    }

    SpotDlTheme(settings = settings) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            if (topRoute is DetailRoute.WrappedStory) {
                WrappedStoryScreen(
                    profileName = settings.profileName,
                    insights = insights,
                    onClose = { viewModel.popRoute() },
                )
            } else {
                // Live Backdrop layer capturing the full-bleed scrollable app canvas so the
                // floating Liquid Glass Mini-Player and Liquid Glass Navbar refract live content!
                val contentBackdrop = rememberLayerBackdrop()
                val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val floatingDockHeight = if (playback.currentSong != null) 152.dp else 86.dp
                val bottomPad = navBarBottomInset + floatingDockHeight

                Box(modifier = Modifier.fillMaxSize()) {
                    // Full-bleed scrollable content rendered into the Backdrop layer
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(contentBackdrop),
                    ) {
                        when (topRoute) {
                            is DetailRoute.PlaylistDetail -> {
                                val pl = playlists.firstOrNull { it.id == topRoute.playlistId }
                                PlaylistDetailScreen(
                                    playlist = pl,
                                    downloads = downloads,
                                    downloadTasks = downloadTasks,
                                    playback = playback,
                                    bottomPadding = bottomPad,
                                    onBack = { viewModel.popRoute() },
                                    onPlayAll = viewModel::playTrackList,
                                    onDownloadAll = viewModel::downloadTracks,
                                    onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                    onTrackMore = { s -> actionSheetSong = s to topRoute.playlistId },
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                )
                            }
                            is DetailRoute.CollectionDetail -> {
                                CollectionDetailScreen(
                                    state = collectionState,
                                    downloads = downloads,
                                    downloadTasks = downloadTasks,
                                    playback = playback,
                                    bottomPadding = bottomPad,
                                    onBack = { viewModel.popRoute() },
                                    onPlayAll = viewModel::playTrackList,
                                    onDownloadAll = viewModel::downloadTracks,
                                    onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                    onTrackMore = { s -> actionSheetSong = s to null },
                                )
                            }
                            is DetailRoute.ArtistDetail -> {
                                ArtistDetailScreen(
                                    state = artistState,
                                    downloads = downloads,
                                    downloadTasks = downloadTasks,
                                    playback = playback,
                                    bottomPadding = bottomPad,
                                    onBack = { viewModel.popRoute() },
                                    onPlayAll = viewModel::playTrackList,
                                    onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                    onTrackMore = { s -> actionSheetSong = s to null },
                                    onOpenAlbum = { alb -> viewModel.pushRoute(DetailRoute.AlbumDetail(alb)) },
                                )
                            }
                            is DetailRoute.AlbumDetail -> {
                                AlbumDetailScreen(
                                    state = albumState,
                                    downloads = downloads,
                                    downloadTasks = downloadTasks,
                                    playback = playback,
                                    bottomPadding = bottomPad,
                                    onBack = { viewModel.popRoute() },
                                    onOpenArtist = { artistName -> viewModel.pushRoute(DetailRoute.ArtistDetail(artistName)) },
                                    onPlayAll = viewModel::playTrackList,
                                    onDownloadAll = viewModel::downloadTracks,
                                    onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                    onTrackMore = { s -> actionSheetSong = s to null },
                                )
                            }
                            is DetailRoute.Settings -> {
                                SettingsScreen(
                                    settings = settings,
                                    cacheSizeBytes = cacheSizeBytes,
                                    sleepTimerRemainingMs = playback.sleepTimerRemainingMs,
                                    bottomPadding = bottomPad,
                                    onBack = { viewModel.popRoute() },
                                    onSelectTheme = viewModel::setTheme,
                                    onSelectCustomAccent = viewModel::setCustomAccent,
                                    onToggleAutoplay = viewModel::setAutoplaySimilar,
                                    onOpenEqualizer = { showEqualizer = true },
                                    onOpenSleepTimer = { showSleepTimer = true },
                                    onSaveApiKeys = viewModel::updateApiKeys,
                                    onClearCache = viewModel::clearCache,
                                    onExportBackup = onExportBackup,
                                    onImportBackup = onImportBackup,
                                    onWipeAllData = viewModel::wipeAllData,
                                )
                            }
                            null -> {
                                when (selectedTab) {
                                    MainTab.HOME -> HomeScreen(
                                        home = homeState,
                                        playlists = playlists,
                                        history = history,
                                        downloads = downloads,
                                        downloadTasks = downloadTasks,
                                        playback = playback,
                                        profileName = settings.profileName,
                                        bottomPadding = bottomPad,
                                        onSelectFilter = viewModel::setHomeFilter,
                                        onRefresh = { viewModel.loadHomeContent(force = true) },
                                        onOpenSettings = { viewModel.pushRoute(DetailRoute.Settings) },
                                        onOpenDownloads = { viewModel.selectTab(MainTab.DOWNLOADS) },
                                        onOpenPlaylist = { pl -> viewModel.pushRoute(DetailRoute.PlaylistDetail(pl.id)) },
                                        onOpenCollection = { col -> viewModel.pushRoute(DetailRoute.CollectionDetail(col)) },
                                        onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                        onTrackMore = { s -> actionSheetSong = s to null },
                                    )
                                    MainTab.SEARCH -> SearchScreen(
                                        search = searchState,
                                        recentSearches = recentSearches,
                                        downloads = downloads,
                                        downloadTasks = downloadTasks,
                                        playback = playback,
                                        bottomPadding = bottomPad,
                                        onQueryChange = viewModel::updateSearchQuery,
                                        onSubmitSearch = viewModel::submitSearch,
                                        onSegmentChange = viewModel::setSearchSegment,
                                        onRemoveRecent = viewModel::removeRecentSearch,
                                        onClearRecent = viewModel::clearRecentSearches,
                                        onOpenImportSpotify = { showImportSpotify = true },
                                        onOpenCollection = { col -> viewModel.pushRoute(DetailRoute.CollectionDetail(col)) },
                                        onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                        onTrackMore = { s -> actionSheetSong = s to null },
                                        onOpenAlbum = { alb -> viewModel.pushRoute(DetailRoute.AlbumDetail(alb)) },
                                        onOpenArtist = { art -> viewModel.pushRoute(DetailRoute.ArtistDetail(art.name, art.artworkUrl)) },
                                    )
                                    MainTab.LIBRARY -> LibraryScreen(
                                        playlists = playlists,
                                        downloadsCount = downloads.size,
                                        bottomPadding = bottomPad,
                                        onOpenPlaylist = { pl -> viewModel.pushRoute(DetailRoute.PlaylistDetail(pl.id)) },
                                        onPlayPlaylist = { pl -> viewModel.playTrackList(pl.tracks, false) },
                                        onCreatePlaylist = { showCreatePlaylist = true },
                                        onImportSpotify = { showImportSpotify = true },
                                        onOpenDownloads = { viewModel.selectTab(MainTab.DOWNLOADS) },
                                    )
                                    MainTab.DOWNLOADS -> DownloadsScreen(
                                        downloads = downloads,
                                        downloadTasks = downloadTasks,
                                        playback = playback,
                                        isFixingMetadata = isFixingMetadata,
                                        fixProgress = fixProgress,
                                        bottomPadding = bottomPad,
                                        onPlayAll = viewModel::playTrackList,
                                        onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                        onTrackMore = { s -> actionSheetSong = s to null },
                                        onDismissTask = viewModel::dismissDownloadTask,
                                        onFixAllMetadata = viewModel::fixAllDownloadedMetadata,
                                        onClearAllDownloads = viewModel::clearAllDownloads,
                                    )
                                    MainTab.PROFILE -> ProfileScreen(
                                        profileName = settings.profileName,
                                        insights = insights,
                                        downloads = downloads,
                                        downloadTasks = downloadTasks,
                                        playback = playback,
                                        bottomPadding = bottomPad,
                                        onUpdateProfileName = viewModel::updateProfileName,
                                        onOpenSettings = { viewModel.pushRoute(DetailRoute.Settings) },
                                        onOpenWrappedStory = { viewModel.pushRoute(DetailRoute.WrappedStory) },
                                        onOpenArtist = { name -> viewModel.pushRoute(DetailRoute.ArtistDetail(name)) },
                                        onPlaySong = { s, list -> viewModel.playSong(s, list) },
                                        onTrackMore = { s -> actionSheetSong = s to null },
                                        onClearHistory = viewModel::clearHistory,
                                    )
                                }
                            }
                            DetailRoute.WrappedStory -> Unit
                        }
                    }

                    // Floating Liquid Glass Dock (Snackbar + Liquid Mini-Player + Liquid Glass Navbar)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )

                        if (playback.currentSong != null) {
                            val cur = playback.currentSong!!
                            LiquidMiniPlayerBar(
                                playback = playback,
                                isLiked = viewModel.isLiked(cur),
                                backdrop = contentBackdrop,
                                onOpenNowPlaying = { viewModel.setNowPlayingOpen(true) },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                onSkipPrevious = viewModel::skipPrevious,
                                onToggleLike = { viewModel.toggleLike(cur) },
                            )
                        }

                        LiquidGlassNavBar(
                            tabs = navItems,
                            selectedIndex = navItems.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0),
                            backdrop = contentBackdrop,
                            onSelectTab = viewModel::selectTab,
                        )
                    }

                    // Full-screen Now Playing overlay
                    AnimatedVisibility(
                        visible = nowPlayingOpen && playback.currentSong != null,
                        enter = slideInVertically(initialOffsetY = { it }),
                        exit = slideOutVertically(targetOffsetY = { it }),
                    ) {
                        val cur = playback.currentSong
                        if (cur != null) {
                            NowPlayingSheet(
                                playback = playback,
                                isLiked = viewModel.isLiked(cur),
                                isDownloaded = downloads.containsKey(cur.key),
                                downloadTask = downloadTasks[cur.key],
                                eqEnabled = settings.equalizer.enabled,
                                lyrics = lyrics,
                                lyricsLoading = lyricsLoading,
                                lyricsError = lyricsError,
                                similarTracks = similarTracks,
                                onClose = { viewModel.setNowPlayingOpen(false) },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                onSkipPrevious = viewModel::skipPrevious,
                                onSeekTo = viewModel::seekTo,
                                onToggleShuffle = viewModel::toggleShuffle,
                                onCycleRepeat = viewModel::cycleRepeatMode,
                                onToggleLike = { viewModel.toggleLike(cur) },
                                onDownloadOrRemove = {
                                    if (downloads.containsKey(cur.key)) {
                                        viewModel.removeDownload(cur.key)
                                    } else {
                                        viewModel.downloadTrack(cur)
                                    }
                                },
                                onOpenAddToPlaylist = { addToPlaylistSong = cur },
                                onOpenEqualizer = { showEqualizer = true },
                                onOpenSleepTimer = { showSleepTimer = true },
                                onOpenTrackInfo = { showTrackInfo = true },
                                onOpenArtist = { artistName -> viewModel.pushRoute(DetailRoute.ArtistDetail(artistName)) },
                                onPlayQueueIndex = { idx ->
                                    playback.queue.getOrNull(idx)?.let { s ->
                                        viewModel.playSong(s, playback.queue, idx)
                                    }
                                },
                                onMoveQueueItem = viewModel::moveQueueItem,
                                onRemoveQueueItem = viewModel::removeFromQueue,
                                onClearUpcomingQueue = viewModel::clearUpcomingQueue,
                                onPlaySimilarSong = { s -> viewModel.playSong(s, playback.queue + s, playback.queue.size) },
                                onQueueSimilarSong = viewModel::addToQueue,
                            )
                        }
                    }
                }
            }

            // Global Bottom Sheets & Dialogs
            actionSheetSong?.let { (song, playlistContextId) ->
                val isDl = downloads.containsKey(song.key)
                TrackActionSheet(
                    song = song,
                    isLiked = viewModel.isLiked(song),
                    isDownloaded = isDl,
                    showRemoveFromPlaylist = playlistContextId != null,
                    onDismiss = { actionSheetSong = null },
                    onPlayNext = { viewModel.playNext(song) },
                    onAddToQueue = { viewModel.addToQueue(song) },
                    onToggleLike = { viewModel.toggleLike(song) },
                    onAddToPlaylist = { addToPlaylistSong = song },
                    onDownloadOrRemove = {
                        if (isDl) viewModel.removeDownload(song.key) else viewModel.downloadTrack(song)
                    },
                    onGoToArtist = { viewModel.pushRoute(DetailRoute.ArtistDetail(song.artist)) },
                    onRemoveFromPlaylist = playlistContextId?.let { plId ->
                        { viewModel.removeTrackFromPlaylist(plId, song.key) }
                    },
                )
            }

            addToPlaylistSong?.let { song ->
                AddToPlaylistSheet(
                    song = song,
                    playlists = playlists,
                    onDismiss = { addToPlaylistSong = null },
                    onSelectPlaylist = { pl -> viewModel.addTrackToPlaylist(pl.id, song) },
                    onCreateNewPlaylist = { name ->
                        val created = viewModel.createPlaylist(name)
                        viewModel.addTrackToPlaylist(created.id, song)
                    },
                )
            }

            if (showTrackInfo && playback.currentSong != null) {
                val cur = playback.currentSong!!
                TrackInfoSheet(
                    song = cur,
                    metadata = currentMetadata,
                    onDismiss = { showTrackInfo = false },
                    onOpenArtist = {
                        viewModel.setNowPlayingOpen(false)
                        viewModel.pushRoute(DetailRoute.ArtistDetail(cur.artist))
                    },
                )
            }

            if (showEqualizer) {
                EqualizerSheet(
                    eq = settings.equalizer,
                    onDismiss = { showEqualizer = false },
                    onToggleEnabled = viewModel::setEqualizerEnabled,
                    onSelectPreset = viewModel::selectEqualizerPreset,
                    onBandChange = viewModel::updateEqualizerBand,
                )
            }

            if (showSleepTimer) {
                SleepTimerSheet(
                    remainingMs = playback.sleepTimerRemainingMs,
                    onDismiss = { showSleepTimer = false },
                    onSelectMinutes = viewModel::setSleepTimer,
                )
            }

            if (showCreatePlaylist) {
                CreatePlaylistDialog(
                    onDismiss = { showCreatePlaylist = false },
                    onCreate = { viewModel.createPlaylist(it) },
                )
            }

            if (showImportSpotify) {
                ImportSpotifyDialog(
                    onDismiss = { showImportSpotify = false },
                    onImport = { url -> viewModel.importSpotifyPlaylist(url) },
                )
            }
        }
    }
}
