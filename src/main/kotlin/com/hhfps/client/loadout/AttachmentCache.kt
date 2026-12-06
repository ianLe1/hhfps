package com.hhfps.client.loadout

import net.minecraft.client.Minecraft
import java.io.File

/**
 * Attachment options per gun, cached on disk. The server sends them, but the loadout screen is used
 * *before* connecting, so the client also computes them locally from its own TaCZ index.
 * Lines: `gunId|attachmentId|type`.
 */
object AttachmentCache {
    private val byGun = HashMap<String, List<Pair<String, String>>>()
    private var loaded = false

    private fun file(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/attachments_cache.txt")

    fun get(gunId: String): List<Pair<String, String>>? {
        ensureLoaded()
        return byGun[gunId]
    }

    fun put(gunId: String, entries: List<Pair<String, String>>) {
        ensureLoaded()
        if (entries.isEmpty()) return
        byGun[gunId] = entries
        persist()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file()
            if (!f.isFile) return@runCatching
            val grouped = HashMap<String, MutableList<Pair<String, String>>>()
            f.readLines().forEach { line ->
                val p = line.split('|')
                if (p.size >= 3) grouped.getOrPut(p[0]) { mutableListOf() } += p[1] to p[2]
            }
            grouped.forEach { (gun, list) -> byGun[gun] = list }
        }
    }

    private fun persist() {
        runCatching {
            val f = file()
            f.parentFile?.mkdirs()
            f.writeText(
                byGun.entries.joinToString("\n") { (gun, list) ->
                    list.joinToString("\n") { (att, type) -> "$gun|$att|$type" }
                },
                Charsets.UTF_8,
            )
        }
    }
}
