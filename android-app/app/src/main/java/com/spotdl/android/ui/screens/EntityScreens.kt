package com.spotdl.android.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotdl.android.data.model.AlbumSummary
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.Song
import com.spotdl.android.ui.AlbumDetailState
import com.spotdl.android.ui.ArtistDetailState
import com.spotdl.android.ui.CollectionDetailState
import com.spotdl.android.ui.PlaybackUiState
import com.spotdl.android.ui.components.CollageArtwork
import com.spotdl.android.ui.components.TrackArtwork
import com.spotdl.android.ui.components.TrackRow

@Composable
fun CollectionDetailScreen(
    state: CollectionDetailState,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayAll: (List<Song>, Boolean) -> Unit,
    onDownloadAll: (List<Song>) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
) {
    val col = state.collection
    val accent = Color(col?.accentHex ?: 0xFF1DB954)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
    ) {
        item(key = "col_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(accent.copy(alpha = 0.40f), MaterialTheme.colorScheme.background),
                        ),
                    ),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = onBack, modifier = Modifier.padding(6.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CollageArtwork(
                            urls = state.tracks.map { it.artworkUrl }.ifEmpty { col?.previewArtUrls.orEmpty() },
                            title = col?.title ?: "Chart",
                            size = 164.dp,
                            accentColor = accent,
                            shape = RoundedCornerShape(20.dp),
                            icon = Icons.Rounded.AutoGraph,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = col?.title ?: "Charts",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = col?.subtitle.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onPlayAll(state.tracks, false) },
                                enabled = state.tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Play All")
                            }
                            FilledTonalButton(
                                onClick = { onPlayAll(state.tracks, true) },
                                enabled = state.tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Shuffle")
                            }
                            OutlinedButton(
                                onClick = { onDownloadAll(state.tracks) },
                                enabled = state.tracks.isNotEmpty(),
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = "Download all")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
        }

        if (state.isLoading) {
            item(key = "col_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            itemsIndexed(state.tracks, key = { idx, s -> "col_${idx}_${s.key}" }) { idx, song ->
                TrackRow(
                    song = song,
                    isCurrent = playback.currentSong?.key == song.key,
                    isPlaying = playback.isPlaying,
                    isDownloaded = downloads.containsKey(song.key),
                    downloadTask = downloadTasks[song.key],
                    indexNumber = idx + 1,
                    onClick = { onPlaySong(song, state.tracks) },
                    onMoreClick = { onTrackMore(song) },
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    state: ArtistDetailState,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayAll: (List<Song>, Boolean) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
) {
    var bioExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
    ) {
        item(key = "artist_hero") {
            Column(modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack, modifier = Modifier.padding(6.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackArtwork(
                        artworkUrl = state.artworkUrl,
                        title = state.name,
                        size = 152.dp,
                        shape = CircleShape,
                        icon = Icons.Rounded.Person,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = state.name,
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onPlayAll(state.topTracks, false) },
                            enabled = state.topTracks.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play Top")
                        }
                        FilledTonalButton(
                            onClick = { onPlayAll(state.topTracks, true) },
                            enabled = state.topTracks.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle")
                        }
                    }

                    if (state.bio.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            onClick = { bioExpanded = !bioExpanded },
                        ) {
                            Text(
                                text = state.bio,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (bioExpanded) 12 else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        if (state.isLoading) {
            item(key = "artist_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            if (state.topTracks.isNotEmpty()) {
                item(key = "artist_tracks_hdr") {
                    Text(
                        text = "Popular Tracks",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                itemsIndexed(state.topTracks, key = { idx, s -> "art_${idx}_${s.key}" }) { idx, song ->
                    TrackRow(
                        song = song,
                        isCurrent = playback.currentSong?.key == song.key,
                        isPlaying = playback.isPlaying,
                        isDownloaded = downloads.containsKey(song.key),
                        downloadTask = downloadTasks[song.key],
                        indexNumber = idx + 1,
                        onClick = { onPlaySong(song, state.topTracks) },
                        onMoreClick = { onTrackMore(song) },
                    )
                }
            }

            if (state.albums.isNotEmpty()) {
                item(key = "artist_albums_hdr") {
                    Text(
                        text = "Discography",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
                    )
                }
                item(key = "artist_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.albums, key = { it.id }) { alb ->
                            Column(
                                modifier = Modifier
                                    .width(136.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenAlbum(alb) },
                            ) {
                                TrackArtwork(
                                    artworkUrl = alb.artworkUrl,
                                    title = alb.name,
                                    size = 136.dp,
                                    shape = RoundedCornerShape(14.dp),
                                    icon = Icons.Rounded.Album,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = alb.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumDetailScreen(
    state: AlbumDetailState,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayAll: (List<Song>, Boolean) -> Unit,
    onDownloadAll: (List<Song>) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
) {
    val album = state.album

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
    ) {
        item(key = "alb_hero") {
            Column(modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack, modifier = Modifier.padding(6.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackArtwork(
                        artworkUrl = state.artworkUrl,
                        title = album?.name ?: "Album",
                        size = 196.dp,
                        shape = RoundedCornerShape(18.dp),
                        icon = Icons.Rounded.Album,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = album?.name ?: "Album",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!album?.artist.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = album!!.artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { onOpenArtist(album.artist) },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onPlayAll(state.tracks, false) },
                            enabled = state.tracks.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play")
                        }
                        FilledTonalButton(
                            onClick = { onPlayAll(state.tracks, true) },
                            enabled = state.tracks.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle")
                        }
                        OutlinedButton(
                            onClick = { onDownloadAll(state.tracks) },
                            enabled = state.tracks.isNotEmpty(),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Download album")
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        if (state.isLoading) {
            item(key = "alb_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            itemsIndexed(state.tracks, key = { idx, s -> "alb_${idx}_${s.key}" }) { idx, song ->
                TrackRow(
                    song = song,
                    isCurrent = playback.currentSong?.key == song.key,
                    isPlaying = playback.isPlaying,
                    isDownloaded = downloads.containsKey(song.key),
                    downloadTask = downloadTasks[song.key],
                    indexNumber = song.trackNumber ?: (idx + 1),
                    onClick = { onPlaySong(song, state.tracks) },
                    onMoreClick = { onTrackMore(song) },
                )
            }
        }
    }
}
