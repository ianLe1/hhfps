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

    fun isInRange(player: ServerPlayer): Boolean = player.uuid in inRange

    fun isRangeLevel(level: Level): Boolean = level.dimension() == KEY

    fun enter(player: ServerPlayer) {
        val level = player.server.getLevel(KEY) ?: run {
            player.sendSystemMessage(Component.literal("靶场维度缺失（数据包未加载）"))
            return
        }
        RangeArena.buildIfNeeded(level)
        val sp = RangeArena.spawnPos()
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        player.setHealth(player.maxHealth)
        player.foodData.foodLevel = 20
        player.teleportTo(level, sp.x + 0.5, sp.y.toDouble(), sp.z + 0.5, 0f, 0f)
        inRange += player.uuid
        LoadoutService.giveLoadout(player)
        refill(player)
        player.sendSystemMessage(
            Component.literal("已进入本地靶场：按 1/2/3 切换配装，弹药自动补充，/hhfps range leave 返回大厅"),
        )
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
        val overworld = player.server.overworld()
        val spawn = overworld.sharedSpawnPos
        inRange -= player.uuid
        player.teleportTo(overworld, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, 0f, 0f)
        player.sendSystemMessage(Component.literal("已离开靶场"))
        HhfpsMod.LOGGER.info("range: {} left", player.gameProfile.name)
    }

    fun onLogout(player: ServerPlayer) {
        inRange -= player.uuid
    }

    /** Keep the practising player supplied: ammo for every equipped gun, full health, no fall damage. */
    fun tick(player: ServerPlayer) {
        if (player.uuid !in inRange || player.tickCount % 40 != 0) return
        if (!isRangeLevel(player.level())) {
            inRange -= player.uuid
            return
        }
        refill(player)
        LoadoutService.syncFromInventory(player)
        com.hhfps.common.equipment.SpecialEquipmentService.tick(player, player.tickCount)
        if (player.health < player.maxHealth) player.setHealth(player.maxHealth)
        // fell off the deck: put them back on the firing line
        if (player.y < RangeArena.CY - 8) {
            val sp = RangeArena.spawnPos()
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
}
