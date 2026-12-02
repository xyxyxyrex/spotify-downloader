package com.spotdl.android.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.spotdl.android.MainActivity
import com.spotdl.android.SpotDlApplication
import com.spotdl.android.data.model.EqualizerSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import kotlin.math.min
import kotlin.math.roundToInt

enum class TransportCommand {
    NEXT,
    PREVIOUS,
}

/**
 * Process-local bridge connecting Media3 MediaSessionService with SpotDlViewModel
 * for dynamic HTTP User-Agent matching, lock-screen/Bluetooth skip events,
 * track-end notifications, and hardware 5-band Equalizer control.
 */
object PlaybackBridge {
    @Volatile
    var currentUserAgent: String =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

    val transportCommands = MutableSharedFlow<TransportCommand>(extraBufferCapacity = 16)
    val trackEndedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val playbackErrors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val equalizerUpdates = MutableStateFlow(EqualizerSettings())
    val audioSessionId = MutableStateFlow(C.AUDIO_SESSION_ID_UNSET)
}

/**
 * Custom Media3 HTTP DataSource that streams googlevideo.com audio via 1MB HTTP Range chunks
 * with the exact client User-Agent. This avoids YouTube's ~32KB/s throttling on un-ranged GETs
 * (~80x faster buffering and instant seeking) while staying transparent to ExoPlayer.
 */
@UnstableApi
private class ChunkedYouTubeHttpDataSource(
    private val httpClient: OkHttpClient,
    private val userAgentProvider: () -> String,
) : BaseDataSource(/* isNetwork = */ true) {

    companion object {
        private const val CHUNK_SIZE_BYTES = 1024L * 1024L // 1 MB per Range request
    }

    private var currentDataSpec: DataSpec? = null
    private var currentUri: Uri? = null
    private var currentResponse: Response? = null
    private var currentStream: InputStream? = null

    private var readPosition: Long = 0L
    private var totalContentLength: Long = C.LENGTH_UNSET.toLong()
    private var bytesRemainingToDeliver: Long = C.LENGTH_UNSET.toLong()
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        currentUri = dataSpec.uri
        readPosition = dataSpec.position
        totalContentLength = C.LENGTH_UNSET.toLong()
        bytesRemainingToDeliver = dataSpec.length

        transferInitializing(dataSpec)
        val ok = openNextChunk(dataSpec)
        if (!ok) {
            bytesRemainingToDeliver = 0L
        } else if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong() && totalContentLength != C.LENGTH_UNSET.toLong()) {
            bytesRemainingToDeliver = (totalContentLength - readPosition).coerceAtLeast(0L)
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemainingToDeliver
    }

    private fun openNextChunk(dataSpec: DataSpec): Boolean {
        closeCurrentResponse()
        if (bytesRemainingToDeliver == 0L) return false
        if (totalContentLength != C.LENGTH_UNSET.toLong() && readPosition >= totalContentLength) {
            return false
        }

        val url = dataSpec.uri.toString()
        val isYouTubeCdn = url.contains("googlevideo.com", ignoreCase = true)

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgentProvider())
            .get()

        if (isYouTubeCdn) {
            val maxByChunk = readPosition + CHUNK_SIZE_BYTES - 1L
            var rangeEnd = maxByChunk
            if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                rangeEnd = min(rangeEnd, readPosition + bytesRemainingToDeliver - 1L)
            }
            if (totalContentLength != C.LENGTH_UNSET.toLong()) {
                rangeEnd = min(rangeEnd, totalContentLength - 1L)
            }
            reqBuilder.header("Range", "bytes=$readPosition-$rangeEnd")
        } else if (readPosition > 0L || bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
            val rangeVal = if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                "bytes=$readPosition-${readPosition + bytesRemainingToDeliver - 1L}"
            } else {
                "bytes=$readPosition-"
            }
            reqBuilder.header("Range", rangeVal)
        }

        val response = try {
            httpClient.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }

        val code = response.code
        if (code == 416) {
            response.close()
            return false
        }
        if (code < 200 || code > 299) {
            val headers = response.headers.toMultimap()
            response.close()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                response.message,
                null,
                headers,
                dataSpec,
                ByteArray(0),
            )
        }

        // Learn total resource length from Content-Range (206) or Content-Length (200)
        if (totalContentLength == C.LENGTH_UNSET.toLong()) {
            val contentRange = response.header("Content-Range")
            val parsedTotal = parseTotalFromContentRange(contentRange)
            if (parsedTotal > 0L) {
                totalContentLength = parsedTotal
            } else if (code == 200) {
                val cl = response.body?.contentLength() ?: -1L
                if (cl > 0L) totalContentLength = readPosition + cl
            }
        }

        val body = response.body
        if (body == null) {
            response.close()
            return false
        }

        currentResponse = response
        currentStream = body.byteStream()
        return true
    }

    private fun parseTotalFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash + 1 >= header.length) return -1L
        return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemainingToDeliver == 0L) return C.RESULT_END_OF_INPUT
        val spec = currentDataSpec ?: return C.RESULT_END_OF_INPUT

        while (true) {
            var stream = currentStream
            if (stream == null) {
                val openedNext = openNextChunk(spec)
                if (!openedNext) return C.RESULT_END_OF_INPUT
                stream = currentStream ?: return C.RESULT_END_OF_INPUT
            }

            val maxToRead = if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong()) {
                length
            } else {
                min(length.toLong(), bytesRemainingToDeliver).toInt()
            }

            val bytesRead = try {
                stream.read(buffer, offset, maxToRead)
            } catch (e: IOException) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    spec,
                    HttpDataSource.HttpDataSourceException.TYPE_READ,
                )
            }

            if (bytesRead > 0) {
                readPosition += bytesRead
                if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                    bytesRemainingToDeliver -= bytesRead
                }
                bytesTransferred(bytesRead)
                return bytesRead
            }

            // Current chunk hit EOF -> close and advance to next Range chunk if more bytes remain
            closeCurrentResponse()
            if (bytesRemainingToDeliver == 0L) return C.RESULT_END_OF_INPUT
            if (totalContentLength != C.LENGTH_UNSET.toLong() && readPosition >= totalContentLength) {
                return C.RESULT_END_OF_INPUT
            }
            if (!openNextChunk(spec)) return C.RESULT_END_OF_INPUT
        }
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        closeCurrentResponse()
        currentUri = null
        currentDataSpec = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeCurrentResponse() {
        runCatching { currentStream?.close() }
        runCatching { currentResponse?.close() }
        currentStream = null
        currentResponse = null
    }
}

class SpotDlPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var audioEqualizer: Equalizer? = null
    private var eqSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val sharedHttp = (application as SpotDlApplication).ytExtractor.httpClient

        // Chunked Range HTTP source for googlevideo.com (fast unthrottled playback + exact UA)
        // wrapped in DefaultDataSource so local file:// offline downloads play seamlessly too.
        val chunkedHttpFactory = DataSource.Factory {
            ChunkedYouTubeHttpDataSource(sharedHttp) { PlaybackBridge.currentUserAgent }
        }
        val dataSourceFactory = DefaultDataSource.Factory(this, chunkedHttpFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    PlaybackBridge.trackEndedEvents.tryEmit(Unit)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                PlaybackBridge.audioSessionId.value = audioSessionId
                attachAndApplyEqualizer(audioSessionId, PlaybackBridge.equalizerUpdates.value)
            }

            override fun onPlayerError(error: PlaybackException) {
                val msg = error.cause?.localizedMessage ?: error.localizedMessage ?: "Playback failed"
                PlaybackBridge.playbackErrors.tryEmit(msg)
            }
        })

        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            PlaybackBridge.audioSessionId.value = player.audioSessionId
            attachAndApplyEqualizer(player.audioSessionId, PlaybackBridge.equalizerUpdates.value)
        }

        // Observe live equalizer changes from UI
        serviceScope.launch {
            PlaybackBridge.equalizerUpdates.collect { eqSettings ->
                val sid = exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
                attachAndApplyEqualizer(sid, eqSettings)
            }
        }

        // Expose Next/Previous commands on lock-screen & Bluetooth headsets even with 1 active item
        val forwardingPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true
            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                PlaybackBridge.transportCommands.tryEmit(TransportCommand.NEXT)
            }

            override fun seekToNextMediaItem() {
                PlaybackBridge.transportCommands.tryEmit(TransportCommand.NEXT)
            }

            override fun seekToPrevious() {
                PlaybackBridge.transportCommands.tryEmit(TransportCommand.PREVIOUS)
            }

            override fun seekToPreviousMediaItem() {
                PlaybackBridge.transportCommands.tryEmit(TransportCommand.PREVIOUS)
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(sessionActivity)
            .build()
    }

    private fun attachAndApplyEqualizer(sessionId: Int, settings: EqualizerSettings) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        runCatching {
            if (audioEqualizer == null || eqSessionId != sessionId) {
                runCatching { audioEqualizer?.release() }
                audioEqualizer = Equalizer(0, sessionId)
                eqSessionId = sessionId
            }
            val eq = audioEqualizer ?: return
            eq.enabled = settings.enabled
            val numBands = eq.numberOfBands.toInt()
            if (numBands <= 0) return
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val uiBands = settings.bandLevelsDb.ifEmpty { listOf(0f, 0f, 0f, 0f, 0f) }

            for (b in 0 until numBands) {
                val mappedIndex = if (numBands == 1) 0 else {
                    ((b.toFloat() / (numBands - 1)) * (uiBands.size - 1)).roundToInt()
                        .coerceIn(0, uiBands.lastIndex)
                }
                val db = uiBands[mappedIndex].coerceIn(-12f, 12f)
                val mb = (db * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), mb)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { audioEqualizer?.release() }
        audioEqualizer = null
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }
}
