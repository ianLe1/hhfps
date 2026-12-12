package com.hhfps.client.loadout

import net.minecraft.client.Minecraft
import java.io.File

/**
 * The player's own last chosen loadout, kept next to the game so it survives server changes.
 *
 * A fresh dedicated server has no save for a player and used to answer the login sync with the
 * starter kit (hk416d + glock 17), which made every choice made in the menu look like it "reverted
 * to k416" as soon as a server was joined. The client therefore remembers what it last pushed and
 * re-asserts it whenever the server reports a copy it does not recognise.
 */
object LocalLoadout {
    private fun file(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/my_loadout.txt")

    fun load(): String =
        runCatching { file().takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim().orEmpty() }
            .getOrDefault("")

    /**
     * The loadout mirror the client already keeps for this player (`config/hhfps/players/<uuid>.loadout`).
     * A dedicated server that never saw an edit holds its own starter kit there; the local mirror is
     * the copy the player actually configured.
     */
    fun mirrorOfOwn(): String = runCatching {
        val uuid = Minecraft.getInstance().user.profileId
        val f = File(Minecraft.getInstance().gameDirectory, "config/hhfps/players/$uuid.loadout")
        if (!f.isFile) "" else f.readText(Charsets.UTF_8).trim()
    }.getOrDefault("")

    fun save(code: String) {
        if (code.isBlank()) return
        runCatching {
            val f = file()
            f.parentFile?.mkdirs()
            f.writeText(code, Charsets.UTF_8)
        }
    }
}
