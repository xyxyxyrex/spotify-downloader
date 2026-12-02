package com.spotdl.android

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.spotdl.android.data.download.TrackDownloader
import com.spotdl.android.data.network.MusicMetadataApi
import com.spotdl.android.data.network.YouTubeExtractor
import com.spotdl.android.data.storage.LocalStore
import okio.Path.Companion.toOkioPath
import java.io.File

class SpotDlApplication : Application(), SingletonImageLoader.Factory {

    lateinit var ytExtractor: YouTubeExtractor
        private set

    lateinit var metadataApi: MusicMetadataApi
        private set

    lateinit var localStore: LocalStore
        private set

    lateinit var downloader: TrackDownloader
        private set

    override fun onCreate() {
        super.onCreate()
        ytExtractor = YouTubeExtractor()
        metadataApi = MusicMetadataApi(ytExtractor.httpClient, ytExtractor)
        localStore = LocalStore(this)
        downloader = TrackDownloader(
            context = this,
            ytExtractor = ytExtractor,
            metadataApi = metadataApi,
            localStore = localStore,
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { ytExtractor.httpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil-image-cache").toOkioPath())
                    .maxSizeBytes(80L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
