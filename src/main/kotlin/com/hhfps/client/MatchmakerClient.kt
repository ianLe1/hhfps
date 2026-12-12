package com.hhfps.client

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.hhfps.config.HhfpsClientConfig
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Client side of the pre-connection matchmaking service: the main menu queues over HTTP
 * before the player ever joins the game server. When the server reports ASSIGNED, the
 * main menu connects to the game server and the login consumes the assignment.
 */
object MatchmakerClient {
    private val LOGGER = LoggerFactory.getLogger("hhfps/matchmaker")
    private val gson = Gson()

    enum class Phase { IDLE, QUEUED, ASSIGNED }

    @Volatile
    var phase: Phase = Phase.IDLE

    /**
     * True from the moment the player asked for a match until that request is spent or cancelled.
     *
     * Only an intentional queue may auto-connect: without this an "assigned" status left over from a
     * match the player just quit would drag them straight back into it on the next poll.
     */
    @Volatile
    var queueIntent: Boolean = false

    @Volatile
    var queueSize: Int = 0

    @Volatile
    var map: String = ""

    /** Ordered map pool ("id|name" lines, highest priority first). */
    @Volatile
    var maps: String = ""

    @Volatile
    var message: String = ""

    /** Current party code (empty = solo). */
    @Volatile
    var partyCode: String = ""

    @Volatile
    var partySize: Int = 0

    /** "name|state" lines of players currently online (menu polling counts). */
    @Volatile
    var online: String = ""

    /** "from|code" lines of pending party invites addressed to us. */
    @Volatile
    var invites: String = ""

