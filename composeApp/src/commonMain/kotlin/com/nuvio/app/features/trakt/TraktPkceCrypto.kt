package com.nuvio.app.features.trakt

import com.nuvio.app.core.auth.PkceCrypto

/**
 * Trakt's platform crypto: a secure random source for the PKCE verifier/state
 * and SHA-256 for the S256 challenge.
 */
internal expect object TraktPkceCrypto : PkceCrypto
