package com.andy.jellywave

import android.app.Application
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.Size
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class JellywaveApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        AiKaraoke.start()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(AudioArtKeyer())
            add(AudioArtFetcher.Factory())
        }
        .crossfade(true)
        // Up to 12 covers at once from the same server (OkHttp's default is 5, so a screenful of covers came in
        // batches, queued behind everything else asking the server for something).
        .okHttpClient {
            okhttp3.OkHttpClient.Builder()
                .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 32; maxRequestsPerHost = 12 })
                .build()
        }
        // Server cover addresses carry the picture's tag, which changes when the picture does: a cover on disk is
        // always right, so it's used straight away instead of asking the server whether it changed.
        .respectCacheHeaders(false)
        .build()
}

/** Cover art embedded in a song on the phone. */
data class AudioArt(val uri: Uri)

class AudioArtFetcher(private val data: AudioArt, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bmp = withContext(Dispatchers.IO) {
            options.context.contentResolver.loadThumbnail(data.uri, Size(640, 640), null)
        }
        return DrawableResult(
            drawable = BitmapDrawable(options.context.resources, bmp),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Fetcher.Factory<AudioArt> {
        override fun create(data: AudioArt, options: Options, imageLoader: ImageLoader): Fetcher = AudioArtFetcher(data, options)
    }
}

class AudioArtKeyer : Keyer<AudioArt> {
    override fun key(data: AudioArt, options: Options): String = "audioart:" + data.uri
}
