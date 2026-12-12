package com.hhfps.common.match

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.hhfps.common.map.MapCatalog
import com.hhfps.common.map.MapMetadata
import com.hhfps.config.HhfpsConfig
import com.hhfps.core.MapPriorityResolver
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import org.slf4j.LoggerFactory
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/**
 * Pre-connection matchmaking service (runs inside the game server process).
 *
 * Flow: the client main menu talks HTTP to this service and queues *before* joining the
 * server. When enough players queue, a match is pre-assigned (map + match dimension) and
 * each player is marked ASSIGNED. The client then connects to the game server; login
 * consumes the assignment and starts/joins the match.
 */
object MatchmakerService {
    private val LOGGER = LoggerFactory.getLogger("hhfps/matchmaker")
    private val lock = Object()
    private val gson = Gson()

    private data class QueueEntry(val name: String, val preferredMap: String, var queuedAt: Long = 0)

    class PendingAssignment internal constructor(
        internal val names: MutableSet<String> = mutableSetOf(),
        internal val teamsByName: MutableMap<String, Int> = mutableMapOf(),
        val map: MapMetadata,
        val dimension: ResourceKey<Level>,
        internal var instance: MatchInstance? = null,
        internal var createdAt: Long = 0,
    )

    /** A pre-connection party: everyone in it is queued and matched together, on the same team. */
    class Party(val code: String, var leader: String) {
        val members: MutableSet<String> = LinkedHashSet()
    }

    /** name -> last tick we saw this player (menu polling counts as online). */
    private val lastSeen = HashMap<String, Long>()
    private const val PRESENCE_TTL_TICKS = 400L   // 20s without any request = offline

    private data class Invite(val from: String, val code: String, val at: Long)
    private val invites = HashMap<String, MutableList<Invite>>()

    private val parties = HashMap<String, Party>()
    private val partyOf = HashMap<String, String>()

    private val queue = LinkedHashMap<String, QueueEntry>()
    private val pendingByName = HashMap<String, PendingAssignment>()
    private var server: MinecraftServer? = null
    private var http: HttpServer? = null

    // ---- lifecycle ----

    fun start(srv: MinecraftServer) {
        server = srv
        if (!HhfpsConfig.matchmakerEnabled.get()) {
            LOGGER.info("matchmaker disabled by config")
            return
        }
        if (!srv.isDedicatedServer) return
        val host = HhfpsConfig.matchmakerHost.get()
        val port = HhfpsConfig.matchmakerPort.get()
        try {
            http = HttpServer.create(InetSocketAddress(host, port), 16).apply {
                createContext("/hhfps/queue") { ex -> handleQueue(ex) }
                createContext("/hhfps/status") { ex -> handleStatus(ex) }
                createContext("/hhfps/party") { ex -> handleParty(ex) }
                createContext("/hhfps/health") { ex -> respond(ex, 200, mapOf("ok" to true, "queue" to queueSize())) }
                executor = Executors.newCachedThreadPool()
                start()
            }
            LOGGER.info("matchmaker listening on http://{}:{}", host, port)
        } catch (t: Throwable) {
            LOGGER.error("matchmaker failed to start on {}:{}: {}", host, port, t.message)
        }
    }

    fun onPlayerLeave(name: String) {
        synchronized(lock) { lastSeen.remove(name.lowercase()) }
    }

    /**
     * Forget a player's queue slot and pending assignment.
     *
     * Without this, quitting a match leaves the "assigned" state behind: the client keeps polling,
     * sees itself assigned, reconnects and is dropped straight back into the match it just left.
     */
    fun forgetAssignment(name: String) {
        val key = name.lowercase()
        synchronized(lock) {
            queue.remove(key)
            pendingByName.remove(key)
        }
    }

    fun stop() {
        http?.stop(0)
        http = null
        server = null
        synchronized(lock) {
            queue.clear()
            pendingByName.clear()
        }
    }

    fun teamFor(pa: PendingAssignment, name: String, teamCount: Int): Int =
        pa.teamsByName[name.lowercase()]?.mod(teamCount) ?: 0

    /** Record activity; anyone polling the status service (i.e. sitting in the main menu) is online. */
    private fun touch(name: String) {
        if (name.isBlank()) return
        lastSeen[name.lowercase()] = server?.tickCount?.toLong() ?: 0L
    }

