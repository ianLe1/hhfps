package com.hhfps.common.match

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.event.level.ExplosionEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent

/** Game-bus wiring for match lifecycle, scoring, protection and rejoin. */
object MatchEvents {

    fun onServerStarting(event: ServerStartingEvent) {
        MatchManager.attach(event.server)
        com.hhfps.common.progress.ProgressionStore.attach(event.server)
        MatchSelfTest.init()
        // dev visibility: what the loadout catalog will offer per slot
        runCatching {
            val catalog = com.hhfps.common.loadout.LoadoutService.buildCatalog()
            val counts = catalog.split('\n').filter { it.contains('|') }.groupingBy { it.substringBefore('|') }.eachCount()
            com.hhfps.HhfpsMod.LOGGER.info(
                "loadout catalog: primary={} secondary={} tactical={} special={} total={}",
                counts["primary"] ?: 0, counts["secondary"] ?: 0, counts["tactical"] ?: 0,
                counts["special"] ?: 0, counts.values.sum(),
            )
        }.onFailure { com.hhfps.HhfpsMod.LOGGER.warn("catalog build failed: {}", it.message) }
    }

    fun onServerStopping(event: ServerStoppingEvent) {
        com.hhfps.common.progress.ProgressionStore.detach()
        MatchManager.detach()
    }

    fun onServerTick(event: ServerTickEvent.Post) {
        MatchManager.onTick(event.server)
        com.hhfps.common.lobby.LobbyService.tick(event.server)
        MatchSelfTest.onTick(event.server)
        // radar markers once a second (server authoritative visibility)
        if (event.server.tickCount % 20 == 0) {
            com.hhfps.common.radar.RadarService.tick()
            com.hhfps.common.equipment.SpecialEquipmentService.tickFlares()
            com.hhfps.common.equipment.SpecialEquipmentService.tickDowned()
        }
        // practice range upkeep (ammo/health/fall recovery) for players inside hhfps:range
        for (player in event.server.playerList.players) {
            if (com.hhfps.common.range.RangeService.isInRange(player)) {
                com.hhfps.common.range.RangeService.tick(player)
            }
        }
    }

    fun onDeath(event: LivingDeathEvent) {
        val victim = event.entity as? ServerPlayer ?: return
        com.hhfps.common.equipment.SpecialEquipmentService.onDeath(victim)
        val instance = MatchManager.instanceOf(victim) ?: return
        if (instance.state != MatchState.LIVE) return
        instance.onKill(event.source.entity as? ServerPlayer, victim)
    }

    fun onRespawn(event: PlayerEvent.PlayerRespawnEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val instance = MatchManager.instanceOf(player) ?: return
        if (instance.state == MatchState.LIVE || instance.state == MatchState.PREPARING || instance.state == MatchState.ENDING) {
            instance.respawnPlayer(player)
        }
    }

    fun onBreak(event: BlockEvent.BreakEvent) {
        val level = event.level as? ServerLevel ?: return
        if (com.hhfps.common.lobby.LobbyService.isLobbyLevel(level)) {
            event.isCanceled = true
            return
        }
        if (!MatchManager.isMatchLevel(level)) return
        event.isCanceled = true
        (event.player as? ServerPlayer)?.sendSystemMessage(Component.literal("对局中禁止破坏方块（P1 暂定规则）"))
    }

    fun onPlace(event: BlockEvent.EntityPlaceEvent) {
        val level = event.level as? ServerLevel ?: return
        if (com.hhfps.common.lobby.LobbyService.isLobbyLevel(level)) {
            event.isCanceled = true
            return
        }
        if (!MatchManager.isMatchLevel(level)) return
        event.isCanceled = true
    }

    fun onExplode(event: ExplosionEvent.Detonate) {
        val level = event.level
        if (level is ServerLevel && MatchManager.isMatchLevel(level)) {
            // P1a: protect terrain; the destruction-mod bridge (decision 2.2.4) refines this later.
            event.affectedBlocks.clear()
        }
    }

    fun onLogin(event: PlayerEvent.PlayerLoggedInEvent) {
        val player = event.entity as? ServerPlayer ?: return
        MatchManager.sendSyncProbe(player)
        val srv = player.level().getServer()
        if (srv != null && MatchmakerService.onPlayerLogin(srv, player.gameProfile.name)) {
            return
        }
        com.hhfps.common.progress.ProgressionStore.sendRanking(player)
        MatchManager.sendQueueStatus(player, open = true)
        if (System.getProperty("hhfps.devtools.menuprobe") == "true") {
            MatchManager.scheduleMenuProbe(player)
        }
    }

    fun onLogout(event: PlayerEvent.PlayerLoggedOutEvent) {
        (event.entity as? ServerPlayer)?.let {
            MatchManager.onLogout(it)
            com.hhfps.common.range.RangeService.onLogout(it)
            com.hhfps.common.loadout.LoadoutService.forgetSession(it)
            com.hhfps.common.equipment.SpecialEquipmentService.forget(it)
            com.hhfps.common.loadout.LoadoutStore.forget(it.uuid)
            MatchmakerService.onPlayerLeave(it.gameProfile.name)
        }
    }
}
