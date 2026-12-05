package com.hhfps.client

/**
 * Minimal client-side state container used by network handlers. Kept free of client-only
 * classes so the common module can touch it safely on a dedicated server.
 */
object ClientState {
    @Volatile
    var loadingOverlayText: String? = null

    /** Map id to queue for right after joining the server from the main menu. */
    @Volatile
    var pendingJoinMap: String? = null

    /** Last map list string received from the server ("id|name" lines). */
    @Volatile
    var cachedMaps: String = ""

    /** True while the local player is inside a running match. */
    @Volatile
    var inMatch: Boolean = false
}
