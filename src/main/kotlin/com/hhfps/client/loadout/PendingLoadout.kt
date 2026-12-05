package com.hhfps.client.loadout

import net.minecraft.client.Minecraft
import java.io.File

/**
 * The LOADOUT tab is used *before* connecting, so edits cannot reach the server yet. Keep the
 * desired code on disk; the login sync pushes it automatically when it differs from the server copy.
 */
object PendingLoadout {
    private fun file(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/pending_loadout.txt")

    fun load(): String = runCatching { file().takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim().orEmpty() }
        .getOrDefault("")

    fun save(code: String) {
        runCatching {
            val f = file()
            f.parentFile?.mkdirs()
            f.writeText(code, Charsets.UTF_8)
        }
    }

    fun clear() {
        runCatching { file().delete() }
    }
}
