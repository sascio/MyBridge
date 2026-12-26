package com.nuvio.app.core.build

internal val appUserAgent: String
    get() = "StreamBridge/${AppVersionConfig.VERSION_NAME.ifBlank { "dev" }}"
