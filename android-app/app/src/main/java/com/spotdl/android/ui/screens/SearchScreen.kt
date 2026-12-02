package com.spotdl.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotdl.android.data.model.AlbumSummary
import com.spotdl.android.data.model.ArtistSummary
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.DownloadedTrack
import com.spotdl.android.data.model.HomeCollection
import com.spotdl.android.data.model.Song
import com.spotdl.android.ui.PlaybackUiState
import com.spotdl.android.ui.SearchUiState
import com.spotdl.android.ui.components.TrackArtwork
import com.spotdl.android.ui.components.TrackRow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class GeometricArtStyle {
    SWEEPING_RIBBON,
    BEZIER_MESH,
    ORBITAL_CONSTELLATION,
    ISOMETRIC_PRISM,
    CONCENTRIC_RADAR,
    HYPERBOLIC_WEB,
}

private data class BrowseCategory(
    val title: String,
    val subtitle: String,
    val tag: String,
    val colorHex: Long,
    val artStyle: GeometricArtStyle,
    val seed: Int,
)

private val browseCategories = listOf(
    BrowseCategory("Pop", "Chart hits & anthems", "pop", 0xFFFF4D79, GeometricArtStyle.SWEEPING_RIBBON, 1),
    BrowseCategory("Hip-Hop", "Heavy beats & bars", "hip-hop", 0xFFF5A623, GeometricArtStyle.BEZIER_MESH, 2),
    BrowseCategory("OPM", "Local & Pinoy waves", "opm", 0xFF1DB954, GeometricArtStyle.ORBITAL_CONSTELLATION, 3),
    BrowseCategory("R&B & Soul", "Velvet grooves", "rnb", 0xFFA855F7, GeometricArtStyle.HYPERBOLIC_WEB, 4),
    BrowseCategory("Indie & Alt", "Left-of-center", "indie", 0xFF2EC4B6, GeometricArtStyle.ISOMETRIC_PRISM, 5),
    BrowseCategory("Electronic", "Synth & club pulse", "electronic", 0xFF38BDF8, GeometricArtStyle.CONCENTRIC_RADAR, 6),
    BrowseCategory("Rock", "Guitars & grit", "rock", 0xFFEF4444, GeometricArtStyle.SWEEPING_RIBBON, 7),
    BrowseCategory("K-Pop", "Seoul choreography", "k-pop", 0xFFEC4899, GeometricArtStyle.ORBITAL_CONSTELLATION, 8),
    BrowseCategory("Lo-Fi & Chill", "Study & late night", "lo-fi", 0xFF818CF8, GeometricArtStyle.BEZIER_MESH, 9),
    BrowseCategory("Jazz", "Brass & improvisation", "jazz", 0xFFEAB308, GeometricArtStyle.HYPERBOLIC_WEB, 10),
    BrowseCategory("J-Pop & Anime", "Tokyo soundtracks", "j-pop", 0xFFFB7185, GeometricArtStyle.ISOMETRIC_PRISM, 11),
    BrowseCategory("Metal", "High-gain riffs", "metal", 0xFF94A3B8, GeometricArtStyle.CONCENTRIC_RADAR, 12),
    BrowseCategory("Afrobeats", "Lagos percussion", "afrobeats", 0xFFF97316, GeometricArtStyle.SWEEPING_RIBBON, 13),
    BrowseCategory("Latin", "Reggaeton & fuego", "latin", 0xFFF43F5E, GeometricArtStyle.BEZIER_MESH, 14),
    BrowseCategory("Funk & Disco", "Basslines & shine", "funk", 0xFF10B981, GeometricArtStyle.ORBITAL_CONSTELLATION, 15),
    BrowseCategory("Classical", "Strings & piano", "classical", 0xFFD4AF37, GeometricArtStyle.HYPERBOLIC_WEB, 16),
    BrowseCategory("Folk & Acoustic", "Unplugged stories", "folk", 0xFF84CC16, GeometricArtStyle.ISOMETRIC_PRISM, 17),
    BrowseCategory("Country", "Open-road ballads", "country", 0xFFD97706, GeometricArtStyle.CONCENTRIC_RADAR, 18),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    search: SearchUiState,
    recentSearches: List<String>,
    downloads: Map<String, DownloadedTrack>,
    downloadTasks: Map<String, DownloadTaskState>,
    playback: PlaybackUiState,
    bottomPadding: Dp,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onSegmentChange: (Int) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    onOpenImportSpotify: () -> Unit,
    onOpenCollection: (HomeCollection) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onTrackMore: (Song) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenArtist: (ArtistSummary) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Header + Search input
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Search", style = MaterialTheme.typography.headlineMedium)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    onClick = onOpenImportSpotify,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Spotify URL", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = search.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Songs, artists, albums, or Spotify links") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (search.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboard?.hide()
                        onSubmitSearch(null)
                    },
                ),
            )
        }

        if (search.hasSearched) {
            // Segment selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val labels = listOf(
                    "Tracks (${search.results.tracks.size})",
                    "Albums (${search.results.albums.size})",
                    "Artists (${search.results.artists.size})",
                )
                labels.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = search.activeSegment == idx,
                        onClick = { onSegmentChange(idx) },
                        label = { Text(label) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }

            when {
                search.isSearching -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Searching catalog...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                search.error != null -> {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = search.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding + 16.dp),
                    ) {
                        when (search.activeSegment) {
                            0 -> {
                                if (search.results.tracks.isEmpty()) {
                                    item { EmptySearchMessage("No tracks matched \"${search.query}\"") }
                                } else {
                                    items(search.results.tracks, key = { it.videoId ?: it.key }) { song ->
                                        TrackRow(
                                            song = song,
                                            isCurrent = playback.currentSong?.key == song.key,
                                            isPlaying = playback.isPlaying,
                                            isDownloaded = downloads.containsKey(song.key),
                                            downloadTask = downloadTasks[song.key],
                                            onClick = { onPlaySong(song, search.results.tracks) },
                                            onMoreClick = { onTrackMore(song) },
                                        )
                                    }
                                }
                            }
                            1 -> {
                                if (search.results.albums.isEmpty()) {
                                    item { EmptySearchMessage("No albums matched \"${search.query}\"") }
                                } else {
                                    val pairs = search.results.albums.chunked(2)
                                    items(pairs) { rowItems ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            rowItems.forEach { alb ->
                                                AlbumSearchCard(
                                                    album = alb,
                                                    onClick = { onOpenAlbum(alb) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            else -> {
                                if (search.results.artists.isEmpty()) {
                                    item { EmptySearchMessage("No artists matched \"${search.query}\"") }
                                } else {
                                    items(search.results.artists, key = { it.id }) { artist ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenArtist(artist) }
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            TrackArtwork(
                                                artworkUrl = artist.artworkUrl,
                                                title = artist.name,
                                                size = 54.dp,
                                                shape = CircleShape,
                                                icon = Icons.Rounded.Person,
                                            )
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                                Text(
                                                    artist.subtitle.ifBlank { "Artist" },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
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
        } else {
            // Pre-search discovery: Recent searches + Abstract Geometric Genre Cards
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = bottomPadding + 16.dp,
                ),
            ) {
                if (recentSearches.isNotEmpty()) {
                    item(key = "recent_search_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Recent Searches", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = onClearRecent) {
                                Text("Clear")
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            recentSearches.forEach { term ->
                                InputChip(
                                    selected = false,
                                    onClick = {
                                        keyboard?.hide()
                                        onSubmitSearch(term)
                                    },
                                    label = { Text(term, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove",
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { onRemoveRecent(term) },
                                        )
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }

                item(key = "browse_genres_hdr") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text("Explore Genres", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${browseCategories.size} curated charts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                items(browseCategories.chunked(2)) { pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { cat ->
                            GeometricGenreCard(
                                category = cat,
                                onClick = {
                                    onOpenCollection(
                                        HomeCollection(
                                            id = "genre_${cat.tag}",
                                            title = "${cat.title} Charts",
                                            subtitle = cat.subtitle,
                                            kind = "tag_tracks",
                                            param = cat.tag,
                                            accentHex = cat.colorHex,
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun GeometricGenreCard(
    category: BrowseCategory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = Color(category.colorHex)
    val baseBg = Color(0xFF131417)
    val cardShape = RoundedCornerShape(16.dp)

    Surface(
        modifier = modifier.height(92.dp),
        shape = cardShape,
        color = baseBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        onClick = onClick,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Subtle ambient glow from right side matching dark editorial aesthetic
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to baseBg,
                                0.48f to baseBg,
                                1.0f to accent.copy(alpha = 0.22f),
                            ),
                        ),
                    ),
            )

            // Crisp abstract geometric vector artwork anchored cleanly to right half
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawGenreGeometricArt(
                    style = category.artStyle,
                    accent = accent,
                    seed = category.seed,
                )
            }

            // Left text readability veil so titles never clash with fine geometry
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to baseBg.copy(alpha = 0.88f),
                                0.56f to baseBg.copy(alpha = 0.45f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                    ),
            )

            // Subtle accent dot + crisp typography anchored left-bottom
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.9f)),
                )
                Column {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = category.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawGenreGeometricArt(
    style: GeometricArtStyle,
    accent: Color,
    seed: Int,
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.78f
    val cy = h * 0.52f

    // Soft radial ambient glow centered on the artwork
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
            center = Offset(cx, cy),
            radius = h * 0.95f,
        ),
        radius = h * 0.95f,
        center = Offset(cx, cy),
    )

    when (style) {
        GeometricArtStyle.SWEEPING_RIBBON -> {
            // Wide translucent sweeping orbital ribbon bands (inspired by dark editorial ring art)
            val strokeOuter = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
            val strokeInner = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            val rot = -18f + (seed % 3) * 14f
            rotate(degrees = rot, pivot = Offset(cx, cy)) {
                drawOval(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.06f),
                            accent.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.14f),
                        ),
                        start = Offset(w * 0.42f, 0f),
                        end = Offset(w, h),
                    ),
                    topLeft = Offset(w * 0.46f, -h * 0.22f),
                    size = Size(w * 0.62f, h * 1.44f),
                    style = strokeOuter,
                )
                drawOval(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.22f), accent.copy(alpha = 0.12f)),
                        start = Offset(w * 0.55f, h),
                        end = Offset(w, 0f),
                    ),
                    topLeft = Offset(w * 0.56f, h * 0.04f),
                    size = Size(w * 0.48f, h * 0.95f),
                    style = strokeInner,
                )
                // Crisp specular hairline arc
                drawArc(
                    color = accent.copy(alpha = 0.85f),
                    startAngle = -55f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(w * 0.46f, -h * 0.22f),
                    size = Size(w * 0.62f, h * 1.44f),
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }

        GeometricArtStyle.BEZIER_MESH -> {
            // Flowing parametric silk bezier strands with glowing terminal nodes
            val strandCount = 8
            val startX = w * 0.34f
            val endX = w * 1.04f
            val midY = h * 0.52f
            for (i in 0 until strandCount) {
                val t = (i.toFloat() / (strandCount - 1)) - 0.5f // -0.5..0.5
                val yStart = midY + t * h * 0.32f
                val yCtrl1 = midY - t * h * 0.55f
                val yCtrl2 = midY + t * h * 0.92f
                val yEnd = midY + t * h * 1.15f
                val path = Path().apply {
                    moveTo(startX, yStart)
                    cubicTo(
                        w * 0.58f, yCtrl1,
                        w * 0.78f, yCtrl2,
                        endX, yEnd,
                    )
                }
                val isHighlight = (i == 1 || i == strandCount - 2 || i == strandCount / 2)
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            if (isHighlight) accent.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.16f),
                            if (isHighlight) accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.06f),
                        ),
                        startX = startX,
                        endX = endX,
                    ),
                    style = Stroke(width = if (isHighlight) 1.3.dp.toPx() else 0.8.dp.toPx()),
                )
                if (isHighlight) {
                    val dotX = w * (0.74f + (i % 3) * 0.08f)
                    val dotY = midY + t * h * 0.85f
                    drawCircle(color = accent.copy(alpha = 0.35f), radius = 4.5.dp.toPx(), center = Offset(dotX, dotY))
                    drawCircle(color = accent, radius = 2.dp.toPx(), center = Offset(dotX, dotY))
                }
            }
        }

        GeometricArtStyle.ORBITAL_CONSTELLATION -> {
            // Tilted orbital ellipses + dashed trajectory + 4-point sparkle stars
            val tilt = -22f + (seed % 3) * 12f
            rotate(degrees = tilt, pivot = Offset(cx, cy)) {
                drawOval(
                    color = Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(cx - w * 0.36f, cy - h * 0.34f),
                    size = Size(w * 0.72f, h * 0.68f),
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawOval(
                    color = accent.copy(alpha = 0.52f),
                    topLeft = Offset(cx - w * 0.25f, cy - h * 0.22f),
                    size = Size(w * 0.50f, h * 0.44f),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                    ),
                )
            }
            rotate(degrees = tilt + 38f, pivot = Offset(cx, cy)) {
                drawOval(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(cx - w * 0.32f, cy - h * 0.26f),
                    size = Size(w * 0.64f, h * 0.52f),
                    style = Stroke(width = 0.9.dp.toPx()),
                )
            }
            // Crisp 4-point geometric stars & orbital nodes
            drawFourPointStar(center = Offset(w * 0.84f, h * 0.36f), radius = 6.5.dp.toPx(), color = accent.copy(alpha = 0.9f))
            drawFourPointStar(center = Offset(w * 0.64f, h * 0.68f), radius = 3.8.dp.toPx(), color = Color.White.copy(alpha = 0.55f))
            drawCircle(color = accent, radius = 2.4.dp.toPx(), center = Offset(w * 0.71f, h * 0.24f))
            drawCircle(color = Color.White.copy(alpha = 0.6f), radius = 1.8.dp.toPx(), center = Offset(w * 0.91f, h * 0.66f))
        }

        GeometricArtStyle.ISOMETRIC_PRISM -> {
            // Layered rotated hairline diamonds / geometric wireframe facets
            val sizes = listOf(h * 0.92f, h * 0.66f, h * 0.40f)
            sizes.forEachIndexed { idx, s ->
                rotate(degrees = 45f + idx * 14f, pivot = Offset(cx, cy)) {
                    val topLeft = Offset(cx - s / 2f, cy - s / 2f)
                    if (idx == 1) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(accent.copy(alpha = 0.22f), Color.Transparent),
                                start = topLeft,
                                end = Offset(topLeft.x + s, topLeft.y + s),
                            ),
                            topLeft = topLeft,
                            size = Size(s, s),
                        )
                    }
                    drawRect(
                        color = if (idx == 1) accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f),
                        topLeft = topLeft,
                        size = Size(s, s),
                        style = Stroke(width = if (idx == 1) 1.3.dp.toPx() else 0.9.dp.toPx()),
                    )
                }
            }
            drawCircle(color = accent, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
        }

        GeometricArtStyle.CONCENTRIC_RADAR -> {
            // Concentric acoustic ripple arcs radiating from bottom-right + glowing sweep
            val origin = Offset(w * 0.92f, h * 0.82f)
            val radii = listOf(0.28f, 0.48f, 0.68f, 0.88f, 1.08f)
            radii.forEachIndexed { idx, rFrac ->
                val r = h * rFrac
                drawCircle(
                    color = if (idx == 2) accent.copy(alpha = 0.68f) else Color.White.copy(alpha = 0.12f),
                    radius = r,
                    center = origin,
                    style = Stroke(
                        width = if (idx == 2) 1.6.dp.toPx() else 0.9.dp.toPx(),
                        pathEffect = if (idx == 3) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null,
                    ),
                )
            }
            // Radial geometric guide lines
            listOf(205.0, 232.0, 258.0).forEach { deg ->
                val rad = deg * PI / 180.0
                val end = Offset(
                    origin.x + (cos(rad) * h * 1.15f).toFloat(),
                    origin.y + (sin(rad) * h * 1.15f).toFloat(),
                )
                drawLine(
                    color = accent.copy(alpha = 0.35f),
                    start = origin,
                    end = end,
                    strokeWidth = 0.9.dp.toPx(),
                )
            }
            drawCircle(color = accent, radius = 3.dp.toPx(), center = Offset(w * 0.72f, h * 0.38f))
        }

        GeometricArtStyle.HYPERBOLIC_WEB -> {
            // Mathematical string-art hyperbolic curve envelope (clean luxury geometric lines)
            val steps = 11
            val leftX = w * 0.44f
            val rightX = w * 1.02f
            val topY = -h * 0.08f
            val botY = h * 1.08f
            for (i in 0..steps) {
                val f = i.toFloat() / steps.toFloat()
                val p1 = Offset(leftX + (rightX - leftX) * f, topY)
                val p2 = Offset(rightX, topY + (botY - topY) * f)
                val alpha = 0.10f + 0.42f * sin(f * PI).toFloat()
                drawLine(
                    color = if (i % 3 == 0) accent.copy(alpha = alpha + 0.18f) else Color.White.copy(alpha = alpha * 0.55f),
                    start = p1,
                    end = p2,
                    strokeWidth = if (i % 3 == 0) 1.2.dp.toPx() else 0.8.dp.toPx(),
                )
            }
            drawFourPointStar(center = Offset(w * 0.86f, h * 0.28f), radius = 4.5.dp.toPx(), color = accent.copy(alpha = 0.85f))
        }
    }
}

private fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: Color) {
    val inner = radius * 0.24f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path = path, color = color)
}

@Composable
private fun EmptySearchMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AlbumSearchCard(
    album: AlbumSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            TrackArtwork(
                artworkUrl = album.artworkUrl,
                title = album.name,
                size = 240.dp,
                shape = RoundedCornerShape(14.dp),
                icon = Icons.Rounded.Album,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = album.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = listOf(album.artist, album.year).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
