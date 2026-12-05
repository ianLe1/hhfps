package com.hhpps.common.map

import net.minecraft.core.BlockPos
import net.minecraft.core.Vec3i
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks

/**
 * Builtin demonstration arena used when no map metadata exists yet (fresh dev server).
 * A void world (all match dimensions are void superflat) with a stone platform, barrier
 * ring and 5 team pads. `clear()` restores the void; `build()` is idempotent.
 */
object DemoArena {
    const val MAP_ID = "hhpps:demo"

    private const val CX = 0
    private const val CY = 100
    private const val CZ = 0
    private const val HALF = 24 // platform is 48x48

    fun metadata(): MapMetadata = MapMetadata(
        id = MAP_ID,
        displayName = "Demonstration Arena",
        priority = 0,
        boundsMin = Vec3i(CX - HALF, CY - 12, CZ - HALF),
        boundsMax = Vec3i(CX + HALF, CY + 40, CZ + HALF),
        teamSpawns = listOf(
            Vec3i(4, CY + 2, 4),
            Vec3i(44, CY + 2, 4),
            Vec3i(4, CY + 2, 44),
            Vec3i(44, CY + 2, 44),
            Vec3i(24, CY + 2, 24),
        ),
        builtin = true,
    )

    fun build(level: ServerLevel) {
        clear(level)
        val y = CY
        val air = Blocks.AIR.defaultBlockState()
        for (x in CX - HALF until CX + HALF) {
            for (z in CZ - HALF until CZ + HALF) {
                level.setBlock(BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 3)
                for (dy in 1..3) level.setBlock(BlockPos(x, y + dy, z), air, 3)
            }
        }
        // Barrier ring
        for (t in -HALF until HALF) {
            for (pos in listOf(
                BlockPos(CX - HALF, y + 1, CZ + t), BlockPos(CX + HALF - 1, y + 1, CZ + t),
                BlockPos(CX + t, y + 1, CZ - HALF), BlockPos(CX + t, y + 1, CZ + HALF - 1),
            )) {
                level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), 3)
            }
        }
        // Team pads
        val colors = listOf(
            Blocks.RED_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.GREEN_CONCRETE,
            Blocks.YELLOW_CONCRETE, Blocks.PURPLE_CONCRETE,
        )
        metadata().teamSpawns.forEachIndexed { i, sp ->
            for (dx in -1..1) for (dz in -1..1) {
                level.setBlock(BlockPos(sp.x + dx, y, sp.z + dz), colors[i % colors.size].defaultBlockState(), 3)
            }
        }
    }

    fun clear(level: ServerLevel) {
        val y = CY
        val air = Blocks.AIR.defaultBlockState()
        for (x in CX - HALF until CX + HALF) {
            for (z in CZ - HALF until CZ + HALF) {
                for (dy in -2..4) level.setBlock(BlockPos(x, y + dy, z), air, 3)
            }
        }
    }
}
