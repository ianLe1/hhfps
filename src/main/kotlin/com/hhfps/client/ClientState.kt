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

    /** Authoritative: the server says the player stands in the practice range (same dimension as the lobby). */
    var inRange: Boolean = false

    /** 特殊装备状态（外骨骼电量）：-1 表示当前没有这类状态要显示。 */
    var specialBattery: Int = -1
    var specialBatteryCap: Int = 1
    var specialBatteryActive: Boolean = false

    fun onSpecialState(battery: Int, cap: Int, active: Boolean) {
        specialBattery = battery
        specialBatteryCap = cap.coerceAtLeast(1)
        specialBatteryActive = active
    }

    /** Applied from the S2C range_state packet: the menu overlay belongs on screen only outside the range. */
    fun onRangeState(inRange: Boolean) {
        this.inRange = inRange
        val mc = net.minecraft.client.Minecraft.getInstance()
        if (!inRange && mc.level != null && com.hhfps.client.lobby.LobbyWorld.inLobby &&
            (mc.screen == null || mc.screen is net.minecraft.client.gui.screens.PauseScreen)
        ) {
            mc.setScreen(com.hhfps.client.screen.HhfpsMainMenuScreen())
        }
    }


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

    /** gunId -> [(attachmentId, typeName)] as reported by the server. */
    private val gunAttachments = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, String>>>()

    fun onGunAttachments(gunId: String, entries: String) {
        gunAttachments[gunId] = entries.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }
    }

    fun attachmentsFor(gunId: String): List<Pair<String, String>>? = gunAttachments[gunId]

    /** Ranking table from the server: `name|points|rankText|kills|deaths|matches|wins` lines. */
    @Volatile
    var progression: String = ""

    fun progressionRows(): List<List<String>> {
        var src = progression
        if (src.isBlank()) {
            src = com.hhfps.client.loadout.GunListCache.loadProgression()
            if (src.isNotBlank()) progression = src
        }
        if (src.isBlank()) {
            // bundled snapshot of the default pack (works offline: the client has no TaCZ index yet)
            val bundled = com.hhfps.common.loadout.BundledCatalog.catalog()
            if (bundled.isNotBlank()) {
                catalog = bundled
                com.hhfps.client.loadout.GunListCache.saveCatalog(bundled)
                if (!bundledLogged) {
                    bundledLogged = true
                    com.hhfps.HhfpsMod.LOGGER.info("catalog loaded from bundled snapshot: {}", com.hhfps.common.loadout.LoadoutCatalog.summary(bundled))
                }
                src = bundled
            }
        }
        if (src.isBlank()) {
            // last resort: build locally from the client's TaCZ index
            val local = runCatching { com.hhfps.common.loadout.LoadoutCatalog.build() }.getOrNull().orEmpty()
            if (local.isNotBlank()) {
                catalog = local
                com.hhfps.client.loadout.GunListCache.saveCatalog(local)
                com.hhfps.HhfpsMod.LOGGER.info("catalog built locally: {}", com.hhfps.common.loadout.LoadoutCatalog.summary(local))
                src = local
            }
        }
        if (src.isBlank()) return emptyList()
        return src.split('\n').mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size >= 7) parts else null
        }
    }

    /** Visible enemy markers from the server: "x|y|z|kind" lines (kind = seen / heard). */
    @Volatile
    var radar: String = ""

    data class RadarMarker(val x: Double, val y: Double, val z: Double, val kind: String)

    /** Parsed radar markers. */
    fun radarMarkers(): List<RadarMarker> {
        if (radar.isBlank()) return emptyList()
        return radar.split('\n').mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 4) return@mapNotNull null
            val x = p[0].toDoubleOrNull() ?: return@mapNotNull null
            val y = p[1].toDoubleOrNull() ?: return@mapNotNull null
            val z = p[2].toDoubleOrNull() ?: return@mapNotNull null
            RadarMarker(x, y, z, p[3])
        }
    }

    private var bundledLogged = false

    /** Server-classified catalog: "slot|id|display" lines (display = literal or `K:<langKey>`). */
    @Volatile
    var catalog: String = ""

    fun onCatalog(entries: String) {
        // ignore empty payloads: they would wipe the bundled/cached catalog every frame
        if (entries.isNotBlank()) catalog = entries
    }

    /** Slot -> (itemId, displayName) list, resolved and cached. */
    fun catalogFor(slot: String): List<Pair<String, String>> {
        var src = catalog
        if (src.isBlank()) {
            src = com.hhfps.client.loadout.GunListCache.loadCatalog()
            if (src.isNotBlank()) catalog = src
        }
        if (src.isBlank()) {
            // bundled snapshot of the default pack (works offline: the client has no TaCZ index yet)
            val bundled = com.hhfps.common.loadout.BundledCatalog.catalog()
            if (bundled.isNotBlank()) {
                catalog = bundled
                com.hhfps.client.loadout.GunListCache.saveCatalog(bundled)
                if (!bundledLogged) {
                    bundledLogged = true
                    com.hhfps.HhfpsMod.LOGGER.info("catalog loaded from bundled snapshot: {}", com.hhfps.common.loadout.LoadoutCatalog.summary(bundled))
                }
                src = bundled
            }
        }
        if (src.isBlank()) {
            // last resort: build locally from the client's TaCZ index
            val local = runCatching { com.hhfps.common.loadout.LoadoutCatalog.build() }.getOrNull().orEmpty()
            if (local.isNotBlank()) {
                catalog = local
                com.hhfps.client.loadout.GunListCache.saveCatalog(local)
                com.hhfps.HhfpsMod.LOGGER.info("catalog built locally: {}", com.hhfps.common.loadout.LoadoutCatalog.summary(local))
                src = local
            }
        }
        if (src.isBlank()) return emptyList()
        return src.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 3)
            if (parts.size < 3 || parts[0] != slot) return@mapNotNull null
            val display = parts[2]
            val name = if (display.startsWith("K:")) {
                runCatching { net.minecraft.network.chat.Component.translatable(display.removePrefix("K:")).string }.getOrDefault(parts[1])
            } else display
            parts[1] to name
        }
    }

    fun knownGunIds(): List<String> {
        val live = knownGuns.split('\n').filter { it.isNotBlank() }
        if (live.isNotEmpty()) return live
        val cached = com.hhfps.client.loadout.GunListCache.load().split('\n').filter { it.isNotBlank() }
        if (cached.isNotEmpty()) knownGuns = cached.joinToString("\n")
        return cached
    }

    /** Match-start banner (shown for a few seconds by the HUD layer). */
    data class MatchBanner(val title: String, val subtitle: String, val untilMillis: Long)

    @Volatile
    var matchBanner: MatchBanner? = null

    fun onMatchAssigned(mapName: String, mode: String, teamIndex: Int, teams: Int, teamSize: Int) {
        val title = if (mapName.isBlank()) "对局开始" else mapName
        val sub = "$mode · ${teams} 队 x $teamSize 人 · 你是队伍 ${teamIndex + 1}"
        matchBanner = MatchBanner(title, sub, System.currentTimeMillis() + 5_000L)
    }

    /** Set when the player asked for the practice range from the menu; consumed after login. */
    @Volatile
    var pendingRangeEntry: Boolean = false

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
