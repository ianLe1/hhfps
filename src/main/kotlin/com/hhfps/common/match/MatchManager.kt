package com.hhfps.common.match

import com.hhfps.common.map.MapCatalog
import com.hhfps.common.map.MapMetadata
import com.hhfps.config.HhfpsConfig
import com.hhfps.core.MapPriorityResolver
import com.hhfps.core.MatchRules
import com.hhfps.net.HhfpsPackets
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.core.registries.Registries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.PacketDistributor
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Server-side matchmaking + match lifecycle manager (P1a, single server / plan A).
 *
 * Queue: `/hhfps queue join [map]` (dev). Every tick the manager tries to start a match
 * when enough players wait and capacity exists; matches advance through their state machine
 * and release their dimension when done.
 */
object MatchManager {
    private val LOGGER = LoggerFactory.getLogger("hhfps/match")

    private var server: MinecraftServer? = null
    private var allocator: MatchServerAllocator? = null
    private val queue: LinkedHashMap<UUID, String?> = LinkedHashMap()
    private val matches: MutableList<MatchInstance> = mutableListOf()

    /** Snapshot of running matches (radar/HUD tick walk this list). */
    fun instances(): List<MatchInstance> = matches.toList()
    private val playerMatch: MutableMap<UUID, MatchInstance> = mutableMapOf()
    private var queueCooldown: Int = 0

    fun attach(s: MinecraftServer) {
        server = s
        allocator = DimensionPoolAllocator(parseDimensionIds())
        queue.clear()
        matches.clear()
        playerMatch.clear()
        MapCatalog.reload()
        MatchmakerService.start(s)
        LOGGER.info("match manager attached ({} match dimensions)", allocator?.freeCount() ?: 0)
    }

    fun detach() {
        MatchmakerService.stop()
        matches.toList().forEach { endMatch(it) }
        queue.clear()
        matches.clear()
        playerMatch.clear()
        server = null
        allocator = null
    }

