package com.hhfps.client

/**
 * Minimal client-side state container used by network handlers. Kept free of client-only
 * classes so the common module can touch it safely on a dedicated server.
 */
object ClientState {
    @Volatile
    var loadingOverlayText: String? = null
}
