package com.hhfps.common.loadout

import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import net.minecraft.server.level.ServerPlayer

/**
 * Per-player loadout persistence. Stored as the transport code inside the player's NeoForge
 * persistent data **and** mirrored to `config/hhfps/players/<uuid>.loadout`.
 *
 * The file mirror matters for the local lobby world: that world is rebuilt from scratch on every
 * launch (see LobbyWorld), which would otherwise wipe the stored loadout and make the menu
 * character disagree with what the player configured.
 */
object LoadoutStore {
    private const val KEY = "hhfps_loadout_code"

    private fun mirrorFile(player: ServerPlayer): java.io.File =
        java.io.File(player.server.serverDirectory.toFile(), "config/hhfps/players/${player.uuid}.loadout")

    fun codeOf(player: ServerPlayer): String {
        val stored = player.persistentData.getString(KEY).orEmpty()
        if (stored.isNotBlank()) return stored
        // world data was reset (fresh lobby world): fall back to the file mirror
        return runCatching {
            val f = mirrorFile(player)
            if (!f.isFile) "" else f.readText(Charsets.UTF_8).trim().also {
                if (it.isNotBlank()) player.persistentData.putString(KEY, it)
            }
        }.getOrDefault("")
    }

    fun get(player: ServerPlayer): Loadout {
        val code = codeOf(player)
        if (code.isBlank()) return Loadout()
        return when (val r = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Ok -> r.loadout
            is LoadoutCodec.DecodeResult.Err -> {
                com.hhfps.HhfpsMod.LOGGER.warn("stored loadout for {} is corrupt ({}), resetting", player.gameProfile.name, r.reason)
                Loadout()
            }
        }
    }

    /** Returns false when the code cannot be encoded (should never happen for validated loadouts). */
    fun set(player: ServerPlayer, loadout: Loadout): Boolean = runCatching {
        val code = LoadoutCodec.encode(loadout)
        player.persistentData.putString(KEY, code)
        runCatching {
            val f = mirrorFile(player)
            f.parentFile?.mkdirs()
            f.writeText(code, Charsets.UTF_8)
        }
        true
    }.getOrDefault(false)

    fun setCode(player: ServerPlayer, code: String): Boolean = when (val r = LoadoutCodec.decode(code)) {
        is LoadoutCodec.DecodeResult.Ok -> set(player, r.loadout)
        is LoadoutCodec.DecodeResult.Err -> false
    }
}
