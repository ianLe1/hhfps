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

    fun onBulletSpawned(shooter: ServerPlayer?) {
        if (shooter == null) return
        lastNoise[shooter.uuid] = shooter.level().gameTime
    }

    fun onBulletEntityType(typeId: String): Boolean = typeId.contains("bullet")

    fun tick() {
        for (instance in MatchManager.instances()) {
            if (instance.state != com.hhfps.common.match.MatchState.LIVE) continue
            val level = instance.level ?: continue
            val server = level.server ?: continue
            val players = instance.allPlayers.mapNotNull { server.playerList.getPlayer(it) }
            if (players.size < 2) continue
            for (observer in players) {
                val myTeam = instance.teamOf(observer) ?: continue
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
                    val noiseAge = lastNoise[target.uuid]?.let { (level.gameTime - it) / 20 } ?: Int.MAX_VALUE
                    val heard = RadarRules.shouldRememberSound(if (noiseAge == Int.MAX_VALUE) 99999 else noiseAge.toInt())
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