    private fun parseDimensionIds(): List<ResourceKey<Level>> =
        HhfpsConfig.matchDimensionIds.get()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(it)) }

    private fun rules(): MatchRules = MatchRules(
        scoreLimitPerTeam = HhfpsConfig.matchScoreLimit.get(),
        timeLimitSeconds = HhfpsConfig.matchTimeLimitMinutes.get() * 60,
    )

    // ---- shared helpers (used by MatchmakerService) ----

    fun matchRules(): MatchRules = rules()

    fun hasCapacity(): Boolean =
        (allocator?.freeCount() ?: 0) > 0 &&
            (matches.size + MatchmakerService.pendingCount()) < HhfpsConfig.maxConcurrentMatches.get()

    fun acquireDimension(): ResourceKey<Level>? = allocator?.acquire()

    fun releaseDimension(dimension: ResourceKey<Level>) = allocator?.release(dimension)

    /** Join a player into a pre-assigned match (called on login). */
    fun joinPendingAssignment(srv: MinecraftServer, pa: MatchmakerService.PendingAssignment, playerName: String): Boolean {
        val player = srv.playerList.getPlayerByName(playerName) ?: return false
        val level = srv.getLevel(pa.dimension) ?: return false
        val existing = pa.instance
        if (existing != null && matches.contains(existing) && existing.state != MatchState.DEAD && existing.state != MatchState.ABORTED) {
            existing.addPlayer(player, existing.allPlayers.size % existing.teams.size)
            playerMatch[player.uuid] = existing
            existing.teleportToTeamSpawn(player)
            PacketDistributor.sendToPlayer(player, HhfpsPackets.MatchStatePayload(1))
            existing.sendAssigned(player)
            player.sendSystemMessage(Component.literal("已加入进行中的对局：${existing.metadata.id}"))
            return true
        }
        val instance = MatchInstance(pa.map, pa.dimension, rules())
        instance.addPlayer(player, com.hhfps.common.match.MatchmakerService.teamFor(pa, playerName, rules().teams))
        playerMatch[player.uuid] = instance
        try {
            instance.begin(level)
        } catch (t: Throwable) {
            LOGGER.error("pending match start failed", t)
            playerMatch.remove(player.uuid)
            releaseDimension(pa.dimension)
            return false
        }
        matches += instance
        pa.instance = instance
        // 训练/测试补位：默认关闭，HHFPS_BOTS=<每队数量> 时才填
        BotManager.perTeamFromEnv().let { perTeam ->
            if (perTeam > 0) BotManager.fill(instance, perTeam)
        }
        PacketDistributor.sendToPlayer(player, HhfpsPackets.MatchStatePayload(1))
        instance.sendAssigned(player)
        broadcastQueueStatus()
        LOGGER.info("pending match started: map={} dim={} player={}", pa.map.id, pa.dimension.location(), playerName)
        return true
    }

    // ---- queue ----

    fun enqueue(player: ServerPlayer, preferredMap: String?): Boolean {
        if (queue.containsKey(player.uuid) || playerMatch.containsKey(player.uuid)) {
            player.sendSystemMessage(Component.literal("你已经在队列中或对局中"))
            return false
        }
        queue[player.uuid] = preferredMap
        player.sendSystemMessage(Component.literal("已加入匹配队列（等待中：${queue.size} 人）"))
        broadcastQueueStatus()
        return true
    }

    fun dequeue(player: ServerPlayer): Boolean {
        if (queue.remove(player.uuid) == null) {
            player.sendSystemMessage(Component.literal("你不在匹配队列中"))
            return false
        }
        player.sendSystemMessage(Component.literal("已离开匹配队列"))
        broadcastQueueStatus()
        return true
    }

    fun onLogout(player: ServerPlayer) {
        queue.remove(player.uuid)
        // quitting a match must also end the participation and the pending assignment, otherwise the
        // matchmaker keeps reporting "assigned" and the client reconnects into the match it just left
        val instance = playerMatch.remove(player.uuid)
        if (instance != null) {
            instance.removePlayer(player.uuid)
            if (instance.allPlayers.isEmpty()) {
                // an empty match has nothing left to play out: either let the tick loop finish it, or
                // release it straight away when it never got going
                if (instance.state == MatchState.LIVE || instance.state == MatchState.PREPARING) {
                    instance.forceEnd()
                } else {
                    releaseMatch(instance)
                }
                LOGGER.info("match ended by last player leaving: {}", instance.metadata.id)
            }
        }
        MatchmakerService.forgetAssignment(player.gameProfile.name)
    }

    /** Bots are real players to the rest of the match code, so they live in the same roster map. */
    fun registerBot(bot: ServerPlayer, instance: MatchInstance) {
        playerMatch[bot.uuid] = instance
    }

    fun unregisterBot(bot: ServerPlayer) {
        playerMatch.remove(bot.uuid)
    }

    fun instanceOf(player: ServerPlayer): MatchInstance? = playerMatch[player.uuid]

    // ---- queue UI sync (P1b) ----

    private val menuProbeTicks: MutableMap<UUID, Int> = HashMap()

    fun onQueueAction(action: String, preferredMap: String, player: ServerPlayer) {
        when (action) {
            "join" -> if (enqueue(player, preferredMap.ifBlank { null })) broadcastQueueStatus()
            "leave" -> if (dequeue(player)) broadcastQueueStatus()
        }
        sendQueueStatus(player, open = action == "status")
    }

    fun scheduleMenuProbe(player: ServerPlayer, ticks: Int = 60) {
        menuProbeTicks[player.uuid] = ticks
    }

    fun queueMapsString(): String = MapCatalog.all().joinToString("\n") { "${it.id}|${it.displayName}" }

    fun sendQueueStatus(player: ServerPlayer, open: Boolean) {
        val payload = HhfpsPackets.QueueStatusPayload(
            open = open,
            queueSize = queue.size,
            inQueue = queue.containsKey(player.uuid),
            inMatch = playerMatch.containsKey(player.uuid),
            maps = queueMapsString(),
        )
        PacketDistributor.sendToPlayer(player, payload)
    }

    fun broadcastQueueStatus() {
        val srv = server ?: return
        for (p in srv.playerList.players) {
            sendQueueStatus(p, open = false)
        }
    }

    fun isMatchLevel(level: Level): Boolean = matches.any { it.level === level }

    fun activeMatches(): List<MatchInstance> = matches.toList()

    // ---- tick ----

    fun onTick(s: MinecraftServer) {
        if (server !== s) return
        if (++queueCooldown % 20 == 0) {
            maybeStartQueueMatch()
        }
        MatchmakerService.tick(s)
        if (menuProbeTicks.isNotEmpty()) {
            val iter = menuProbeTicks.entries.iterator()
            while (iter.hasNext()) {
                val e = iter.next()
                val remaining = e.value - 1
                if (remaining <= 0) {
                    iter.remove()
                    s.playerList.getPlayer(e.key)?.let { p ->
                        sendQueueStatus(p, open = true)
                        LOGGER.info("menu probe sent to {}", p.gameProfile.name)
                    }
                } else {
                    e.setValue(remaining)
                }
            }
        }
        matches.toList().forEach { m ->
            if (!m.tick()) releaseMatch(m)
        }
        enforceBounds()
    }

    private fun maybeStartQueueMatch() {
        val srv = server ?: return
        if (queue.isEmpty()) return
        if (matches.size >= HhfpsConfig.maxConcurrentMatches.get()) return
        if ((allocator?.freeCount() ?: 0) <= 0) return
        val minPlayers = HhfpsConfig.matchMinPlayers.get()
        if (queue.size < minPlayers) return

        // seats we will actually fill: current queue players (bots fill in P1b)
        val neededSeats = queue.size.coerceAtMost(rules().totalPlayers)

        val preferred = HashMap<String, Int>()
        queue.values.filterNotNull().forEach { id -> preferred[id] = (preferred[id] ?: 0) + 1 }

        val perMap = HhfpsConfig.instancesPerMap.get()
        val freeSlots = HashMap<String, Int>()
        val entries = MapCatalog.all().map { m ->
            freeSlots[m.id] = (perMap - matches.count { it.metadata.id == m.id }).coerceAtLeast(0)
            MapPriorityResolver.MapEntry(m.id, m.priority)
        }
        val selection = MapPriorityResolver.select(
            candidates = entries,
            preferred = preferred,
            freeSlots = freeSlots,
            neededSlots = 1,
            serverCapacityOk = (allocator?.freeCount() ?: 0) > 0 && matches.size < HhfpsConfig.maxConcurrentMatches.get(),
        ) ?: return

        val map = MapCatalog.get(selection.map.id) ?: return
        val players = queue.keys.toList().take(neededSeats).mapNotNull { srv.playerList.getPlayer(it) }
        if (players.size < minPlayers) return
        startMatch(map, players, rules())
    }

    fun startMatch(map: MapMetadata, players: List<ServerPlayer>, matchRules: MatchRules): MatchInstance? {
        val srv = server ?: return null
        val dim = allocator?.acquire() ?: run {
            LOGGER.warn("no free match dimension; cannot start match")
            return null
        }
        val level = srv.getLevel(dim) ?: run {
            LOGGER.error("match dimension {} is missing (datapack not loaded?)", dim.location())
            allocator?.release(dim)
            return null
        }
        val instance = MatchInstance(map, dim, matchRules)
        players.forEachIndexed { i, p -> instance.addPlayer(p, i) }
        players.forEach { p ->
            queue.remove(p.uuid)
            playerMatch[p.uuid] = instance
        }
        try {
            instance.begin(level)
        } catch (t: Throwable) {
            LOGGER.error("match {} failed to start", map.id, t)
            players.forEach { playerMatch.remove(it.uuid) }
            allocator?.release(dim)
            return null
        }
        matches += instance
        val matchState = HhfpsPackets.MatchStatePayload(1)
        for (uuid in instance.allPlayers) {
            srv.playerList.getPlayer(uuid)?.let { p -> PacketDistributor.sendToPlayer(p, matchState) }
        }
        broadcastQueueStatus()
        LOGGER.info("match started: map={} dim={} players={}", map.id, dim.location(), players.size)
        return instance
    }

    fun endMatch(instance: MatchInstance) {
        instance.forceEnd()
        instance.tick() // drive ENDING -> DEAD immediately
        if (instance.state == MatchState.DEAD) releaseMatch(instance)
    }

    fun endAll() {
        matches.toList().forEach { endMatch(it) }
    }

    private fun releaseMatch(instance: MatchInstance) {
        BotManager.clear(instance)
        matches.remove(instance)
        instance.allPlayers.forEach { playerMatch.remove(it) }
        allocator?.release(instance.dimension)
        broadcastQueueStatus()
        val srv = server
        if (srv != null) {
            for (uuid in instance.allPlayers) {
                srv.playerList.getPlayer(uuid)?.let { p -> sendQueueStatus(p, open = true) }
            }
        }
        LOGGER.info("match released: dim={}", instance.dimension.location())
    }

    private fun enforceBounds() {
        val srv = server ?: return
        for (m in matches) {
            val lvl = m.level ?: continue
            for (uuid in m.allPlayers) {
                val p = srv.playerList.getPlayer(uuid) ?: continue
                if (p.level() !== lvl) continue
                if (m.inBounds(p.x, p.y, p.z)) continue
                p.sendSystemMessage(Component.literal("你已离开地图边界，已传送回出生点"))
                m.teleportToTeamSpawn(p)
            }
        }
    }

    // ---- dev helpers ----

    fun debugStart(s: MinecraftServer, mapId: String?, secondsOverride: Int?, sourcePlayer: ServerPlayer?): Boolean {
        val map = mapId?.let { MapCatalog.get(it) } ?: MapCatalog.all().firstOrNull() ?: return false
        val base = rules()
        val custom = if (secondsOverride != null) base.copy(timeLimitSeconds = secondsOverride.coerceIn(5, 3600)) else base
        val players = listOfNotNull(sourcePlayer)
        return startMatch(map, players, custom) != null
    }

    fun sendSyncProbe(player: ServerPlayer) {
        val overlay = HhfpsPackets.LoadingOverlayPayload(true, "sync-test:" + player.gameProfile.name)
        PacketDistributor.sendToPlayer(player, overlay)
        PacketDistributor.sendToPlayer(player, HhfpsPackets.LoadingOverlayPayload(false, ""))
        LOGGER.info("sync probe sent to {}", player.gameProfile.name)
    }

    fun sendOverlay(instance: MatchInstance, show: Boolean, text: String) {
        val srv = server ?: return
        val payload = HhfpsPackets.LoadingOverlayPayload(show, text)
        for (uuid in instance.allPlayers) {
            srv.playerList.getPlayer(uuid)?.let { p ->
                PacketDistributor.sendToPlayer(p, payload)
            }
        }
    }
}
