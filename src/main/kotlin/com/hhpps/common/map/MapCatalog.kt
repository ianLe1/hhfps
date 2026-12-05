package com.hhpps.common.map

import com.google.gson.GsonBuilder
import net.neoforged.fml.loading.FMLPaths
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Loads map metadata from `config/hhpps/maps` 目录下的 JSON 文件 (batch 1 of P1a; the .nbt structure
 * loader plugs into this catalog in batch 2). Falls back to the builtin demo arena when the
 * folder is empty, so a fresh server can always run a match.
 */
object MapCatalog {
    private val LOGGER = LoggerFactory.getLogger("hhpps/map")
    private val GSON = GsonBuilder().setPrettyPrinting().create()

    @Volatile
    private var maps: List<MapMetadata> = emptyList()

    fun reload() {
        val dir: Path = FMLPaths.CONFIGDIR.get().resolve("hhpps").resolve("maps")
        val loaded = mutableListOf<MapMetadata>()
        if (Files.isDirectory(dir)) {
            Files.list(dir).use { stream ->
                stream
                    .filter { it.fileName.toString().endsWith(".json", ignoreCase = true) }
                    .sorted()
                    .forEach { path ->
                        runCatching { loadOne(path) }
                            .onSuccess { loaded += it }
                            .onFailure { e -> LOGGER.error("failed to load map {}: {}", path, e.message) }
                    }
            }
        }
        if (loaded.isEmpty()) {
            LOGGER.warn("no maps in {}; falling back to builtin demo arena", dir)
            loaded += DemoArena.metadata()
        }
        maps = loaded.sortedWith(compareByDescending<MapMetadata> { it.priority }.thenBy { it.id })
        LOGGER.info("loaded {} map(s): {}", maps.size, maps.joinToString(",") { it.id })
    }

    private fun loadOne(path: Path): MapMetadata {
        val dto = GSON.fromJson(Files.readString(path), MapFileDto::class.java)
            ?: throw IllegalArgumentException("empty json")
        val fileId = path.fileName.toString().removeSuffix(".json")
        return dto.toMetadata(fileId)
    }

    fun all(): List<MapMetadata> = maps

    fun get(id: String): MapMetadata? = maps.firstOrNull { it.id == id }
}
