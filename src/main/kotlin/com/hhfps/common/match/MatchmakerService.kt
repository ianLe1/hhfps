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
        val map: MapMetadata,
        val dimension: ResourceKey<Level>,
        internal var instance: MatchInstance? = null,
        internal var createdAt: Long = 0,
    )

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
                createContext("/hhfps/health") { ex -> respond(ex, 200, mapOf("ok" to true, "queue" to queueSize())) }
                executor = Executors.newCachedThreadPool()
                start()
            }
            LOGGER.info("matchmaker listening on http://{}:{}", host, port)
        } catch (t: Throwable) {
            LOGGER.error("matchmaker failed to start on {}:{}: {}", host, port, t.message)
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

        val chosen: List<QueueEntry> = synchronized(lock) {
            queue.values.take(MatchManager.matchRules().totalPlayers)
        }
        if (chosen.size < min) return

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
            val preferred = json.get("preferredMap")?.asString ?: ""
            synchronized(lock) {
                if (pendingByName.containsKey(name)) { /* already assigned */ } else if (!queue.containsKey(name)) {
                    queue[name] = QueueEntry(name, preferred, ex.hashCode().toLong())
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

    private fun handleStatus(ex: HttpExchange) {
        try {
            val query = ex.requestURI.query ?: ""
            val name = query.split('&').firstOrNull { it.startsWith("name=") }?.substringAfter("=")
                ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8) }?.trim()?.lowercase() ?: ""
            respond(ex, 200, statusJson(name))
        } catch (t: Throwable) {
            runCatching { respond(ex, 500, mapOf("error" to (t.message ?: "error"))) }
        } finally {
            ex.close()
        }
    }

    private fun leave(name: String) {
        synchronized(lock) {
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
        when {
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
    }

    private fun respond(ex: HttpExchange, code: Int, body: Map<String, Any?>) {
        val bytes = gson.toJson(body).toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.responseHeaders.add("Access-Control-Allow-Origin", "*")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
