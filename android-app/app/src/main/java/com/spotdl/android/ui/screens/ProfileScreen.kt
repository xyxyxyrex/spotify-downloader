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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.Song
import com.spotdl.android.ui.ListeningInsights
import com.spotdl.android.ui.PlaybackUiState
import com.spotdl.android.ui.components.TrackArtwork
import com.spotdl.android.ui.components.TrackRow

@Composable
fun ProfileScreen(
    profileName: String,
    insights: ListeningInsights,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    bottomPadding: Dp,
    onUpdateProfileName: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWrappedStory: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
    onClearHistory: () -> Unit,
) {
    var showEditName by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var draftName by remember(profileName) { mutableStateOf(profileName) }

    if (showEditName) {
        AlertDialog(
            onDismissRequest = { showEditName = false },
            title = { Text("Edit Profile Name") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    singleLine = true,
                    label = { Text("Display Name") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateProfileName(draftName)
                        showEditName = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditName = false }) { Text("Cancel") }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Listening History?") },
            text = { Text("This resets your listening stats, top tracks, and recent play log.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearHistory()
                    },
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            },
        )
    }

    val aura = Color(insights.tarot.auraColorHex)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
    ) {
        item(key = "prof_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(MaterialTheme.colorScheme.primary, aura),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = profileName.take(1).uppercase().ifBlank { "L" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = profileName,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(onClick = { showEditName = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit name", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = "${insights.peakHourLabel} · ${insights.tarot.archetype}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
        }

        // Stats & Fate (Wrapped + Tarot) Hero Banner
        item(key = "wrapped_cta") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, aura.copy(alpha = 0.55f)),
                onClick = onOpenWrappedStory,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    aura.copy(alpha = 0.42f),
                                    MaterialTheme.colorScheme.surfaceContainer,
                                ),
                            ),
                        )
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = aura,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "STATS & FATE STORY",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = aura,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${insights.tarot.numeral}. ${insights.tarot.cardName}",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = insights.tarot.reading,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }

        // 2x2 Summary Stats Grid
        item(key = "stats_grid") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCard("Total Spins", insights.totalPlays.toString(), Modifier.weight(1f))
                    MetricCard("Minutes", insights.totalMinutes.toString(), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCard("Unique Tracks", insights.uniqueTracks.toString(), Modifier.weight(1f))
                    MetricCard("Artists", insights.uniqueArtists.toString(), Modifier.weight(1f))
                }
            }
        }

        // Top Artists
        if (insights.topArtists.isNotEmpty()) {
            item(key = "top_artists_hdr") {
                Text(
                    text = "Top Artists",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                )
            }
            item(key = "top_artists_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(insights.topArtists) { (artist, count) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            onClick = { onOpenArtist(artist) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(artist, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    Text(
                                        "$count plays",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Tracks
        if (insights.topTracks.isNotEmpty()) {
            item(key = "top_tracks_hdr") {
                Text(
                    text = "Most Played Tracks",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                )
            }
            val topSongs = insights.topTracks.map { it.toSong() }
            itemsIndexed(insights.topTracks, key = { idx, e -> "top_${idx}_${e.key}" }) { idx, entry ->
                val song = entry.toSong()
                TrackRow(
                    song = song,
                    isCurrent = playback.currentSong?.key == song.key,
                    isPlaying = playback.isPlaying,
                    isDownloaded = downloads.containsKey(song.key),
                    downloadTask = downloadTasks[song.key],
                    indexNumber = idx + 1,
                    subtitleExtra = "${entry.playCount} play${if (entry.playCount == 1) "" else "s"}",
                    onClick = { onPlaySong(song, topSongs) },
                    onMoreClick = { onTrackMore(song) },
                )
            }
        }

        // Recent History
        if (insights.recentHistory.isNotEmpty()) {
            item(key = "hist_hdr") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Recent History", style = MaterialTheme.typography.titleLarge)
                    }
                    TextButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }
            val histSongs = insights.recentHistory.map { it.toSong() }
            itemsIndexed(insights.recentHistory, key = { idx, e -> "hist_${idx}_${e.key}" }) { _, entry ->
                val song = entry.toSong()
                TrackRow(
                    song = song,
                    isCurrent = playback.currentSong?.key == song.key,
                    isPlaying = playback.isPlaying,
                    isDownloaded = downloads.containsKey(song.key),
                    downloadTask = downloadTasks[song.key],
                    onClick = { onPlaySong(song, histSongs) },
                    onMoreClick = { onTrackMore(song) },
                )
            }
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun WrappedStoryScreen(
    profileName: String,
    insights: ListeningInsights,
    onClose: () -> Unit,
) {
    var slide by remember { mutableIntStateOf(0) }
    val totalSlides = 4
    val aura = Color(insights.tarot.auraColorHex)
    val slideColors = listOf(
        MaterialTheme.colorScheme.primary,
        Color(0xFFFF4D6D),
        Color(0xFF6C8CFF),
        aura,
    )
    val accent = slideColors[slide]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        accent.copy(alpha = 0.50f),
                        Color(0xFF07090B),
                        Color(0xFF040506),
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Story progress segments + close button
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (i in 0 until totalSlides) {
                        LinearProgressIndicator(
                            progress = { if (i <= slide) 1f else 0f },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.25f),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SPOTDL STATS & FATE · $profileName",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close story", tint = Color.White)
                    }
                }
            }

            // Story slide body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (slide) {
                    0 -> {
                        Text(
                            text = "YOUR SOUND IN NUMBERS",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "${insights.totalMinutes}",
                            fontSize = 64.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                        )
                        Text(
                            text = "minutes listening on SpotDL",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.height(28.dp))
                        Text(
                            text = "${insights.totalPlays} plays · ${insights.uniqueTracks} tracks · ${insights.uniqueArtists} artists",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.12f)) {
                            Text(
                                text = "Peak Era: ${insights.peakHourLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    1 -> {
                        val anthem = insights.topTracks.firstOrNull()
                        Text(
                            text = "YOUR TOP ANTHEM",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                        Spacer(Modifier.height(18.dp))
                        if (anthem != null) {
                            TrackArtwork(anthem.artworkUrl, anthem.title, size = 180.dp, shape = RoundedCornerShape(22.dp))
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = anthem.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                            Text(
                                text = "${anthem.artist} · ${anthem.playCount} plays",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.75f),
                            )
                        } else {
                            Text("Play a few tracks to reveal your top anthem.", color = Color.White.copy(alpha = 0.75f))
                        }
                    }
                    2 -> {
                        Text(
                            text = "YOUR INNER CIRCLE",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                        Spacer(Modifier.height(18.dp))
                        val top5 = insights.topArtists.take(5)
                        val maxCount = (top5.firstOrNull()?.second ?: 1).coerceAtLeast(1)
                        if (top5.isEmpty()) {
                            Text("Listen to more artists to populate your leaderboard.", color = Color.White.copy(alpha = 0.75f))
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                top5.forEachIndexed { idx, (name, plays) ->
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                "${idx + 1}. $name",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White,
                                            )
                                            Text(
                                                "$plays plays",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = Color.White.copy(alpha = 0.7f),
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        LinearProgressIndicator(
                                            progress = { plays.toFloat() / maxCount.toFloat() },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(CircleShape),
                                            color = accent,
                                            trackColor = Color.White.copy(alpha = 0.14f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        // Tarot Card Slide
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xFF101318),
                            border = BorderStroke(2.dp, aura.copy(alpha = 0.85f)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(26.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "MAJOR ARCANA · ${insights.tarot.numeral}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = aura,
                                )
                                Spacer(Modifier.height(14.dp))
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(aura.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = aura,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    text = insights.tarot.cardName,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = insights.tarot.archetype,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = aura,
                                )
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    text = insights.tarot.reading,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White.copy(alpha = 0.86f),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }

            // Prev / Next controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { if (slide > 0) slide-- },
                    enabled = slide > 0,
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null)
                    Text("Back")
                }
                Text(
                    "${slide + 1} / $totalSlides",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.65f),
                )
                Button(
                    onClick = {
                        if (slide < totalSlides - 1) slide++ else onClose()
                    },
                    shape = CircleShape,
                ) {
                    Text(if (slide < totalSlides - 1) "Next" else "Done")
                    if (slide < totalSlides - 1) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }
}
