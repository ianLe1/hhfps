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
    private val kills: MutableMap<UUID, Int> = mutableMapOf()
    private val deaths: MutableMap<UUID, Int> = mutableMapOf()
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
        lockHunger(player)
        player.teleportTo(lvl, sp.x + 0.5, sp.y.toDouble(), sp.z + 0.5, 0f, 0f)
        // hand out the player's own loadout right after the inventory wipe
        com.hhfps.common.loadout.LoadoutService.giveLoadout(player)
    }

    /**
     * Place a respawning player on an enemy-invisible spot near teammates (P3 smart respawn),
     * then hand the loadout out again (death dropped the inventory).
     */
    fun respawnPlayer(player: ServerPlayer) {
        val lvl = level ?: return
        val res = SmartRespawner.pick(this, player)
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        player.setHealth(player.maxHealth)
        lockHunger(player)
        player.teleportTo(lvl, res.pos.x, res.pos.y, res.pos.z, player.yRot, player.xRot)
        com.hhfps.common.loadout.LoadoutService.giveLoadout(player)
        com.hhfps.HhfpsMod.LOGGER.info(
            "smart respawn {}: pos=({}, {}, {}) fallback={} candidates={} safe={}",
            player.gameProfile.name, "%.1f".format(res.pos.x), "%.1f".format(res.pos.y), "%.1f".format(res.pos.z),
            res.usedFallback, res.candidates, res.safe,
        )
    }

    /**
     * Keep the hunger bar pinned just below full: no natural regeneration (needs 18+), sprinting
     * still allowed (needs 7+). God apples and the supply pack are the only ways back to full health.
     */
    private fun lockHunger(player: ServerPlayer) {
        // 17 < 18 turns natural regeneration off; 17 > 6 keeps sprinting available. Exhaustion is
        // irrelevant because the level is re-pinned every second and can never climb back to 18.
        val food = player.foodData
        if (food.foodLevel != com.hhfps.core.MATCH_FOOD_LEVEL) food.foodLevel = com.hhfps.core.MATCH_FOOD_LEVEL
    }

    /** Called from the tick loop. Returns false once the instance is fully dead. */
    fun tick(): Boolean {
        when (state) {
            MatchState.LIVE -> {
                elapsedTicks++
                if (elapsedTicks % 20 == 0) {
                    sendHud()
                    val server = level?.server
                    if (server != null) {
                        for (uuid in allPlayers) {
                            server.playerList.getPlayer(uuid)?.let {
                                com.hhfps.common.loadout.LoadoutService.topUpVirtualAmmo(it)
                                com.hhfps.common.loadout.LoadoutService.syncFromInventory(it)
                                // 装备 upkeep 由 HhfpsMod 的全局 1 秒钩子统一驱动，这里不再重复调用
                                lockHunger(it)
                            }
                        }
                    }
                }
                if (System.getenv("HHFPS_FAKE_KILL") == "1" && elapsedTicks % 400 == 200) devFakeDeath()
                // dev only: exercise the kill-feed pipeline without a second player
                if (System.getenv("HHFPS_FAKE_FEED") == "1" && elapsedTicks % 100 == 0) {
                    sendKillFeed("Bot-${(elapsedTicks / 100) % 3 + 1}", "Bot-${(elapsedTicks / 100 + 1) % 3 + 1}")
                }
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
            // progression: record this match for everyone before teleporting out
            for (uuid in allPlayers) {
                val p = server.playerList.getPlayer(uuid) ?: continue
                val won = winnerIdx != null && teamOf(uuid)?.index == winnerIdx
                com.hhfps.common.progress.ProgressionStore.recordMatch(
                    p.gameProfile.name, kills[uuid] ?: 0, deaths[uuid] ?: 0, won,
                )
                com.hhfps.common.progress.ProgressionStore.sendRanking(p)
            }
            val ow = server.overworld()
            val spawn = ow.sharedSpawnPos
            for (uuid in allPlayers) {
                server.playerList.getPlayer(uuid)?.let { p ->
                    p.teleportTo(ow, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, 0f, 0f)
                    p.sendSystemMessage(Component.literal("对局结束：${metadata.displayName}"))
                }
            }
        }
        sendHudClear()
        state = MatchState.DEAD
    }

    /** Public helper used by the bot filler to refresh the scoreboard after it adds players. */
    fun requestHud() = sendHud()

    fun onKill(killer: ServerPlayer?, victim: ServerPlayer) {
        val victimTeam = teamOf(victim) ?: return
        val killerTeam = killer?.let { teamOf(it) }
        deaths[victim.uuid] = (deaths[victim.uuid] ?: 0) + 1
        if (killer != null && killer.uuid != victim.uuid) {
            kills[killer.uuid] = (kills[killer.uuid] ?: 0) + 1
            com.hhfps.common.equipment.SpecialEquipmentService.onKill(killer)
        }
        if (killer != null) sendKillFeed(killer.gameProfile.name, victim.gameProfile.name)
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
        sendHud()
    }

    /** Dev only: kill a participant and force a respawn 3s later, to exercise smart respawn. */
    private fun devFakeDeath() {
        val server = level?.server ?: return
        val victim = allPlayers.mapNotNull { server.playerList.getPlayer(it) }.firstOrNull { it.isAlive } ?: return
        com.hhfps.HhfpsMod.LOGGER.info("dev fake death: {}", victim.gameProfile.name)
        victim.setHealth(0.5f)
        victim.hurt(level!!.damageSources().genericKill(), 10f)
        Thread {
            Thread.sleep(3000)
            server.execute { runCatching { victim.respawn() } }
        }.apply { isDaemon = true }.start()
    }

    /** Tell one player which map/mode/team they landed in (drives the client banner). */
    fun sendAssigned(player: ServerPlayer) {
        val team = teamOf(player)?.index ?: 0
        val payload = com.hhfps.net.HhfpsPackets.MatchAssignedPayload(
            mapName = metadata.displayName,
            mode = "团队死斗 TDM",
            teamIndex = team,
            teams = teams.size,
            teamSize = rules.teamSize,
        )
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload)
    }

    /** Authoritative scoreboard snapshot, one packet per participant (own-team highlight + own K/D). */
    private fun sendHud() {
        val server = level?.server ?: return
        val scores = teams.map { it.score }.toIntArray()
        val timeLeft = (rules.timeLimitSeconds - elapsedTicks / 20).coerceAtLeast(0)
        val alive = allPlayers.count { uuid -> server.playerList.getPlayer(uuid)?.isAlive == true }
        for (uuid in allPlayers) {
            val p = server.playerList.getPlayer(uuid) ?: continue
            val team = teamOf(uuid)
            val payload = com.hhfps.net.HhfpsPackets.MatchHudPayload(
                running = state == MatchState.LIVE || state == MatchState.ENDING,
                timeLeftSeconds = timeLeft,
                scoreLimit = rules.scoreLimitPerTeam,
                scores = scores,
                myTeam = team?.index ?: -1,
                myKills = kills[uuid] ?: 0,
                myDeaths = deaths[uuid] ?: 0,
                alivePlayers = alive,
            )
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, payload)
        }
    }

    private fun sendKillFeed(killer: String, victim: String) {
        val server = level?.server ?: return
        val payload = com.hhfps.net.HhfpsPackets.KillFeedPayload(killer, victim)
        for (uuid in allPlayers) {
            val p = server.playerList.getPlayer(uuid) ?: continue
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, payload)
        }
    }

    /** Tell every participant (and the given player) to drop the HUD. */
    fun sendHudClear() {
        val server = level?.server ?: return
        for (uuid in allPlayers) {
            val p = server.playerList.getPlayer(uuid) ?: continue
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, com.hhfps.net.HhfpsPackets.MatchHudPayload.idle())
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
