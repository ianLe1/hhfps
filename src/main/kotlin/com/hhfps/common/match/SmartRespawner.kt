package com.hhfps.common.match

import com.hhfps.core.RespawnScorer
import com.hhfps.core.Vec
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot
import kotlin.random.Random

/**
 * "Intelligent" respawn (decision 2.3.1/2.3.2): sample candidate spawn points around the team pad,
 * hard-filter the ones an enemy can see (raycast), then rank the rest by
 * `0.4 * nearestEnemy + 0.6 * nearestAlly` (lower is better) using the unit-tested
 * [RespawnScorer]. Falls back to the team pad when nothing usable exists.
 */
object SmartRespawner {
    private const val CANDIDATES = 28
    private const val SAMPLE_RADIUS = 34
    private const val EYE_HEIGHT = 1.62

    data class Result(val pos: Vec3, val usedFallback: Boolean, val candidates: Int, val safe: Int)

    fun pick(instance: MatchInstance, player: ServerPlayer): Result {
        val level = instance.level ?: return Result(instance.metadata.spawnFor(instance.teamOf(player)?.index ?: 0).let {
            Vec3(it.x + 0.5, it.y.toDouble(), it.z + 0.5)
        }, usedFallback = true, candidates = 0, safe = 0)

        val team = instance.teamOf(player)
        val pad = instance.metadata.spawnFor(team?.index ?: 0)
        val fallback = Vec3(pad.x + 0.5, pad.y.toDouble(), pad.z + 0.5)

        val enemies = instance.allPlayers.mapNotNull { uuid ->
            if (uuid == player.uuid) null else level.server?.playerList?.getPlayer(uuid)
        }.filter { it.isAlive && instance.teamOf(it) !== team }
        val allies = instance.allPlayers.mapNotNull { uuid ->
            if (uuid == player.uuid) null else level.server?.playerList?.getPlayer(uuid)
        }.filter { it.isAlive && instance.teamOf(it) === team }

        val rng = Random(System.nanoTime())
        val raw = mutableListOf<Pair<Vec, Secure>>()
        var examined = 0
        repeat(CANDIDATES) {
            // sample, then pull the point back into the arena instead of dropping it
            var x = pad.x + rng.nextInt(-SAMPLE_RADIUS, SAMPLE_RADIUS + 1)
            var z = pad.z + rng.nextInt(-SAMPLE_RADIUS, SAMPLE_RADIUS + 1)
            var tries = 0
            while (!instance.inBounds(x.toDouble(), pad.y.toDouble(), z.toDouble()) && tries++ < 10) {
                x = pad.x + rng.nextInt(-SAMPLE_RADIUS / 2, SAMPLE_RADIUS / 2 + 1)
                z = pad.z + rng.nextInt(-SAMPLE_RADIUS / 2, SAMPLE_RADIUS / 2 + 1)
            }
            if (!instance.inBounds(x.toDouble(), pad.y.toDouble(), z.toDouble())) return@repeat
            val ground = findGround(level, x, z, pad.y) ?: return@repeat
            examined++
            val feet = Vec3(ground.x + 0.5, ground.y.toDouble(), ground.z + 0.5)
            val minEnemy = enemies.minOfOrNull { horizontal(it.position(), feet) } ?: Double.POSITIVE_INFINITY
            val minAlly = allies.minOfOrNull { horizontal(it.position(), feet) } ?: Double.POSITIVE_INFINITY
            var safe = true
            for (enemy in enemies) {
                val eye = enemy.position().add(0.0, EYE_HEIGHT, 0.0)
                if (hasLineOfSight(level, eye, feet.add(0.0, 1.2, 0.0))) {
                    safe = false
                    break
                }
            }
            raw += Vec(feet.x, feet.y, feet.z) to Secure(minEnemy, minAlly, safe)
        }

        val scored = raw.mapIndexed { i, (v, s) -> RespawnScorer.Candidate(i, v, s.safe, s.minEnemy, s.minAlly) }
        val selection = RespawnScorer.select(scored, fallback = Vec(fallback.x, fallback.y, fallback.z))
        val safeCount = scored.count { it.safe }
        return if (selection.usedFallback) {
            Result(fallback, usedFallback = true, candidates = examined, safe = safeCount)
        } else {
            Result(Vec3(selection.pos.x, selection.pos.y, selection.pos.z), usedFallback = false, candidates = examined, safe = safeCount)
        }
    }

    private data class Secure(val minEnemy: Double, val minAlly: Double, val safe: Boolean)

    private fun horizontal(a: Vec3, b: Vec3): Double = hypot(a.x - b.x, a.z - b.z)

    private fun hasLineOfSight(level: ServerLevel, from: Vec3, to: Vec3): Boolean {
        val ctx = ClipContext(
            from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
            null as net.minecraft.world.entity.Entity?,
        )
        val hit: HitResult = (level as net.minecraft.world.level.BlockGetter).clip(ctx)
        return hit.type == HitResult.Type.MISS
    }

    /** First standing position (2 free blocks above a solid one) at this column, null when unusable. */
    private fun findGround(level: ServerLevel, x: Int, z: Int, referenceY: Int): BlockPos? {
        if (!level.hasChunk(x shr 4, z shr 4)) return null
        val heightmapTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
        // prefer the heightmap, but also look a few blocks around the team pad (arena floors are flat)
        val start = maxOf(heightmapTop, referenceY + 4)
        val end = minOf(heightmapTop - 8, referenceY - 8).coerceAtLeast(level.minBuildHeight + 2)
        for (y in start downTo end) {
            val below = BlockPos(x, y - 1, z)
            val here = BlockPos(x, y, z)
            val above = BlockPos(x, y + 1, z)
            val belowState = level.getBlockState(below)
            if (!belowState.isSolid) continue
            if (isHazard(belowState)) return null
            if (!isFree(level.getBlockState(here)) || !isFree(level.getBlockState(above))) continue
            return here
        }
        return null
    }

    private fun isFree(state: BlockState): Boolean =
        state.isAir || state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty

    private fun isHazard(state: BlockState): Boolean {
        val id = state.block.builtInRegistryHolder().key().location().path
        return id.contains("lava") || id.contains("magma") || id.contains("cactus") || id.contains("fire")
    }
}