    /** name|state lines: in_game / queued / party / menu. */
    private fun onlineString(): String = synchronized(lock) {
        val now = server?.tickCount?.toLong() ?: 0L
        val out = LinkedHashMap<String, String>()
        server?.playerList?.players?.forEach { out[it.gameProfile.name.lowercase()] = "in_game" }
        for ((name, tick) in lastSeen) {
            if (now - tick > PRESENCE_TTL_TICKS) continue
            if (out.containsKey(name)) continue
            out[name] = when {
                pendingByName.containsKey(name) -> "assigned"
                queue.containsKey(name) -> "queued"
                partyOf.containsKey(name) -> "party"
                else -> "menu"
            }
        }
        out.entries.joinToString("\n") { "${it.key}|${it.value}" }
    }

    /** "from|code" lines of pending party invites for this player. */
    private fun invitesString(name: String): String = synchronized(lock) {
        val now = server?.tickCount?.toLong() ?: 0L
        invites[name.lowercase()]?.filter { now - it.at < 1200L }?.joinToString("\n") { "${it.from}|${it.code}" }.orEmpty()
    }

    fun pendingCount(): Int = synchronized(lock) { pendingByName.values.toSet().count { it.instance == null } }

    // ---- tick: assign + expire ----

    fun tick(srv: MinecraftServer) {
        if (srv.tickCount % 20L != 0L) return
        assignMatches(srv)
        expirePending(srv)
    }

    private fun assignMatches(srv: MinecraftServer) {
        val min = HhfpsConfig.matchMinPlayers.get()
        if (queueSize() < min) return
        if (!MatchManager.hasCapacity()) return

        val rules = MatchManager.matchRules()
        val chosen: List<QueueEntry> = synchronized(lock) {
            val picked = LinkedHashMap<String, QueueEntry>()
            for (entry in queue.values) {
                if (picked.size >= rules.totalPlayers) break
                val code = partyOf[entry.name]
                if (code != null) {
                    val party = parties[code] ?: continue
                    // a party only queues as a whole: skip it until every member asked for a match
                    if (!party.members.all { queue.containsKey(it) }) continue
                    party.members.forEach { member -> queue[member]?.let { picked[member] = it } }
                } else {
                    picked[entry.name] = entry
                }
            }
            picked.values.take(rules.totalPlayers)
        }
        if (chosen.isEmpty() || chosen.size < min) return

        val preferred = HashMap<String, Int>()
        chosen.forEach { if (it.preferredMap.isNotBlank()) preferred[it.preferredMap] = (preferred[it.preferredMap] ?: 0) + 1 }
        val entries = MapCatalog.all().map { MapPriorityResolver.MapEntry(it.id, it.priority) }
        if (entries.isEmpty()) return
        val freeSlots = entries.associate { it.id to 1 }
        val selection = MapPriorityResolver.select(entries, preferred, freeSlots, 1, true) ?: return
        val map = MapCatalog.get(selection.map.id) ?: return
        val dim = MatchManager.acquireDimension() ?: return

        val pending = PendingAssignment(map = map, dimension = dim, createdAt = srv.tickCount.toLong())
        pending.names.addAll(chosen.map { it.name })
        // team assignment: each party occupies one team together, solo players fill the rest
        synchronized(lock) {
            val usedTeams = HashMap<String, Int>()
            var nextTeam = 0
            val seenParties = HashSet<String>()
            for (entry in chosen) {
                val code = partyOf[entry.name]
                if (code != null && seenParties.add(code)) {
                    usedTeams[code] = nextTeam % rules.teams
                    nextTeam++
                }
                val team = if (code != null) usedTeams[code] ?: 0 else (nextTeam++ % rules.teams)
                pending.teamsByName[entry.name] = team
            }
        }
        synchronized(lock) {
            chosen.forEach { queue.remove(it.name); pendingByName[it.name] = pending }
        }
        LOGGER.info(
            "match assigned: players={} map={} dimension={}",
            chosen.joinToString(",") { it.name }, map.id, dim.location(),
        )
    }

    private fun expirePending(srv: MinecraftServer) {
        val timeout = HhfpsConfig.matchmakerAssignmentTimeoutTicks.get()
        val expired = mutableListOf<PendingAssignment>()
        synchronized(lock) {
            for (pa in pendingByName.values.toSet()) {
                if (pa.instance == null && srv.tickCount - pa.createdAt > timeout) expired += pa
            }
            expired.forEach { pa ->
                pa.names.forEach { pendingByName.remove(it) }
            }
        }
        for (pa in expired) {
            MatchManager.releaseDimension(pa.dimension)
            LOGGER.warn("pending match expired before players connected: map={} dimension={}", pa.map.id, pa.dimension.location())
        }
    }

    // ---- login hook ----

