package com.hhfps.common.range

import com.hhfps.HhfpsMod
import com.hhfps.common.loadout.LoadoutService
import com.hhfps.common.loadout.LoadoutStore
import com.hhfps.common.loadout.TaczBridge
import com.hhfps.core.Loadout
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import java.util.UUID

/**
 * Local practice range ("本地靶场"): teleports a player into the static `hhfps:range` arena with
 * their own loadout, keeps them stocked with ammo/health and never touches match state.
 */
object RangeService {
    private val KEY: ResourceKey<Level> =
        ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(RangeArena.DIMENSION))

    private val inRange = HashSet<UUID>()

    /** Range origin per player (0 in the dedicated dimension, [RangeArena.LOBBY_ORIGIN_X] in the lobby). */
    private val originByPlayer = HashMap<UUID, Int>()

    private val LOBBY_KEY: ResourceKey<Level> =
        ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(com.hhfps.common.lobby.LobbyArena.DIMENSION))

    /** The lobby world hosts the range too, so entering it is a teleport inside one dimension. */
    private fun lobbyLevel(player: ServerPlayer): net.minecraft.server.level.ServerLevel? =
        if (com.hhfps.common.lobby.LobbyService.isLobbyServer(player.server)) player.server.getLevel(LOBBY_KEY) else null

    fun isInRange(player: ServerPlayer): Boolean = player.uuid in inRange

    fun isRangeLevel(level: Level): Boolean =
        level.dimension() == KEY || level.dimension() == LOBBY_KEY

    fun enter(player: ServerPlayer) {
        val lobby = lobbyLevel(player)
        val level = lobby ?: player.server.getLevel(KEY) ?: run {
            player.sendSystemMessage(Component.literal("靶场维度缺失（数据包未加载）"))
            return
        }
        val origin = if (lobby != null) RangeArena.LOBBY_ORIGIN_X else RangeArena.CX
        if (lobby != null) com.hhfps.common.lobby.LobbyArena.buildIfNeeded(lobby)
        RangeArena.buildIfNeeded(level, origin)
        val sp = RangeArena.spawnPos(origin)
        player.setGameMode(GameType.SURVIVAL)
        // The lobby hands out creative flight; a stale `flying` flag from it keeps several parkour
        // actions unavailable in the range, so clear it explicitly on the way in.
        player.abilities.mayfly = false
        player.abilities.flying = false
        player.setNoGravity(false)
        player.onUpdateAbilities()
        player.inventory.clearContent()
        player.setHealth(player.maxHealth)
        player.foodData.foodLevel = 20
        player.teleportTo(level, sp.x + 0.5, sp.y.toDouble(), sp.z + 0.5, 0f, 0f)
        inRange += player.uuid
        originByPlayer[player.uuid] = origin
        LoadoutService.giveLoadout(player)
        refill(player)
        player.sendSystemMessage(
            Component.literal("已进入本地靶场：按 1/2/3 切换配装，弹药自动补充，/hhfps range leave 返回大厅"),
        )
        notifier(player, true)
        logParkour(player, "enter")
        HhfpsMod.LOGGER.info("range: {} entered", player.gameProfile.name)
    }

    /** Re-hand the (changed) loadout without leaving the arena. */
    fun reapply(player: ServerPlayer) {
        player.inventory.clearContent()
        LoadoutService.giveLoadout(player)
        refill(player)
        player.sendSystemMessage(Component.literal("配装已更新"))
    }

    fun leave(player: ServerPlayer) {
        inRange -= player.uuid
        originByPlayer.remove(player.uuid)
        // the range shared the lobby world: walk back to the lobby deck instead of leaving the world
        lobbyLevel(player)?.let { lobby ->
            val back = com.hhfps.common.lobby.LobbyArena.viewPos()
            player.teleportTo(lobby, back.x + 0.5, back.y.toDouble(), back.z + 0.5,
                com.hhfps.common.lobby.LobbyArena.viewYaw(), com.hhfps.common.lobby.LobbyArena.viewPitch())
            player.sendSystemMessage(Component.literal("已离开靶场（回到大厅）"))
            notifier(player, false)
            HhfpsMod.LOGGER.info("range: {} left to lobby", player.gameProfile.name)
            return
        }
        val overworld = player.server.overworld()
        val spawn = overworld.sharedSpawnPos
        player.teleportTo(overworld, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, 0f, 0f)
        notifier(player, false)
        player.sendSystemMessage(Component.literal("已离开靶场"))
        HhfpsMod.LOGGER.info("range: {} left", player.gameProfile.name)
    }

    fun onLogout(player: ServerPlayer) {
        inRange -= player.uuid
        originByPlayer.remove(player.uuid)
    }

    /** Keep the practising player supplied: ammo for every equipped gun, full health, no fall damage. */
    fun tick(player: ServerPlayer) {
        if (player.uuid !in inRange || player.tickCount % 40 != 0) return
        if (!isRangeLevel(player.level())) {
            inRange -= player.uuid
            originByPlayer.remove(player.uuid)
            return
        }
        refill(player)
        LoadoutService.syncFromInventory(player)
        com.hhfps.common.equipment.SpecialEquipmentService.tick(player, player.tickCount)
        if (player.health < player.maxHealth) player.setHealth(player.maxHealth)
        if (player.tickCount % 200 == 0) logParkour(player, "tick")
        // fell off the deck: put them back on the firing line
        if (player.y < RangeArena.CY - 8) {
            val sp = RangeArena.spawnPos(originByPlayer[player.uuid] ?: RangeArena.CX)
            player.teleportTo(player.level() as net.minecraft.server.level.ServerLevel, sp.x + 0.5, sp.y.toDouble(), sp.z + 0.5, 0f, 0f)
        }
    }

    private fun refill(player: ServerPlayer) {
        // virtual ammo first: just top the guns up, no items to hand out
        if (LoadoutService.topUpVirtualAmmo(player) > 0) return
        val loadout: Loadout = LoadoutStore.get(player)
        if (loadout.isEmpty && !TaczBridge.available) {
            // no TACZ / no loadout: still hand out something to shoot with
            if (!player.inventory.contains(Items.SNOWBALL.defaultInstance)) {
                player.inventory.add(Items.SNOWBALL.defaultInstance.copyWithCount(16))
            }
            return
        }
        for (slot in Loadout.GUN_SLOTS) {
            val spec = loadout.gunOf(slot) ?: continue
            val ammoId = TaczBridge.gunAmmoId(spec.gunId) ?: continue
            val stack = TaczBridge.buildAmmo(ammoId, 64) ?: continue
            if (!player.inventory.contains(stack)) {
                player.inventory.add(stack)
            }
        }
    }

    /**
     * Dev probe for the "跑酷在靶场里被禁用" report: prints the state ParCool's own action gates read.
     *
     * ParCool is not a compile dependency (it is optional), so everything is looked up reflectively;
     * a missing mod simply logs `unavailable`.
     */
    private fun logParkour(player: ServerPlayer, stage: String) {
        val stamina = runCatching {
            val api = Class.forName("com.alrex.parcool.api.stamina.IReadableStamina")
            val read = api.getMethod("get", net.minecraft.world.entity.player.Player::class.java)
                .invoke(null, player)
            val max = api.getMethod("max").invoke(read) as Double
            val value = api.getMethod("value").invoke(read) as Double
            val exhausted = api.getMethod("isExhausted").invoke(read) as Boolean
            "%.1f/%.1f exhausted=%s".format(value, max, exhausted)
        }.getOrElse { "unavailable(${it.javaClass.simpleName})" }
        HhfpsMod.LOGGER.info(
            "parkour probe[{}]: gameMode={} mayfly={} flying={} onGround={} stamina={}",
            stage, player.gameMode.gameModeForPlayer, player.abilities.mayfly, player.abilities.flying,
            player.onGround(), stamina,
        )
    }

    /** Keep the client's menu-overlay logic in step with the server's idea of where the player is. */
    private fun notifier(player: ServerPlayer, inRange: Boolean) {
        runCatching {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, com.hhfps.net.HhfpsPackets.RangeStatePayload(inRange),
            )
        }.onFailure { HhfpsMod.LOGGER.warn("range: state push failed: {}", it.message) }
    }

}
