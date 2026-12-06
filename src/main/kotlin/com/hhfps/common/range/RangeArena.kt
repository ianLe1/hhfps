package com.hhfps.common.range

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState

/**
 * The local practice range ("靶场"): a static arena built once inside `hhfps:range`.
 * Layout: a stone deck, a firing line, three distance lanes with target walls and lit markers,
 * so gun/attachment changes can be tested without a match.
 */
object RangeArena {
    const val DIMENSION = "hhfps:range"
    const val CX = 0
    const val CY = 100
    const val CZ = 0
    const val HALF = 32

    /**
     * X offset used when the range is hosted inside the local lobby world: same dimension as the
     * menu, so entering the range is a plain teleport instead of a dimension change (instant).
     */
    const val LOBBY_ORIGIN_X = 512

    /** Where the player lands ("firing line"). */
    fun spawnPos(originX: Int = CX): BlockPos = BlockPos(originX, CY + 1, CZ + 8)

    private val built = HashSet<String>()

    fun buildIfNeeded(level: ServerLevel, originX: Int = CX) {
        val key = level.dimension().location().toString() + "@" + originX
        if (!built.add(key)) return
        build(level, originX)
    }

    fun build(level: ServerLevel, originX: Int = CX) {
        val cx = originX
        val deck = Blocks.SMOOTH_STONE.defaultBlockState()
        val line = Blocks.POLISHED_BLACKSTONE.defaultBlockState()
        val wall = Blocks.SMOOTH_STONE_SLAB.defaultBlockState()
        val air = Blocks.AIR.defaultBlockState()

        // deck
        for (x in -HALF..HALF) {
            for (z in -HALF..HALF) {
                level.setBlock(BlockPos(cx + x, CY, CZ + z), deck, 2)
                for (y in 1..6) level.setBlock(BlockPos(cx + x, CY + y, CZ + z), air, 2)
            }
        }
        // firing line strip (z = +8)
        for (x in -6..6) level.setBlock(BlockPos(cx + x, CY + 1, CZ + 8), line, 2)
        // bench markers
        for (x in intArrayOf(-10, 10)) {
            level.setBlock(BlockPos(cx + x, CY + 1, CZ + 10), Blocks.BARRIER.defaultBlockState(), 2)
        }

        // three lanes: target walls at 12 / 24 / 36 blocks (north = -z)
        val distances = intArrayOf(12, 24, 36)
        distances.forEachIndexed { lane, dist ->
            val z = CZ + 8 - dist
            val size = 3 + lane // wider target the further away
            for (dx in -size..size) {
                for (dy in 1..size + 1) {
                    val pos = BlockPos(cx + dx, CY + dy, z)
                    val state: BlockState = when {
                        dy == size + 1 -> Blocks.GLOWSTONE.defaultBlockState()
                        (dx + dy) % 2 == 0 -> Blocks.TARGET.defaultBlockState()
                        else -> Blocks.WHITE_CONCRETE.defaultBlockState()
                    }
                    level.setBlock(pos, state, 2)
                }
            }
            // side walls of the lane
            for (zz in z..CZ + 8) {
                level.setBlock(BlockPos(cx - size - 1, CY + 1, zz), wall, 2)
                level.setBlock(BlockPos(cx + size + 1, CY + 1, zz), wall, 2)
            }
        }

        // ammo crates (visual only; ammo is refilled by the service)
        for (z in intArrayOf(CZ + 4, CZ + 2)) {
            level.setBlock(BlockPos(cx - 8, CY + 1, z), Blocks.BARREL.defaultBlockState(), 2)
            level.setBlock(BlockPos(cx + 8, CY + 1, z), Blocks.BARREL.defaultBlockState(), 2)
        }
        // TaCZ gun smith table right behind the firing line: right-click it to mod your gun
        if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(net.minecraft.resources.ResourceLocation.parse("tacz:gun_smith_table"))) {
            val table = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("tacz:gun_smith_table"))
            level.setBlock(BlockPos(cx + 4, CY + 1, CZ + 10), table.defaultBlockState(), 2)
            level.setBlock(BlockPos(cx - 4, CY + 1, CZ + 10), table.defaultBlockState(), 2)
        }

        // light the deck
        for (x in intArrayOf(-20, -12, 0, 12, 20)) {
            for (z in intArrayOf(CZ - 4, CZ + 12)) {
                level.setBlock(BlockPos(cx + x, CY + 6, CZ + z), Blocks.GLOWSTONE.defaultBlockState(), 2)
            }
        }
    }

    fun clear(level: ServerLevel, originX: Int = CX) {
        built.clear()
        val cx = originX
        val air = Blocks.AIR.defaultBlockState()
        for (x in -HALF..HALF) {
            for (z in -HALF..HALF) {
                for (y in 0..8) level.setBlock(BlockPos(cx + x, CY + y, CZ + z), air, 2)
            }
        }
    }
}