    fun onPlayerLogin(srv: MinecraftServer, playerName: String): Boolean {
        val key = playerName.lowercase()
        val pa = synchronized(lock) { pendingByName.remove(key) } ?: return false
        pa.names.remove(key)
        if (pa.instance != null && pa.instance!!.state != MatchState.DEAD && pa.instance!!.state != MatchState.ABORTED) {
            synchronized(lock) { pendingByName.entries.removeIf { it.value === pa } }
            return MatchManager.joinPendingAssignment(srv, pa, playerName)
        }
        return MatchManager.joinPendingAssignment(srv, pa, playerName)
    }

    // ---- HTTP ----

    private fun handleQueue(ex: HttpExchange) {
        try {
            if (ex.requestMethod != "POST") { respond(ex, 405, mapOf("error" to "POST only")); return }
            val body = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                ?: return respond(ex, 400, mapOf("error" to "bad json"))
            val name = (json.get("name")?.asString ?: "").trim().lowercase()
            if (name.isEmpty()) return respond(ex, 400, mapOf("error" to "name required"))

            if (ex.requestURI.path.endsWith("/leave")) {
                leave(name)
                respond(ex, 200, statusJson(name))
                return
            }
            touch(name)
            val preferred = json.get("preferredMap")?.asString ?: ""
            synchronized(lock) {
                val namesToQueue = LinkedHashSet<String>()
                namesToQueue += name
                partyOf[name]?.let { code -> parties[code]?.members?.let { namesToQueue.addAll(it) } }
                for (n in namesToQueue) {
                    if (!pendingByName.containsKey(n) && !queue.containsKey(n)) {
                        queue[n] = QueueEntry(n, preferred, System.nanoTime())
                    }
                }
            }
            LOGGER.info("matchmaker queue join: {} (preferred={})", name, preferred)
            respond(ex, 200, statusJson(name))
        } catch (t: Throwable) {
            LOGGER.error("matchmaker queue handler error: {}", t.message)
            runCatching { respond(ex, 500, mapOf("error" to (t.message ?: "error"))) }
        } finally {
            ex.close()
        }
    }

