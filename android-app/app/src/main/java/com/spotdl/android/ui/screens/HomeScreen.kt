package com.spotdl.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.HomeCollection
import com.spotdl.android.data.model.LIKED_SONGS_ID
import com.spotdl.android.data.model.Playlist
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.TrackHistoryEntry
import com.spotdl.android.ui.HomeUiState
import com.spotdl.android.ui.PlaybackUiState
import com.spotdl.android.ui.components.CollageArtwork
import com.spotdl.android.ui.components.TrackArtwork
import com.spotdl.android.ui.components.TrackRow
import java.util.Calendar

@Composable
fun HomeScreen(
    home: HomeUiState,
    playlists: List<Playlist>,
    history: Map<String, TrackHistoryEntry>,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    profileName: String,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelectFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenCollection: (HomeCollection) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val recentSongs = remember(history) {
        history.values
            .sortedByDescending { it.lastPlayedAt }
            .take(12)
            .map { it.toSong() }
    }
    val filter = home.filterChip
    val showPlaylists = filter == "All" || filter == "Playlists"
    val showRecent = (filter == "All" || filter == "Recent") && recentSongs.isNotEmpty()
    val showCharts = filter == "All" || filter == "Charts"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
    ) {
        // Native top bar
        item(key = "home_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "SpotDL · $profileName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh charts",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Filter chips
        item(key = "home_filters") {
            val chips = listOf("All", "Charts", "Playlists", "Recent")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(chips) { label ->
                    FilterChip(
                        selected = filter == label,
                        onClick = { onSelectFilter(label) },
                        label = { Text(label) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }

        // Quick-access 2-column playlist grid (compact mobile native pattern)
        if (showPlaylists && playlists.isNotEmpty()) {
            item(key = "quick_grid") {
                val quickItems = playlists.take(6)
                val rows = quickItems.chunked(2)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { pl ->
                                QuickPlaylistCard(
                                    playlist = pl,
                                    onClick = { onOpenPlaylist(pl) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                if (quickItems.size == 1) {
                                    QuickOfflineCard(
                                        downloadsCount = downloads.size,
                                        onClick = onOpenDownloads,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recently played carousel
        if (showRecent) {
            item(key = "recent_header") {
                SectionHeader(title = "Jump Back In")
            }
            item(key = "recent_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recentSongs, key = { it.key }) { song ->
                        CompactTrackCard(
                            song = song,
                            isCurrent = playback.currentSong?.key == song.key,
                            onClick = { onPlaySong(song, recentSongs) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        // Charts & Moods horizontal carousel
        if (showCharts) {
            item(key = "charts_header") {
                SectionHeader(title = "Charts & Moods")
            }
            if (home.isLoading && home.collections.isEmpty()) {
                item(key = "charts_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                item(key = "charts_carousel") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(home.collections, key = { it.id }) { col ->
                            ChartCollectionCard(
                                collection = col,
                                onClick = { onOpenCollection(col) },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }

            // Trending in user's region
            if (home.regionalTopTracks.isNotEmpty()) {
                item(key = "regional_header") {
                    val geoCol = home.collections.firstOrNull { it.id == "col_geo" }
                    SectionHeader(
                        title = "Trending in ${home.geoCountry}",
                        actionLabel = if (geoCol != null) "See all" else null,
                        onAction = { geoCol?.let(onOpenCollection) },
                    )
                }
                itemsIndexed(
                    items = home.regionalTopTracks.take(6),
                    key = { idx, s -> "geo_${idx}_${s.key}" },
                ) { idx, song ->
                    TrackRow(
                        song = song,
                        isCurrent = playback.currentSong?.key == song.key,
                        isPlaying = playback.isPlaying,
                        isDownloaded = downloads.containsKey(song.key),
                        downloadTask = downloadTasks[song.key],
                        indexNumber = idx + 1,
                        onClick = { onPlaySong(song, home.regionalTopTracks) },
                        onMoreClick = { onTrackMore(song) },
                    )
                }
            }

            // Global Top 50 preview
            if (home.globalTopTracks.isNotEmpty()) {
                item(key = "global_header") {
                    Spacer(Modifier.height(10.dp))
                    val globalCol = home.collections.firstOrNull { it.id == "col_global" }
                    SectionHeader(
                        title = "Global Top Hits",
                        actionLabel = if (globalCol != null) "See all" else null,
                        onAction = { globalCol?.let(onOpenCollection) },
                    )
                }
                itemsIndexed(
                    items = home.globalTopTracks.take(6),
                    key = { idx, s -> "glb_${idx}_${s.key}" },
                ) { idx, song ->
                    TrackRow(
                        song = song,
                        isCurrent = playback.currentSong?.key == song.key,
                        isPlaying = playback.isPlaying,
                        isDownloaded = downloads.containsKey(song.key),
                        downloadTask = downloadTasks[song.key],
                        indexNumber = idx + 1,
                        onClick = { onPlaySong(song, home.globalTopTracks) },
                        onMoreClick = { onTrackMore(song) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun QuickPlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLiked = playlist.id == LIKED_SONGS_ID
    Surface(
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isLiked) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    Color(0xFF145A32),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                CollageArtwork(
                    urls = playlist.customImage?.takeIf { it.isNotBlank() }?.let(::listOf)
                        ?: playlist.tracks.map { it.artworkUrl },
                    title = playlist.name,
                    size = 58.dp,
                    shape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp),
                    icon = Icons.Rounded.LibraryMusic,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.padding(end = 10.dp)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${playlist.tracks.size} tracks",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun QuickOfflineCard(
    downloadsCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF3E5CE6),
                                Color(0xFF1A2557),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.padding(end = 10.dp)) {
                Text(
                    text = "Offline Music",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$downloadsCount saved",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CompactTrackCard(
    song: Song,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box {
            TrackArtwork(
                artworkUrl = song.artworkUrl,
                title = song.title,
                size = 132.dp,
                shape = RoundedCornerShape(14.dp),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary
                        else Color.Black.copy(alpha = 0.65f),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = song.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = song.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChartCollectionCard(
    collection: HomeCollection,
    onClick: () -> Unit,
) {
    val accent = Color(collection.accentHex)
    val cardShape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .width(160.dp)
            .height(176.dp),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        onClick = onClick,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed 2x2 album collage (or accent gradient fallback) covering the entire card
            CollageArtwork(
                urls = collection.previewArtUrls,
                title = collection.title,
                size = null,
                accentColor = accent,
                shape = cardShape,
                icon = Icons.Rounded.AutoGraph,
                modifier = Modifier.fillMaxSize(),
            )

            // Smooth readability scrim over the full-bleed collage
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to accent.copy(alpha = 0.18f),
                                0.42f to Color.Black.copy(alpha = 0.28f),
                                0.78f to Color.Black.copy(alpha = 0.78f),
                                1.0f to Color.Black.copy(alpha = 0.92f),
                            ),
                        ),
                    ),
            )

            // Play badge docked cleanly at top-right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Crisp title & subtitle anchored at bottom
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Text(
                    text = collection.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = collection.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
