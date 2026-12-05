package com.hhfps.common.map

import com.google.gson.GsonBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Vec3i
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.neoforged.fml.loading.FMLPaths
import org.slf4j.LoggerFactory
import java.nio.file.Files

/**
 * Dev helper: builds the demo arena in the overworld, captures it as a real structure
 * template (via vanilla fillFromWorld/save, so the NBT is always valid), writes it to
 * `config/hhfps/nbt/map/<id>.nbt` plus a metadata JSON, reloads the catalog, and clears
 * the source region again.
 */
object DebugMapGenerator {
    private val LOGGER = LoggerFactory.getLogger("hhfps/devmap")
    private val GSON = GsonBuilder().setPrettyPrinting().create()

    private const val CX = 0
    private const val CY = 100
    private const val CZ = 0
    private const val HALF = 24

    fun generate(level: ServerLevel, mapId: String, displayName: String): MapMetadata {
        DemoArena.build(level)
        val origin = BlockPos(CX - HALF, CY, CZ - HALF)
        val size = Vec3i(HALF * 2, 6, HALF * 2)
        val template = StructureTemplate()
        template.fillFromWorld(level, origin, size, true, Blocks.AIR)
        require(template.size == size) { "template capture size mismatch: ${template.size}" }

        val nbtFile = FMLPaths.CONFIGDIR.get().resolve("hhfps").resolve("nbt").resolve("map")
            .resolve(mapId.substringAfter(':') + ".nbt")
        Files.createDirectories(nbtFile.parent)
        val tag = template.save(net.minecraft.nbt.CompoundTag())
        NbtIo.writeCompressed(tag, nbtFile)

        val metaFile = FMLPaths.CONFIGDIR.get().resolve("hhfps").resolve("maps").resolve(mapId.substringAfter(':') + ".json")
        Files.createDirectories(metaFile.parent)
        Files.writeString(metaFile, GSON.toJson(buildMetadataDto(mapId, displayName, origin)))

        DemoArena.clear(level)
        MapCatalog.reload()
        LOGGER.info("generated debug map {} at {}", mapId, nbtFile)
        return MapCatalog.get(mapId) ?: throw IllegalStateException("generated map not loaded: $mapId")
    }

    private fun buildMetadataDto(mapId: String, displayName: String, captureOrigin: BlockPos): MapFileDto {
        val demo = DemoArena.metadata()
        val dto = MapFileDto()
        dto.id = mapId
        dto.displayName = displayName
        dto.priority = 0
        dto.boundsMin = intArrayOf(demo.boundsMin.x, demo.boundsMin.y, demo.boundsMin.z)
        dto.boundsMax = intArrayOf(demo.boundsMax.x, demo.boundsMax.y, demo.boundsMax.z)
        dto.teamSpawns = Array(demo.teamSpawns.size) { i ->
            val sp = demo.teamSpawns[i]
            intArrayOf(sp.x, sp.y, sp.z)
        }
        val piece = PieceDto()
        piece.template = "hhfps:map/" + mapId.substringAfter(':')
        piece.origin = intArrayOf(captureOrigin.x, captureOrigin.y, captureOrigin.z)
        piece.rotation = "none"
        piece.mirror = "none"
        dto.pieces = arrayOf(piece)
        return dto
    }
}
