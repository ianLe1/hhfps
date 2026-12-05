package com.hhfps.common.loadout

import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import net.minecraft.server.level.ServerPlayer

/**
 * Per-player loadout persistence. Stored as the transport code inside the player's NeoForge
 * persistent data, so it survives restarts without a database (P4 replaces this with SQLite).
 */
object LoadoutStore {
    private const val KEY = "hhfps_loadout_code"

    fun codeOf(player: ServerPlayer): String =
        player.persistentData.getString(KEY).orEmpty()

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
        player.persistentData.putString(KEY, LoadoutCodec.encode(loadout))
        true
    }.getOrDefault(false)

    fun setCode(player: ServerPlayer, code: String): Boolean = when (val r = LoadoutCodec.decode(code)) {
        is LoadoutCodec.DecodeResult.Ok -> set(player, r.loadout)
        is LoadoutCodec.DecodeResult.Err -> false
    }
}
