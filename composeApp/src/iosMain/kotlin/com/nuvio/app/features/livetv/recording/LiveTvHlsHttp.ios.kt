package com.nuvio.app.features.livetv.recording

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies

internal actual fun liveTvHlsHttpClient(): HttpClient = HttpClient(Darwin) {
    install(HttpCookies)
    engine { configureSession { HTTPCookieStorage = null; HTTPShouldSetCookies = false } }
    install(HttpTimeout) { connectTimeoutMillis = 20_000; socketTimeoutMillis = 60_000; requestTimeoutMillis = 120_000 }
    expectSuccess = false
    followRedirects = true
}
