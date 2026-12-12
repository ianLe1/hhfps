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

    /**
     * Authoritative copy, keyed by player id.
     *
     * `player.persistentData` lives on the *entity*, and a respawn replaces that entity: the stored
     * code came back blank after every death, which is why respawning handed out the starter kit
     * (HK416) instead of the player's own loadout. A UUID-keyed map survives entity replacement,
     * respawn, dimension change and logout.
     */
    private val cache = java.util.concurrent.ConcurrentHashMap<java.util.UUID, String>()

    @Volatile
    private var mirrorRootLogged = false

    private fun mirrorFile(player: ServerPlayer): java.io.File =
        java.io.File(player.server.serverDirectory.toFile(), "config/hhfps/players/${player.uuid}.loadout")

    fun codeOf(player: ServerPlayer): String {
        cache[player.uuid]?.takeIf { it.isNotBlank() }?.let { return it }
        val stored = player.persistentData.getString(KEY).orEmpty()
        if (stored.isNotBlank()) {
            cache[player.uuid] = stored
            return stored
        }
        // entity data gone (respawn) or world data reset (fresh lobby world): fall back to the file mirror
        val fromFile = runCatching {
            val f = mirrorFile(player)
            if (!f.isFile) "" else f.readText(Charsets.UTF_8).trim()
        }.getOrElse {
            com.hhfps.HhfpsMod.LOGGER.warn("loadout mirror read failed for {}: {}", player.gameProfile.name, it.message)
            ""
        }
        if (fromFile.isNotBlank()) {
            cache[player.uuid] = fromFile
            player.persistentData.putString(KEY, fromFile)
        }
        return fromFile
    }

    /** Drop the cached copy when a player is removed for good (server stop / world unload). */
    fun forget(uuid: java.util.UUID) {
        cache.remove(uuid)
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
    fun set(player: ServerPlayer, loadout: Loadout): Boolean {
        val code = runCatching { LoadoutCodec.encode(loadout) }.getOrElse {
            com.hhfps.HhfpsMod.LOGGER.warn("loadout encode failed for {}: {}", player.gameProfile.name, it.message)
            return false
        }
        cache[player.uuid] = code
        player.persistentData.putString(KEY, code)
        runCatching {
            val f = mirrorFile(player)
            f.parentFile?.mkdirs()
            f.writeText(code, Charsets.UTF_8)
            if (!mirrorRootLogged) {
                mirrorRootLogged = true
                com.hhfps.HhfpsMod.LOGGER.info("loadout mirror directory: {}", f.parentFile?.absolutePath)
            }
        }.onFailure {
            // the cache still holds the truth for this session, so play continues; make it visible
            com.hhfps.HhfpsMod.LOGGER.warn("loadout mirror write failed for {}: {}", player.gameProfile.name, it.message)
        }
        return true
    }

    fun setCode(player: ServerPlayer, code: String): Boolean = when (val r = LoadoutCodec.decode(code)) {
        is LoadoutCodec.DecodeResult.Ok -> set(player, r.loadout)
        is LoadoutCodec.DecodeResult.Err -> false
    }
}
