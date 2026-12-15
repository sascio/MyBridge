package com.nuvio.app.features.livetv.recording

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies

internal actual fun liveTvHlsHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(HttpCookies)
    install(HttpTimeout) { connectTimeoutMillis = 20_000; socketTimeoutMillis = 60_000; requestTimeoutMillis = 120_000 }
    expectSuccess = false
    followRedirects = true
}