    @Volatile
    private var busy = false

    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(2500))
        .build()

    /** Create a party (returns the code through [partyCode] once the response lands). */
    /** Online players as (name, state) pairs. */
    fun onlinePlayers(): List<Pair<String, String>> =
        online.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }

    fun pendingInvites(): List<Pair<String, String>> =
        invites.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }

    fun invite(name: String, target: String) {
        partyGet("/hhfps/party?action=invite&name=" + URLEncoder.encode(name, "UTF-8") + "&target=" + URLEncoder.encode(target, "UTF-8"))
    }

    fun acceptInvite(name: String, from: String) {
        partyGet("/hhfps/party?action=accept&name=" + URLEncoder.encode(name, "UTF-8") + "&from=" + URLEncoder.encode(from, "UTF-8"))
    }

    fun declineInvite(name: String, from: String) {
        partyGet("/hhfps/party?action=decline&name=" + URLEncoder.encode(name, "UTF-8") + "&from=" + URLEncoder.encode(from, "UTF-8"))
    }

    fun createParty(name: String) {
        partyGet("/hhfps/party?action=create&name=" + URLEncoder.encode(name, "UTF-8"))
    }

    fun joinParty(name: String, code: String) {
        partyGet("/hhfps/party?action=join&name=" + URLEncoder.encode(name, "UTF-8") + "&code=" + URLEncoder.encode(code, "UTF-8"))
    }

    fun leaveParty(name: String) {
        partyGet("/hhfps/party?action=leave&name=" + URLEncoder.encode(name, "UTF-8"))
    }

    fun baseUrl(): String =
        runCatching { HhfpsClientConfig.matchmakerUrl.get() }.getOrDefault("http://localhost:8081").trimEnd('/')

    /**
     * Cheap reachability probe for the matchmaking service.
     *
     * The match button used to tear the local hall down first and only then try to reach the
     * matchmaker, so an unavailable service dropped the player into the flat 2D menu until the
     * watchdog rebuilt the hall. Probe first, keep the hall otherwise.
     */
    fun preflight(onResult: (Boolean) -> Unit) {
        val req = HttpRequest.newBuilder(URI.create(baseUrl() + "/hhfps/health"))
            .timeout(Duration.ofMillis(1500))
            .GET()
            .build()
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .whenComplete { resp, err ->
                val ok = err == null && resp != null && resp.statusCode() == 200
                if (!ok) LOGGER.warn("matchmaker preflight failed: {}", err?.message ?: "status=${resp?.statusCode()}")
                net.minecraft.client.Minecraft.getInstance().execute { runCatching { onResult(ok) } }
            }
    }

    fun join(name: String, preferredMap: String) {
        queueIntent = true
        message = "正在连接匹配服务…"
        post("/hhfps/queue", gson.toJson(mapOf("name" to name, "preferredMap" to preferredMap)))
    }

    fun leave(name: String) {
        post("/hhfps/queue/leave", gson.toJson(mapOf("name" to name)))
        resetLocal()
    }

    fun poll(name: String) {
        if (busy) return
        busy = true
        val uri = URI.create(baseUrl() + "/hhfps/status?name=" + URLEncoder.encode(name, "UTF-8"))
        val req = HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(2500)).GET().build()
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenAccept { resp -> applyStatus(resp.body()) }
            .exceptionally {
                busy = false
                null
            }
            .thenRun { busy = false }
    }

    fun resetLocal() {
        phase = Phase.IDLE
        queueIntent = false
        message = ""
        queueSize = 0
        map = ""
    }

    /** Ordered map pool entries from the server status. */
    fun mapEntries(): List<Pair<String, String>> =
        (maps.ifBlank { "" }).split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }

    private fun partyGet(path: String) {
        val req = HttpRequest.newBuilder(URI.create(baseUrl() + path))
            .timeout(Duration.ofMillis(2500))
            .GET()
            .build()
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenAccept { resp ->
                runCatching {
                    val json = JsonParser.parseString(resp.body()).asJsonObject
                    partyCode = json.get("code")?.asString ?: ""
                    partySize = json.get("size")?.asInt ?: 0
                    json.get("online")?.asString?.let { online = it }
                    json.get("invites")?.asString?.let { invites = it }
                    val err = json.get("error")?.asString
                    if (!err.isNullOrBlank()) message = "组队失败：$err"
                    else if (partyCode.isNotBlank()) message = "队伍 $partyCode（$partySize 人）"
                    LOGGER.info("party status: code={} size={} err={}", partyCode, partySize, err)
                }
            }
            .exceptionally {
                message = "组队服务不可用（服务器未启动）"
                null
            }
    }

    private fun post(path: String, body: String) {
        if (busy) return
        busy = true
        val req = HttpRequest.newBuilder(URI.create(baseUrl() + path))
            .timeout(Duration.ofMillis(2500))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenAccept { resp -> applyStatus(resp.body()) }
            .exceptionally {
                LOGGER.warn("matchmaker request failed: {}", it.message)
                phase = Phase.IDLE
                message = "匹配服务不可用（服务器未启动或端口不通）"
                com.hhfps.client.ClientState.lastNotice = message
                // the hall was already torn down for this attempt; rebuild it right away
                net.minecraft.client.Minecraft.getInstance().execute {
                    runCatching {
                        if (net.minecraft.client.Minecraft.getInstance().connection == null) {
                            com.hhfps.client.lobby.LobbyWorld.resume()
                        }
                    }
                }
                busy = false
                null
            }
            .thenRun { busy = false }
    }

    private fun applyStatus(body: String) {
        runCatching {
            val json = JsonParser.parseString(body).asJsonObject
            phase = when (json.get("phase")?.asString) {
                "ASSIGNED" -> Phase.ASSIGNED
                "QUEUED" -> Phase.QUEUED
                else -> Phase.IDLE
            }
            queueSize = json.get("queueSize")?.asInt ?: 0
            map = json.get("map")?.asString ?: ""
            maps = json.get("maps")?.asString ?: ""
            partyCode = json.get("partyCode")?.asString ?: ""
            partySize = json.get("partySize")?.asInt ?: 0
            online = json.get("online")?.asString ?: ""
            invites = json.get("invites")?.asString ?: ""
            message = json.get("message")?.asString ?: ""
            LOGGER.info("matchmaker status: {} queue={} map={}", phase, queueSize, map)
        }.onFailure { LOGGER.warn("matchmaker bad response: {}", body.take(160)) }
    }
}
