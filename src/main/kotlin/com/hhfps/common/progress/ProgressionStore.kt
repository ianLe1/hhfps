package com.hhfps.common.progress

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hhfps.HhfpsMod
import com.hhfps.core.RankMath
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.io.File

/**
 * Player progression (P4, first slice): kills / deaths / matches / wins and the points + rank derived
 * from them. Stored as JSON in `config/hhfps/progression.json`; P4 later swaps this for SQLite.
 */
object ProgressionStore {
    data class Stats(
        var kills: Int = 0,
        var deaths: Int = 0,
        var matches: Int = 0,
        var wins: Int = 0,
        var points: Long = 0L,
    ) {
        fun rankText(): String {
            val d = RankMath.display(points)
            val hex = if (d.hexagram > 0) " ✦${d.hexagram}" else ""
            val tri = if (d.triangle > 0) " △${d.triangle % RankMath.TRIANGLES_PER_HEXAGRAM}" else ""
            return "级 ${d.rank % RankMath.RANKS_PER_TRIANGLE}$tri$hex"
        }
    }

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val stats = LinkedHashMap<String, Stats>()
    private var loaded = false
    private var server: MinecraftServer? = null

    fun attach(server: MinecraftServer) {
        this.server = server
        stats.clear()
        loaded = false
        load()
    }

    fun detach() {
        save()
        server = null
    }

    private fun file(): File? {
        val dir = server?.serverDirectory ?: return null
        return File(dir.toFile(), "config/hhfps/progression.json")
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file() ?: return@runCatching
            if (!f.isFile) return@runCatching
            val root = JsonParser.parseString(f.readText(Charsets.UTF_8)).asJsonObject
            root.getAsJsonObject("players")?.entrySet()?.forEach { (name, value) ->
                val o = value.asJsonObject
                stats[name] = Stats(
                    kills = o.get("kills")?.asInt ?: 0,
                    deaths = o.get("deaths")?.asInt ?: 0,
                    matches = o.get("matches")?.asInt ?: 0,
                    wins = o.get("wins")?.asInt ?: 0,
                    points = o.get("points")?.asLong ?: 0L,
                )
            }
            HhfpsMod.LOGGER.info("progression loaded: {} player(s)", stats.size)
        }.onFailure { HhfpsMod.LOGGER.warn("progression load failed: {}", it.message) }
    }

    fun save() {
        runCatching {
            val f = file() ?: return@runCatching
            val root = JsonObject()
            val players = JsonObject()
            stats.forEach { (name, s) ->
                val o = JsonObject()
                o.addProperty("kills", s.kills)
                o.addProperty("deaths", s.deaths)
                o.addProperty("matches", s.matches)
                o.addProperty("wins", s.wins)
                o.addProperty("points", s.points)
                players.add(name, o)
            }
            root.add("players", players)
            f.parentFile?.mkdirs()
            f.writeText(gson.toJson(root), Charsets.UTF_8)
        }.onFailure { HhfpsMod.LOGGER.warn("progression save failed: {}", it.message) }
    }

    fun statsOf(name: String): Stats {
        load()
        return stats.getOrPut(name.lowercase()) { Stats() }
    }

    /** Record one finished match for a player. Points: kill 10 + match bonus, capped by RankMath. */
    fun recordMatch(name: String, kills: Int, deaths: Int, won: Boolean) {
        val s = statsOf(name)
        s.kills += kills
        s.deaths += deaths
        s.matches += 1
        if (won) s.wins += 1
        val gain = kills.toLong() * RankMath.POINTS_PER_RANK + if (won) 25L else 5L
        s.points = RankMath.add(s.points, gain)
        save()
    }

    /** "name|points|rankText|kills|deaths|matches|wins" lines, highest points first. */
    fun rankingString(limit: Int = 20): String {
        load()
        return stats.entries
            .sortedByDescending { it.value.points }
            .take(limit)
            .joinToString("\n") { (name, s) ->
                "$name|${s.points}|${s.rankText()}|${s.kills}|${s.deaths}|${s.matches}|${s.wins}"
            }
    }

    fun sendRanking(player: ServerPlayer) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
            player,
            com.hhfps.net.HhfpsPackets.ProgressionPayload(rankingString()),
        )
    }
}
