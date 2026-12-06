package com.hhfps.client.loadout

import net.minecraft.client.Minecraft
import java.io.File

/**
 * The TaCZ gun index is synced by the server, but loadouts are usually edited *before* connecting.
 * Cache the last known gun list on disk so the LOADOUT tab is usable offline (and stays useful when
 * the server is down); it is refreshed on every login sync.
 */
object GunListCache {
    private fun file(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/guns_cache.txt")

    fun load(): String = runCatching {
        val f = file()
        if (f.isFile) f.readText(Charsets.UTF_8).trim() else ""
    }.getOrDefault("")

    private fun catalogFile(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/catalog_cache.txt")

    fun saveCatalog(entries: String) {
        if (entries.isBlank()) return
        runCatching {
            val f = catalogFile()
            f.parentFile?.mkdirs()
            f.writeText(entries, Charsets.UTF_8)
        }
    }

    fun loadCatalog(): String = runCatching {
        val f = catalogFile()
        if (f.isFile) f.readText(Charsets.UTF_8).trim() else ""
    }.getOrDefault("")

    fun saveProgression(entries: String) {
        if (entries.isBlank()) return
        runCatching {
            val f = File(Minecraft.getInstance().gameDirectory, "config/hhfps/progression_cache.txt")
            f.parentFile?.mkdirs()
            f.writeText(entries, Charsets.UTF_8)
        }
    }

    fun loadProgression(): String = runCatching {
        val f = File(Minecraft.getInstance().gameDirectory, "config/hhfps/progression_cache.txt")
        if (f.isFile) f.readText(Charsets.UTF_8).trim() else ""
    }.getOrDefault("")

    fun save(guns: String) {
        if (guns.isBlank()) return
        runCatching {
            val f = file()
            f.parentFile?.mkdirs()
            f.writeText(guns, Charsets.UTF_8)
        }
    }
}
