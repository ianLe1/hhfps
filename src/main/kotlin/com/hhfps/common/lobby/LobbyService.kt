package com.hhfps.common.lobby

import com.hhfps.HhfpsMod
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Difficulty
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level

/**
 * Server side of the preset lobby world behind the main menu.
 *
 * The main menu runs inside the local singleplayer world `hhfps_lobby`; this service keeps that
 * world deterministic and safe: mob spawning off, time frozen, weather off, terrain protected and
 * the player permanently invulnerable inside the built [LobbyArena].
 */
object LobbyService {
    /** Rifle shown in the lobby character's hands when no loadout is configured yet. */
    private const val DEFAULT_SHOWCASE_GUN = "tacz:hk416d"

    /** Level name marker of the local lobby world (must match the client's creation settings). */
    const val LEVEL_MARKER = "HHFPS LOBBY"

    private val KEY: ResourceKey<Level> =
        ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(LobbyArena.DIMENSION))

    private var prepared: MinecraftServer? = null
    private var ticks = 0

    /** True when this server is the local lobby world (never a dedicated server). */
    fun isLobbyServer(server: MinecraftServer): Boolean =
        !server.isDedicatedServer && server.getWorldData().getLevelName() == LEVEL_MARKER

    fun isLobbyLevel(level: Level): Boolean = level.dimension() == KEY

    fun onLogin(player: ServerPlayer) {
        val server = player.server
        if (!isLobbyServer(server)) return
        prepare(server)
        val level = server.getLevel(KEY) ?: run {
            HhfpsMod.LOGGER.warn("lobby: dimension {} missing (datapack not loaded)", LobbyArena.DIMENSION)
            return
        }
        LobbyArena.buildIfNeeded(level)
        val pos = LobbyArena.viewPos()
        player.setGameMode(GameType.CREATIVE)
        player.isInvulnerable = true
        player.foodData.foodLevel = 20
        player.foodData.setSaturation(5f)
        player.setHealth(player.maxHealth)
        player.teleportTo(
            level, pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5,
            LobbyArena.viewYaw(), LobbyArena.viewPitch(),
        )
        equipShowcaseWeapon(player)
        HhfpsMod.LOGGER.info("lobby: {} placed into {}", player.gameProfile.name, LobbyArena.DIMENSION)
    }

    /** Freeze the rules of the lobby world once per server instance. */
    fun prepare(server: MinecraftServer) {
        if (prepared === server) return
        prepared = server
        server.setDifficulty(Difficulty.PEACEFUL, true)
        val rules = server.gameRules
        // nothing spawns, nothing rots, nothing burns
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server)
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server)
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server)
        rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, server)
        rules.getRule(GameRules.RULE_DOFIRETICK).set(false, server)
        rules.getRule(GameRules.RULE_MOBGRIEFING).set(false, server)
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, server)
        rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(true, server)
        rules.getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server)
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server)
        rules.getRule(GameRules.RULE_FALL_DAMAGE).set(false, server)
        rules.getRule(GameRules.RULE_DROWNING_DAMAGE).set(false, server)
        rules.getRule(GameRules.RULE_FIRE_DAMAGE).set(false, server)
        rules.getRule(GameRules.RULE_FREEZE_DAMAGE).set(false, server)
        server.getLevel(KEY)?.let {
            it.setDayTime(6000)
            it.setWeatherParameters(6000, 0, false, false)
        }
        HhfpsMod.LOGGER.info("lobby: rules frozen (no spawning, midday, clear, no damage)")
    }

    /** Keep the scene static and the player safe: called once per second from the server tick. */
    fun tick(server: MinecraftServer) {
        if (!isLobbyServer(server)) return
        if (++ticks % 20 != 0) return
        prepare(server)
        val level: ServerLevel = server.getLevel(KEY) ?: return
        if (level.dayTime != 6000L) level.setDayTime(6000)
        if (level.isRaining || level.isThundering) level.setWeatherParameters(6000, 0, false, false)
        for (player in server.playerList.players) {
            if (!isLobbyLevel(player.level())) continue
            if (!player.isInvulnerable) player.setInvulnerable(true)
            if (player.health < player.maxHealth) player.setHealth(player.maxHealth)
            if (player.foodData.foodLevel < 20) player.foodData.foodLevel = 20
        }
    }

    /**
     * Hands the operator the weapon of the current loadout so the lobby character actually holds it
     * (primary in hand, secondary and tactical in the next slots).
     */
    fun equipShowcaseWeapon(player: ServerPlayer) {
        if (!isLobbyLevel(player.level())) return
        runCatching {
            val stored = com.hhfps.common.loadout.LoadoutStore.get(player)
            // fall back to a default rifle so the lobby character is never empty handed
            val loadout = if (stored.primary == null) {
                com.hhfps.core.Loadout(primary = com.hhfps.core.GunSpec(DEFAULT_SHOWCASE_GUN, emptyMap()))
            } else {
                stored
            }
            com.hhfps.common.loadout.LoadoutService.giveLoadout(player, loadout)
            player.inventory.selected = 0
            HhfpsMod.LOGGER.info(
                "lobby: operator holds {} (loadout primary={})",
                player.mainHandItem.item.description.string,
                loadout.primary?.gunId ?: "-",
            )
        }.onFailure { HhfpsMod.LOGGER.warn("lobby: showcase weapon failed: {}", it.toString()) }
    }

    fun onLogout(player: ServerPlayer) {
        player.isInvulnerable = false
    }
}
