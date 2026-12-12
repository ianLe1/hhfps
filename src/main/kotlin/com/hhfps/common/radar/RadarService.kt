package com.hhfps.common.radar

import com.hhfps.common.match.MatchInstance
import com.hhfps.common.match.MatchManager
import com.hhfps.core.RadarRules
import com.hhfps.core.Vec
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs

/**
 * Authoritative radar/visibility service (P3).
 *
 * Each second, for every match, it decides which enemies may be shown to each player:
 * seen by me (FOV + LOS) / seen by a teammate / heard recently (gunshot). The result is pushed as a
 * compact marker list; the client only renders it and cannot ask for more.
 */
object RadarService {
    private const val EYE = 1.62
    /** shooter uuid -> game time of the last bullet they fired */
    private val lastNoise = HashMap<UUID, Long>()

    /** player uuid -> game time of the last movement sound (footsteps), only used by 超感耳机 */
    private val lastSound = HashMap<UUID, Long>()

    fun onBulletSpawned(shooter: ServerPlayer?) {
        if (shooter == null) return
        lastNoise[shooter.uuid] = shooter.level().gameTime
    }

    fun onBulletEntityType(typeId: String): Boolean = typeId.contains("bullet")

    /** Movement noise bookkeeping: a sprinting / walking player is audible to a headset wearer. */
    private fun trackMovementNoise(players: List<ServerPlayer>) {
        val now = players.firstOrNull()?.level()?.gameTime ?: return
        for (player in players) {
            if (!player.isAlive) continue
            val moving = player.isSprinting || player.getDeltaMovement().horizontalDistanceSqr() > 0.0025
            if (moving) lastSound[player.uuid] = now
        }
    }

    fun tick() {
        for (instance in MatchManager.instances()) {
            if (instance.state != com.hhfps.common.match.MatchState.LIVE) continue
            val level = instance.level ?: continue
            val server = level.server ?: continue
            val players = instance.allPlayers.mapNotNull { server.playerList.getPlayer(it) }
            if (players.size < 2) continue
            trackMovementNoise(players)
            for (observer in players) {
                val myTeam = instance.teamOf(observer) ?: continue
                // 超感耳机: longer sound memory and a real listening radius (walls do not matter)
                val gear = com.hhfps.common.equipment.SpecialEquipmentService.equipped(observer)
                val gunshotWindow = com.hhfps.core.RadarRules.SOUND_MEMORY_SECONDS
                val soundWindow = com.hhfps.core.EquipmentRules.soundMemorySeconds(gear)
                val listenRadius = com.hhfps.core.EquipmentRules.revealDistance(gear)
                val myEye = observer.position().add(0.0, EYE, 0.0)
                val look = observer.lookAngle
                val entries = StringBuilder()
                for (target in players) {
                    if (target.uuid == observer.uuid) continue
                    val targetTeam = instance.teamOf(target) ?: continue
                    if (targetTeam === myTeam || !target.isAlive) continue
                    val targetEye = target.position().add(0.0, EYE, 0.0)
                    val seenBySelf = canSee(level, myEye, look, targetEye)
                    var seenByAlly = false
                    if (!seenBySelf) {
                        seenByAlly = players.any { ally ->
                            ally.uuid != observer.uuid && ally.uuid != target.uuid &&
                                instance.teamOf(ally) === myTeam && ally.isAlive &&
                                canSee(level, ally.position().add(0.0, EYE, 0.0), ally.lookAngle, targetEye)
                        }
                    }
                    val gunAge = lastNoise[target.uuid]?.let { ((level.gameTime - it) / 20).toInt() } ?: Int.MAX_VALUE
                    val stepAge = lastSound[target.uuid]?.let { ((level.gameTime - it) / 20).toInt() } ?: Int.MAX_VALUE
                    val gunshotHeard = gunAge in 0..gunshotWindow
                    val distance = target.position().distanceTo(observer.position())
                    // the headset hears footsteps too, and only within its listening radius
                    val stepHeard = com.hhfps.core.EquipmentRules.hypersenseReveals(gear, stepAge, distance) &&
                        stepAge <= soundWindow
                    val heard = gunshotHeard || stepHeard
                    if (!RadarRules.isVisible(seenBySelf, seenByAlly, heard)) continue
                    val kind = if (seenBySelf || seenByAlly) "seen" else "heard"
                    entries.append(target.x).append('|').append(target.y).append('|').append(target.z)
                        .append('|').append(kind).append('\n')
                }
                val payloadText = entries.toString().trimEnd('\n')
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                    observer,
                    com.hhfps.net.HhfpsPackets.RadarPayload(payloadText),
                )
            }
        }
    }

    private fun canSee(level: net.minecraft.server.level.ServerLevel, eye: Vec3, look: Vec3, targetEye: Vec3): Boolean {
        val ctx = ClipContext(
            eye, targetEye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
            null as net.minecraft.world.entity.Entity?,
        )
        val hit: HitResult = (level as net.minecraft.world.level.BlockGetter).clip(ctx)
        val clear = hit.type == HitResult.Type.MISS
        return RadarRules.canSee(
            RadarRules.Observation(
                observerEye = Vec(eye.x, eye.y, eye.z),
                observerLook = Vec(look.x, look.y, look.z),
                targetEye = Vec(targetEye.x, targetEye.y, targetEye.z),
                lineOfSightClear = clear,
            ),
        )
    }
}
