package com.hhfps.common.lobby

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks

/**
 * The preset lobby scene behind the main menu ("预设的背景世界"): an empty flat dimension with one
 * hand-built hangar deck — blackstone deck, orange accents, quartz pylons and a distant skyline of
 * pillars so the 3D parallax is readable. Built once, then never touched again.
 */
object LobbyArena {
    const val DIMENSION = "hhfps:lobby"
    const val CX = 0
    const val CY = 100
    const val CZ = 0

    /** Where the camera stands (on the raised catwalk, looking north across the deck). */
    fun viewPos(): BlockPos = BlockPos(CX, CY + 4, CZ + 16)
    fun viewYaw(): Float = 180f
    fun viewPitch(): Float = 6f

    @Volatile
    private var builtForLevel: ServerLevel? = null

    fun buildIfNeeded(level: ServerLevel) {
        if (builtForLevel === level) return
        builtForLevel = level
        // The saved lobby keeps whatever is in it (players edit the main hall); only a brand-new world
        // needs the preset scene. The deck block is the marker, so no bookkeeping can drift.
        if (level.getBlockState(BlockPos(CX, CY, CZ)).block === Blocks.SMOOTH_STONE) return
        build(level)
    }

    /**
     * The guard is per world, not per JVM: a recreated world must be built again, otherwise the player
     * is placed over nothing and falls into the void.
     */
    fun reset() {
        builtForLevel = null
    }

    fun build(level: ServerLevel) {
        val deck = Blocks.SMOOTH_STONE.defaultBlockState()
        val edge = Blocks.POLISHED_BLACKSTONE.defaultBlockState()
        val wall = Blocks.STONE_BRICKS.defaultBlockState()
        val accent = Blocks.ORANGE_CONCRETE.defaultBlockState()
        val lamp = Blocks.GLOWSTONE.defaultBlockState()
        val quartz = Blocks.QUARTZ_PILLAR.defaultBlockState()
        val air = Blocks.AIR.defaultBlockState()
        val rail = Blocks.IRON_BARS.defaultBlockState()

        fun set(x: Int, y: Int, z: Int, state: net.minecraft.world.level.block.state.BlockState) {
            level.setBlock(BlockPos(CX + x, CY + y, CZ + z), state, 2)
        }

        // ---- deck (49 x 49) ----
        for (x in -24..24) {
            for (z in -24..24) {
                set(x, 0, z, if (kotlin.math.abs(x) == 24 || kotlin.math.abs(z) == 24) edge else deck)
                for (y in 1..12) set(x, y, z, air)
            }
        }
        // orange lane markings running away from the camera
        for (z in -18..18 step 6) {
            for (x in -1..1) set(x, 1, z, accent)
        }

        // ---- back wall (north, z = -20) with lit accents ----
        for (x in -20..20) {
            for (y in 1..6) {
                val state = when {
                    y == 6 -> wall
                    y == 4 && kotlin.math.abs(x) % 8 <= 1 -> accent
                    else -> wall
                }
                set(x, y, -20, state)
            }
            if (x % 5 == 0) set(x, 7, -20, lamp)
        }

        // ---- side pylons framing the shot ----
        for (x in intArrayOf(-22, 22)) {
            for (z in intArrayOf(-18, -6, 6)) {
                for (y in 1..7) set(x, y, z, quartz)
                set(x, 8, z, lamp)
            }
        }

        // ---- catwalk the camera stands on + railing ----
        for (x in -6..6) {
            for (z in 12..18) set(x, 3, z, deck)
        }
        for (x in -6..6) set(x, 4, 12, rail)
        for (x in -6..6) set(x, 5, 12, rail)
        for (z in 12..18) {
            set(-6, 4, z, rail)
            set(6, 4, z, rail)
            set(-6, 5, z, rail)
            set(6, 5, z, rail)
        }

        // ---- props: crates, a bench, hanging lamps ----
        val barrels = listOf(
            Triple(-14, -14, CY), Triple(-12, -14, CY), Triple(-13, -12, CY),
            Triple(13, -10, CY), Triple(14, -12, CY),
        )
        barrels.forEachIndexed { i, t ->
            level.setBlock(BlockPos(CX + t.first, t.third + 1 + (i % 2), CZ + t.second), Blocks.BARREL.defaultBlockState(), 2)
        }
        for (x in -10..-6) set(x, 1, 0, Blocks.SMOOTH_STONE.defaultBlockState())
        set(-8, 2, 0, Blocks.CHEST.defaultBlockState())

        for (x in intArrayOf(-16, -8, 0, 8, 16)) {
            for (y in 7..8) set(x, y, -4, Blocks.CHAIN.defaultBlockState())
            set(x, 6, -4, lamp)
        }
        // extra lighting over the catwalk so the operator is clearly lit
        for (x in intArrayOf(-5, 0, 5)) {
            set(x, 7, 14, lamp)
            set(x, 7, 8, lamp)
        }

        // ---- distant skyline: quartz towers behind the wall, for depth ----
        for (x in -30..30 step 10) {
            val height = 10 + (kotlin.math.abs(x) % 3) * 4
            for (y in 1..height) {
                set(x, y, -34, quartz)
            }
            set(x, height + 1, -34, lamp)
        }
    }
}
