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

    /** Canonical loadout code from the server (empty = nothing saved yet). */
    @Volatile
    var loadoutCode: String = ""

    /** One gun id per line: what the client may pick from (TaCZ index snapshot from the server). */
    @Volatile
    var knownGuns: String = ""

    /** Last loadout status message from the server (kept for the UI status line). */
    @Volatile
    var loadoutMessage: String = ""

    /** Timestamp of the last loadout sync, used for a short "saved" flash in the UI. */
    @Volatile
    var loadoutSyncedAt: Long = 0L

    fun onLoadoutSync(code: String, message: String) {
        loadoutCode = code
        loadoutMessage = message
        loadoutSyncedAt = System.currentTimeMillis()
    }

    fun knownGunIds(): List<String> = knownGuns.split('\n').filter { it.isNotBlank() }

    /** Match-start banner (shown for a few seconds by the HUD layer). */
    data class MatchBanner(val title: String, val subtitle: String, val untilMillis: Long)

    @Volatile
    var matchBanner: MatchBanner? = null

    fun onMatchAssigned(mapName: String, mode: String, teamIndex: Int, teams: Int, teamSize: Int) {
        val title = if (mapName.isBlank()) "对局开始" else mapName
        val sub = "$mode · ${teams} 队 x $teamSize 人 · 你是队伍 ${teamIndex + 1}"
        matchBanner = MatchBanner(title, sub, System.currentTimeMillis() + 5_000L)
    }

    /** Short notice shown on the main menu after leaving / losing a server connection. */
    @Volatile
    var lastNotice: String? = null

    /** Latest authoritative scoreboard snapshot (null = not in a match). */
    @Volatile
    var matchHud: com.hhfps.net.HhfpsPackets.MatchHudPayload? = null

    /** Kill-feed entries: rendered newest-first and expired client side. */
    data class KillLine(val killer: String, val victim: String, val atMillis: Long)

    private val killFeed = java.util.concurrent.CopyOnWriteArrayList<KillLine>()

    /** Keep the feed short: hundreds of deaths in one match must not grow memory. */
    fun pushKill(killer: String, victim: String) {
        killFeed.add(KillLine(killer, victim, System.currentTimeMillis()))
        while (killFeed.size > 8) killFeed.removeAt(0)
    }

    fun killLines(nowMillis: Long, keepMillis: Long = 6_000L): List<KillLine> {
        killFeed.removeIf { nowMillis - it.atMillis > keepMillis }
        return killFeed.toList()
    }

    fun clearMatchState() {
        matchHud = null
        killFeed.clear()
    }
}
