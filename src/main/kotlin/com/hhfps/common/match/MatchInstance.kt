package com.hhfps.common.match

import com.hhfps.common.map.DemoArena
import com.hhfps.common.map.MatchWorldPlacer
import com.hhfps.common.map.MapMetadata
import com.hhfps.core.MatchRules
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import java.util.UUID

/**
 * One running TDM match. Owns its teams, scores, arena lifecycle and participant bookkeeping.
 * State machine: CREATED -> PREPARING -> LIVE -> ENDING -> DEAD (abort path: ABORTED).
 */
class MatchInstance(
    val metadata: MapMetadata,
    val dimension: ResourceKey<Level>,
    val rules: MatchRules,
) {
    var state: MatchState = MatchState.CREATED
        private set

    var level: ServerLevel? = null
        private set

    val teams: List<MatchTeam> = List(rules.teams) { MatchTeam(it) }
    var elapsedTicks: Int = 0
        private set

    private val playerTeams: MutableMap<UUID, MatchTeam> = mutableMapOf()
    private var appliedPieces: List<MatchWorldPlacer.PlacedPiece> = emptyList()

    val allPlayers: List<UUID> get() = playerTeams.keys.toList()

    fun teamOf(uuid: UUID): MatchTeam? = playerTeams[uuid]
    fun teamOf(player: ServerPlayer): MatchTeam? = teamOf(player.uuid)

    fun addPlayer(player: ServerPlayer, teamIndex: Int) {
        if (playerTeams.containsKey(player.uuid)) return
        val team = teams[teamIndex.mod(teams.size)]
        team.players += player.uuid
        playerTeams[player.uuid] = team
    }

    fun removePlayer(uuid: UUID) {
        playerTeams.remove(uuid)?.players?.remove(uuid)
    }

    /** Place the arena and put everybody on their team pad. Called by the manager. */
    fun begin(serverLevel: ServerLevel) {
        level = serverLevel
        state = MatchState.PREPARING
        appliedPieces = MatchWorldPlacer.place(serverLevel, metadata)
        val server = serverLevel.server
        for (uuid in allPlayers) {
            server.playerList.getPlayer(uuid)?.let { teleportToTeamSpawn(it) }
        }
        state = MatchState.LIVE
        broadcast(Component.literal("对局开始：${metadata.displayName}"))
    }

    fun teleportToTeamSpawn(player: ServerPlayer) {
        val lvl = level ?: return
        val team = teamOf(player) ?: return
        val sp = metadata.spawnFor(team.index)
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        player.setHealth(player.maxHealth)
        player.teleportTo(lvl, sp.x + 0.5, sp.y.toDouble(), sp.z + 0.5, 0f, 0f)
    }

    /** Called from the tick loop. Returns false once the instance is fully dead. */
    fun tick(): Boolean {
        when (state) {
            MatchState.LIVE -> {
                elapsedTicks++
                val scores = teams.map { it.score }.toIntArray()
                if (rules.isOver(scores, elapsedTicks / 20)) {
                    state = MatchState.ENDING
                }
            }
            MatchState.ENDING -> finishNow()
            else -> Unit
        }
        return state != MatchState.DEAD && state != MatchState.ABORTED
    }

    fun forceEnd() {
        if (state == MatchState.LIVE || state == MatchState.PREPARING) state = MatchState.ENDING
    }

    private fun finishNow() {
        val scores = teams.map { it.score }.toIntArray()
        val timeUp = elapsedTicks / 20 >= rules.timeLimitSeconds
        val winnerIdx = rules.winner(scores) ?: run {
            val t = if (timeUp) rules.timeoutWinner(scores) else -1
            if (t >= 0) t else null
        }
        val text = if (winnerIdx != null) "对局结束，获胜：队伍 ${winnerIdx + 1}" else "对局结束（平局）"
        broadcast(Component.literal(text))

        level?.let { lvl ->
            if (metadata.builtin) {
                DemoArena.clear(lvl)
                MatchWorldPlacer.cleanupEntities(lvl)
            } else {
                MatchWorldPlacer.restore(lvl, appliedPieces)
            }
            val server = lvl.server
            val ow = server.overworld()
            val spawn = ow.sharedSpawnPos
            for (uuid in allPlayers) {
                server.playerList.getPlayer(uuid)?.let { p ->
                    p.teleportTo(ow, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, 0f, 0f)
                    p.sendSystemMessage(Component.literal("对局结束：${metadata.displayName}"))
                }
            }
        }
        state = MatchState.DEAD
    }

    fun onKill(killer: ServerPlayer?, victim: ServerPlayer) {
        val victimTeam = teamOf(victim) ?: return
        val killerTeam = killer?.let { teamOf(it) }
        if (killer != null && killerTeam != null && killerTeam !== victimTeam) {
            killerTeam.score++
            broadcast(
                Component.literal(
                    "${killer.gameProfile.name} 击杀 ${victim.gameProfile.name}（队伍 ${killerTeam.index + 1} +1）",
                ),
            )
        } else {
            victimTeam.score = (victimTeam.score - 1).coerceAtLeast(0)
            broadcast(Component.literal("${victim.gameProfile.name} 阵亡"))
        }
    }

    fun inBounds(x: Double, y: Double, z: Double): Boolean = metadata.boundsContains(x, y, z, margin = 8)

    private fun broadcast(msg: Component) {
        val server = level?.server ?: return
        for (uuid in allPlayers) {
            server.playerList.getPlayer(uuid)?.sendSystemMessage(msg)
        }
    }
}
