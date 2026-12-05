package com.hhfps.common.map

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import org.slf4j.LoggerFactory

/**
 * Places/restores map structure pieces in a match dimension. Restore = re-place the same
 * templates at the same origins (templates include their captured blocks, so broken blocks
 * are reset) plus remove non-player entities. Player-built blocks are prevented by the
 * match protection layer (P1a).
 */
object MatchWorldPlacer {
    private val LOGGER = LoggerFactory.getLogger("hhfps/placement")

    data class PlacedPiece(val template: StructureTemplate, val origin: BlockPos, val settings: StructurePlaceSettings)

    fun place(level: ServerLevel, map: MapMetadata): List<PlacedPiece> {
        if (map.builtin) {
            DemoArena.build(level)
            return emptyList()
        }
        require(map.pieces.isNotEmpty()) { "map ${map.id} has no pieces" }
        val placed = ArrayList<PlacedPiece>(map.pieces.size)
        for (piece in map.pieces) {
            val template = StructureSupport.loadTemplate(level.server, piece.template)
                ?: error("structure template not found: ${piece.template}")
            val origin = BlockPos(piece.origin.x, piece.origin.y, piece.origin.z)
            val settings = StructurePlaceSettings()
                .setRotation(piece.rotation)
                .setMirror(piece.mirror)
                .setIgnoreEntities(true)
                .setKnownShape(false)
            check(template.placeInWorld(level, origin, origin, settings, level.random, Block.UPDATE_ALL)) {
                "failed to place piece ${piece.template} at $origin"
            }
            placed += PlacedPiece(template, origin, settings)
            LOGGER.info("placed piece {} at {} rotation={}", piece.template, origin, piece.rotation)
        }
        return placed
    }

    fun restore(level: ServerLevel, placed: List<PlacedPiece>) {
        for (p in placed) {
            p.template.placeInWorld(level, p.origin, p.origin, p.settings, level.random, Block.UPDATE_ALL)
        }
        LOGGER.info("restored {} piece(s)", placed.size)
        cleanupEntities(level)
    }

    /** Remove non-player entities (items, projectiles, tnt, ...) from the match dimension. */
    fun cleanupEntities(level: ServerLevel) {
        val removed = ArrayList<net.minecraft.world.entity.Entity>()
        for (entity in level.allEntities) {
            if (entity is net.minecraft.server.level.ServerPlayer) continue
            removed += entity
        }
        removed.forEach { it.discard() }
        if (removed.isNotEmpty()) LOGGER.info("removed {} non-player entities", removed.size)
    }
}
