package com.marquee.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.marquee.app.data.Repository
import com.marquee.app.data.Settings
import com.marquee.app.data.Store
import com.marquee.app.download.Downloads
import com.marquee.app.download.YouTube
import com.marquee.core.ArchiveClient
import com.marquee.core.PlexClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MarqueeApp : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
    }
    val settings by lazy { Settings(this) }
    val store by lazy { Store(this) }
    val downloads by lazy { Downloads(this, store, settings) }
    val plex by lazy { PlexClient(http, settings.clientId) }
    val archive by lazy { ArchiveClient(http) }
    val youtube by lazy { YouTube(this) }
    val repository by lazy { Repository(this, store, settings, http, downloads, plex, scope) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .crossfade(true)
        .build()
}

val Context.app: MarqueeApp get() = applicationContext as MarqueeApp