    private fun handleParty(ex: HttpExchange) {
        try {
            val query = ex.requestURI.query ?: ""
            fun param(key: String): String = query.split('&')
                .firstOrNull { it.startsWith("$key=") }
                ?.substringAfter("=")
                ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8) }
                ?.trim() ?: ""
            val name = param("name").lowercase()
            touch(name)
            val action = param("action").ifBlank { "status" }
            if (name.isEmpty()) {
                respond(ex, 400, mapOf("error" to "name required"))
                return
            }
            when (action) {
                "create" -> {
                    synchronized(lock) {
                        partyOf[name]?.let { parties[it]?.let { old -> old.members.forEach { m -> partyOf.remove(m) }; parties.remove(it) } }
                        val code = generatePartyCode()
                        val party = Party(code, name)
                        party.members += name
                        parties[code] = party
                        partyOf[name] = code
                        LOGGER.info("party created: {} by {}", code, name)
                    }
                }
                "join" -> {
                    val code = param("code").uppercase()
                    synchronized(lock) {
                        val party = parties[code]
                        if (party == null) {
                            respond(ex, 404, mapOf("error" to "party not found"))
                            return
                        }
                        party.members += name
                        partyOf[name] = code
                        LOGGER.info("party join: {} -> {} (size {})", name, code, party.members.size)
                    }
                }
                "invite" -> {
                    val target = param("target").lowercase()
                    if (target.isBlank()) {
                        respond(ex, 400, mapOf("error" to "target required"))
                        return
                    }
                    touch(target)
                    synchronized(lock) {
                        val code = partyOf[name]
                        val party = code?.let { parties[it] }
                        if (party == null) {
                            respond(ex, 409, mapOf("error" to "先创建队伍"))
                            return
                        }
                        val list = invites.getOrPut(target) { mutableListOf() }
                        list.removeIf { it.from == name }
                        list += Invite(name, party.code, server?.tickCount?.toLong() ?: 0L)
                        LOGGER.info("party invite: {} -> {} ({})", name, target, party.code)
                    }
                }
                "accept" -> {
                    val from = param("from").lowercase()
                    synchronized(lock) {
                        val list = invites[name]
                        val invite = list?.firstOrNull { it.from == from }
                        if (invite == null) {
                            respond(ex, 404, mapOf("error" to "邀请已失效"))
                            return
                        }
                        list.remove(invite)
                        val party = parties[invite.code]
                        if (party == null) {
                            respond(ex, 404, mapOf("error" to "队伍已解散"))
                            return
                        }
                        party.members += name
                        partyOf[name] = invite.code
                        LOGGER.info("party invite accepted: {} joined {}", name, invite.code)
                    }
                }
                "decline" -> {
                    val from = param("from").lowercase()
                    synchronized(lock) {
                        invites[name]?.removeIf { it.from == from }
                    }
                }
                "leave" -> {
                    synchronized(lock) {
                        val code = partyOf.remove(name)
                        if (code != null) {
                            val party = parties[code]
                            party?.members?.remove(name)
                            if (party != null && (party.members.isEmpty() || party.leader == name)) {
                                party.members.forEach { partyOf.remove(it) }
                                parties.remove(code)
                            }
                        }
                    }
                }
            }
            respond(ex, 200, partyJson(name))
        } catch (t: Throwable) {
            LOGGER.error("party handler error: {}", t.message)
            runCatching { respond(ex, 500, mapOf("error" to (t.message ?: "error"))) }
        } finally {
            ex.close()
        }
    }

    private fun generatePartyCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        var code: String
        do {
            code = (1..4).map { chars.random() }.joinToString("")
        } while (parties.containsKey(code))
        return code
    }

    private fun partyJson(name: String): Map<String, Any?> = synchronized(lock) {
        val code = partyOf[name]
        val party = code?.let { parties[it] }
        mapOf(
            "ok" to true,
            "inParty" to (party != null),
            "code" to (party?.code ?: ""),
            "leader" to (party?.leader ?: ""),
            "members" to (party?.members?.toList() ?: emptyList<String>()),
            "size" to (party?.members?.size ?: 0),
        )
    }

    private fun handleStatus(ex: HttpExchange) {
        try {
            val query = ex.requestURI.query ?: ""
            val name = query.split('&').firstOrNull { it.startsWith("name=") }?.substringAfter("=")
                ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8) }?.trim()?.lowercase() ?: ""
            touch(name)
            respond(ex, 200, statusJson(name))
        } catch (t: Throwable) {
            runCatching { respond(ex, 500, mapOf("error" to (t.message ?: "error"))) }
        } finally {
            ex.close()
        }
    }

    private fun leave(name: String) {
        synchronized(lock) {
            val code = partyOf[name]
            if (code != null) {
                val party = parties[code]
                if (party != null && party.leader == name) {
                    // leader leaving dissolves the party (members stay queued as solo players)
                    party.members.forEach { partyOf.remove(it) }
                    parties.remove(code)
                }
            }
            queue.remove(name)
            val pa = pendingByName[name]
            if (pa != null && pa.instance == null) {
                pa.names.remove(name)
                pendingByName.remove(name)
                if (pa.names.isEmpty()) MatchManager.releaseDimension(pa.dimension)
            }
        }
        LOGGER.info("matchmaker queue leave: {}", name)
    }

    private fun queueSize(): Int = synchronized(lock) { queue.size }

    /** Ordered map pool for display (priority order, highest first). */
    private fun mapPoolString(): String = MapCatalog.all().joinToString("\n") { "${it.id}|${it.displayName}" }

    private fun statusJson(name: String): Map<String, Any?> = synchronized(lock) {
        val maps = mapPoolString()
        val pa = pendingByName[name]
        val party = partyOf[name]?.let { parties[it] }
        val base: Map<String, Any?> = when {
            pa != null -> mapOf(
                "phase" to "ASSIGNED",
                "queueSize" to queue.size,
                "map" to pa.map.id,
                "maps" to maps,
                "message" to "匹配成功，正在连接服务器…",
            )
            queue.containsKey(name) -> mapOf(
                "phase" to "QUEUED",
                "queueSize" to queue.size,
                "map" to queue[name]?.preferredMap.orEmpty(),
                "maps" to maps,
                "message" to "排队中（${queue.size} 人）",
            )
            else -> mapOf(
                "phase" to "IDLE",
                "queueSize" to queue.size,
                "map" to "",
                "maps" to maps,
                "message" to "未匹配",
            )
        }
        // party info rides along so the menu can render the lobby without extra calls
        base + mapOf(
            "partyCode" to (party?.code ?: ""),
            "partySize" to (party?.members?.size ?: 0),
            "partyLeader" to (party?.leader ?: ""),
            "partyMembers" to (party?.members?.toList() ?: emptyList<String>()),
            "online" to onlineString(),
            "invites" to invitesString(name),
        )
    }

    private fun respond(ex: HttpExchange, code: Int, body: Map<String, Any?>) {
        val bytes = gson.toJson(body).toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.responseHeaders.add("Access-Control-Allow-Origin", "*")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
