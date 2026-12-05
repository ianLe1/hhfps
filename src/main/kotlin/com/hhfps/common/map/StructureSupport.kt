package com.hhfps.common.map

import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.neoforged.fml.loading.FMLPaths
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Locates and loads structure templates.
 *
 * Lookup order for `hhfps:map/<name>`:
 *   1. datapack resource `data/hhfps/structure/map/<name>.nbt` (vanilla structure manager);
 *   2. server config folder `config/hhfps/nbt/map/<name>.nbt` (decision: nbt/map folder).
 */
object StructureSupport {
    private val LOGGER = LoggerFactory.getLogger("hhfps/structures")

    private fun nbtRoot(): Path = FMLPaths.CONFIGDIR.get().resolve("hhfps").resolve("nbt")

    fun templateFile(templateId: String): Path? {
        val rl = ResourceLocation.tryParse(templateId) ?: return null
        val file = nbtRoot().resolve(rl.path + ".nbt").normalize()
        return file.takeIf { Files.isRegularFile(it) }
    }

    fun loadTemplate(server: MinecraftServer, templateId: String): StructureTemplate? {
        val rl = ResourceLocation.tryParse(templateId)
        if (rl != null) {
            val fromPack = server.structureManager.get(rl)
            if (fromPack.isPresent) return fromPack.get()
        }
        val file = templateFile(templateId) ?: return null
        return runCatching {
            val tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())
            server.structureManager.readStructure(tag)
        }.onFailure { LOGGER.error("failed to read structure {} from {}: {}", templateId, file, it.message) }
            .getOrNull()
    }
}
