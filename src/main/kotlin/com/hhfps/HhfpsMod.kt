package com.hhfps

import com.hhfps.config.HhfpsConfig
import com.hhfps.net.HhfpsPackets
import com.hhfps.registry.HhfpsAttributes
import net.neoforged.bus.api.IEventBus
import net.neoforged.api.distmarker.Dist
import net.neoforged.fml.ModContainer
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.neoforge.common.NeoForge
import com.hhfps.common.match.MatchCommands
import com.hhfps.common.match.MatchEvents
import net.neoforged.neoforge.event.RegisterCommandsEvent
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.event.level.ExplosionEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import org.slf4j.LoggerFactory

/**
 * HHFPS core mod entry point (Minecraft 1.21.1 / NeoForge 21.1.x, Kotlin).
 *
 * Architecture summary (details: docs/architecture.md):
 *  - P0: bootstrap (config, attributes, networking)
 *  - P1: matchmaking + match lifecycle + structure/dimension management
 *  - P2: loadouts + TaCZ gun codes; P3: respawn + radar; P4: progression + voice;
 *  - P5: special-equipment pool; P6: bots + polish.
 */
@Mod(HhfpsConstants.MOD_ID)
class HhfpsMod(modEventBus: IEventBus, modContainer: ModContainer) {

    init {
        LOGGER.info("HHFPS core bootstrapping (Kotlin runtime via kotlinforforge)")

        modContainer.registerConfig(ModConfig.Type.COMMON, HhfpsConfig.SPEC)

        HhfpsAttributes.register(modEventBus)
        com.hhfps.registry.HhfpsItems.register(modEventBus)

        modEventBus.addListener<RegisterPayloadHandlersEvent> { event ->
            HhfpsPackets.register(event)
            // a dedicated server cannot load TACZ: Lean & Crawl, but its clients demand the channels
            com.hhfps.common.net.LeanCrawlBridge.register(event)
        }

        if (FMLEnvironment.dist == Dist.CLIENT) {
            modContainer.registerConfig(ModConfig.Type.CLIENT, com.hhfps.config.HhfpsClientConfig.SPEC)
            com.hhfps.client.HhfpsClient.register(modEventBus)
        }

        NeoForge.EVENT_BUS.addListener<ServerStartingEvent> { MatchEvents.onServerStarting(it) }
        NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> { MatchEvents.onServerStopping(it) }
        // the local lobby world is deleted and rebuilt between matchmaking attempts: its arena
        // guard has to die with the world, or the fresh world has no deck and the player falls
        NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> { com.hhfps.common.lobby.LobbyArena.reset() }
        NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { MatchEvents.onServerTick(it) }
        NeoForge.EVENT_BUS.addListener<RegisterCommandsEvent> { MatchCommands.register(it) }
        // 对局/靶场里死亡不掉落：装备直接清掉，靠重生时重新发枪，避免地上留一地互刷的军械
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.living.LivingDropsEvent> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            val inMatch = com.hhfps.common.match.MatchManager.instanceOf(player) != null
            val inRange = com.hhfps.common.range.RangeService.isInRange(player)
            if (inMatch || inRange) {
                event.drops.clear()
                player.inventory.clearContent()
            }
        }
        NeoForge.EVENT_BUS.addListener<LivingDeathEvent> { MatchEvents.onDeath(it) }
        // P5: special equipment damage rules (爆反装甲 / 磁偏转)
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            if (com.hhfps.common.match.MatchManager.instanceOf(player) == null &&
                !com.hhfps.common.range.RangeService.isInRange(player)
            ) return@addListener
            val svc = com.hhfps.common.equipment.SpecialEquipmentService
            val damage = svc.modifyDamage(
                player,
                event.amount,
                player.level().random.nextDouble(),
                svc.isBullet(event.source),
            )
            if (damage <= 0f) {
                event.isCanceled = true
            } else if (svc.trySelfRevive(player, damage)) {
                event.isCanceled = true
            } else {
                event.amount = damage
            }
        }
        // 喷气背包/静步鞋这类要在按键当帧就生效的装备，走每 tick 的快路径
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.tick.PlayerTickEvent.Post> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            com.hhfps.common.equipment.SpecialEquipmentService.tickFast(player)
            // 一秒一次的装备 upkeep（电量、补给包、狂暴计时）：以前只有靶场/对局里才跑，
            // 大厅里什么都不发生，所以外骨骼的电力系统看起来像没实装。
            if (player.tickCount % 20 == 0) {
                com.hhfps.common.equipment.SpecialEquipmentService.tick(player, player.tickCount)
            }
        }
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerRespawnEvent> { MatchEvents.onRespawn(it) }
        // 信号弹: empty-hand right click throws it (keeps gun ADS untouched)
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            val stack = event.itemStack
            val svc = com.hhfps.common.equipment.SpecialEquipmentService
            if (stack.item === com.hhfps.registry.HhfpsItems.FLARE.get()) {
                if (svc.throwFlare(player)) {
                    stack.shrink(1)
                    event.isCanceled = true
                }
                return@addListener
            }
            if (stack.item === com.hhfps.registry.HhfpsItems.RAGE_SERUM.get()) {
                if (svc.useRageSerum(player)) {
                    stack.shrink(1)
                    player.displayClientMessage(
                        net.minecraft.network.chat.Component.literal("狂暴针剂已注射"), true,
                    )
                    event.isCanceled = true
                }
                return@addListener
            }
            // 信号弹没有物品时也能丢（老存档里的第四格只有状态）
            if (!stack.isEmpty) return@addListener
            if (svc.throwFlare(player)) event.isCanceled = true
        }
        // 起搏器倒地期间不能开枪（右键开火/瞄准一律拦下）
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            if (com.hhfps.common.equipment.SpecialEquipmentService.isDowned(player)) event.isCanceled = true
        }
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            if (com.hhfps.common.equipment.SpecialEquipmentService.isDowned(player)) event.isCanceled = true
        }
        // 静步鞋: no chained jumps while sneak-walking (cancel the jump impulse)
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.living.LivingEvent.LivingJumpEvent> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            if (com.hhfps.common.equipment.SpecialEquipmentService.onJump(player)) {
                val motion = player.deltaMovement
                player.deltaMovement = net.minecraft.world.phys.Vec3(motion.x * 0.3, 0.0, motion.z * 0.3)
                player.hasImpulse = true
                player.resetFallDistance()
            }
        }
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedInEvent> {
            MatchEvents.onLogin(it)
            (it.entity as? net.minecraft.server.level.ServerPlayer)?.let { p ->
                com.hhfps.common.loadout.LoadoutService.onLogin(p)
                com.hhfps.common.lobby.LobbyService.onLogin(p)
            }
        }
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { MatchEvents.onLogout(it) }
        // P5 batch 2: 外骨骼 negates fall damage
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.living.LivingFallEvent> { event ->
            val player = event.entity as? net.minecraft.server.level.ServerPlayer ?: return@addListener
            if (com.hhfps.common.equipment.SpecialEquipmentService.isEquipped(player, "hhfps:exoskeleton")) {
                event.isCanceled = true
            }
        }
        // sound radar: remember who fired, so enemies nearby stay on the radar for a few seconds
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> { event ->
            val id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(event.entity.type)?.path ?: return@addListener
            if (!com.hhfps.common.radar.RadarService.onBulletEntityType(id)) return@addListener
            val owner = event.entity as? net.minecraft.world.entity.projectile.Projectile
            com.hhfps.common.radar.RadarService.onBulletSpawned(owner?.owner as? net.minecraft.server.level.ServerPlayer)
        }
        NeoForge.EVENT_BUS.addListener<BlockEvent.BreakEvent> { MatchEvents.onBreak(it) }
        NeoForge.EVENT_BUS.addListener<BlockEvent.EntityPlaceEvent> { MatchEvents.onPlace(it) }
        NeoForge.EVENT_BUS.addListener<ExplosionEvent.Detonate> { MatchEvents.onExplode(it) }

    }

    companion object {
        val LOGGER: org.slf4j.Logger = LoggerFactory.getLogger("hhfps")
    }
}
