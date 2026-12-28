@file:androidx.annotation.OptIn(UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun PlaybackDrm.exoDrmSessionManagerProvider(): DrmSessionManagerProvider? {
    val uuid = when (scheme) {
        PlaybackDrmScheme.ClearKey -> C.CLEARKEY_UUID
        PlaybackDrmScheme.Widevine -> C.WIDEVINE_UUID
        PlaybackDrmScheme.PlayReady -> C.PLAYREADY_UUID
        PlaybackDrmScheme.Unsupported -> return null
    }
    val callback: MediaDrmCallback = if (hasLocalClearKeys) {
        LocalMediaDrmCallback(clearKeyLicenseJson().encodeToByteArray())
    } else {
        val url = licenseUrl?.toHttpUrlOrNull() ?: return null
        // Only headers explicitly declared for the license request may leave the
        // media origin. Playback cookies often grant access to the channel URL.
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val target = request.url
                if (url.isHttps && !target.isHttps) throw IOException("Insecure license redirect")
                val sameOrigin = target.scheme == url.scheme && target.host == url.host && target.port == url.port
                chain.proceed(if (sameOrigin) request else request.newBuilder().apply {
                    licenseHeaders.keys.forEach { removeHeader(it) }
                }.build())
            }.build()
        val dataSourceFactory = OkHttpDataSource.Factory(client)
        HttpMediaDrmCallback(url.toString(), true, dataSourceFactory).apply {
            licenseHeaders.forEach { (name, value) -> setKeyRequestProperty(name, value) }
        }
    }
    val manager = DefaultDrmSessionManager.Builder()
        .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
        .build(callback)
    return DrmSessionManagerProvider { manager }
}
