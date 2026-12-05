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
        MatchSelfTest.init()
    }

    fun onServerStopping(event: ServerStoppingEvent) {
        MatchManager.detach()
    }

    fun onServerTick(event: ServerTickEvent.Post) {
        MatchManager.onTick(event.server)
        MatchSelfTest.onTick(event.server)
    }

    fun onDeath(event: LivingDeathEvent) {
        val victim = event.entity as? ServerPlayer ?: return
        val instance = MatchManager.instanceOf(victim) ?: return
        if (instance.state != MatchState.LIVE) return
        instance.onKill(event.source.entity as? ServerPlayer, victim)
    }

    fun onRespawn(event: PlayerEvent.PlayerRespawnEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val instance = MatchManager.instanceOf(player) ?: return
        if (instance.state == MatchState.LIVE || instance.state == MatchState.PREPARING || instance.state == MatchState.ENDING) {
            instance.teleportToTeamSpawn(player)
        }
    }

    fun onBreak(event: BlockEvent.BreakEvent) {
        val level = event.level as? ServerLevel ?: return
        if (!MatchManager.isMatchLevel(level)) return
        event.isCanceled = true
        (event.player as? ServerPlayer)?.sendSystemMessage(Component.literal("对局中禁止破坏方块（P1 暂定规则）"))
    }

    fun onPlace(event: BlockEvent.EntityPlaceEvent) {
        val level = event.level as? ServerLevel ?: return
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
        MatchManager.sendQueueStatus(player, open = true)
        if (System.getProperty("hhfps.devtools.menuprobe") == "true") {
            MatchManager.scheduleMenuProbe(player)
        }
    }

    fun onLogout(event: PlayerEvent.PlayerLoggedOutEvent) {
        (event.entity as? ServerPlayer)?.let { MatchManager.onLogout(it) }
    }
}
