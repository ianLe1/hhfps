package com.hhfps.common.equipment

import com.hhfps.HhfpsMod
import com.hhfps.core.EquipmentRules
import com.hhfps.core.SpecialEquipment
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Server-side behaviour of the 11 special-equipment items, following the user's written spec.
 * All numbers live in [EquipmentRules] (unit-tested); this object only maps them onto events.
 *
 * Items whose full effect needs another mod's system (ParCool roll/slide distance, TaCZ reload speed,
 * recoil/sway recovery) keep the part we can enforce server-side and log the rest.
 */
object SpecialEquipmentService {
    private const val EQUIP_KEY = "hhfps_special_equip"
    private const val BATTERY_KEY = "hhfps_exo_battery"
    private const val DEFLECT_KEY = "hhfps_deflect_chance"
    private const val DEFIB_KEY = "hhfps_defib_used"
    private const val MOD_SPEED = "hhfps:equip_speed"
    /** 信号弹投掷射程（格）：命中方块即落地。 */
    private const val FLARE_THROW_RANGE = 24.0

    private val lastDamageAt = HashMap<UUID, Long>()
    private val lastJetAt = HashMap<UUID, Boolean>()          // true = jet already used this airtime
    private val rageLastHit = HashMap<UUID, Long>()

    /** 狂暴针剂注射到期时间（gameTime tick）。第四格的针剂是物品，注射后才进入这段窗口。 */
    private val rageUntil = HashMap<UUID, Long>()

    /** Flare markers: (level, landing pos, expiresAtGameTime, ownerUuid, decorative entity) */
    private data class Flare(
        val pos: Vec3,
        val expiresAt: Long,
        val owner: UUID,
        val decor: net.minecraft.world.entity.item.ItemEntity?,
    )
    private val flares = mutableListOf<Pair<ServerLevel, Flare>>()

    fun equipped(player: ServerPlayer): String? =
        player.persistentData.getString(EQUIP_KEY).orEmpty().ifBlank { null }

    fun isEquipped(player: ServerPlayer, id: String): Boolean = equipped(player) == id

    private val lastJump = HashMap<java.util.UUID, Long>()

    /** 起搏器: player uuid -> game time the downed phase started */
    private val downedAt = HashMap<UUID, Long>()

    /**
     * 静步鞋: while sneak-walking, jumps cannot be chained. Returns true when this jump must be
     * cancelled (the caller zeroes the vertical velocity).
     */
    fun onJump(player: ServerPlayer): Boolean {
        val now = player.level().gameTime
        val previous = lastJump[player.uuid]
        lastJump[player.uuid] = now
        if (previous == null) return false
        val since = (now - previous).toInt()
        return EquipmentRules.sneakJumpBlocked(equipped(player), player.isShiftKeyDown, since.coerceAtLeast(0))
    }

    /**
     * Per-tick upkeep for the pieces that must react the instant the player presses something.
     *
     * 喷气背包 samples "airborne + holding shift" once per tick; the one-second [tick] used to miss
     * that key press almost every time, which read as "喷气背包没有用".
     */
    fun tickFast(player: ServerPlayer) {
        when (equipped(player)) {
            "hhfps:jet_pack" -> jetPackFast(player)
            "hhfps:exoskeleton" -> parkourRefund(player)
            // 静步鞋的声音在 SilentStepsMixin 里拦（Entity#isSilent 对脚步声无效）
            "hhfps:silent_boots" -> Unit
        }
    }

    /**
     * 喷气背包：地面重置，空中每次起跳只能喷一次。由客户端专用按键（默认 X）发意图触发，
     * 不再依赖服务端能否读到蹲键。
     */
    private fun jetPackFast(player: ServerPlayer) {
        if (player.onGround()) lastJetAt[player.uuid] = false
    }

    /** C2S 意图入口：装备、离地、本次起跳是否已用过，全在这里判定。 */
    fun requestJetBoost(player: ServerPlayer) {
        if (equipped(player) != "hhfps:jet_pack") return
        if (player.onGround()) return
        if (lastJetAt[player.uuid] == true) return
        val dir = player.getDeltaMovement()
        val boost = Vec3(dir.x, 0.0, dir.z)
        val norm = if (boost.lengthSqr() > 1.0e-4) boost.normalize()
        else player.lookAngle.multiply(1.0, 0.0, 1.0).normalize()
        player.setDeltaMovement(norm.x * EquipmentRules.JET_BOOST, 0.55, norm.z * EquipmentRules.JET_BOOST)
        player.hurtMarked = true
        lastJetAt[player.uuid] = true
        player.level().playSound(
            null, player.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.6f, 1.4f,
        )
        HhfpsMod.LOGGER.info("jet pack: {} boosted", player.gameProfile.name)
    }

    // ---- per-second upkeep ----

    fun tick(player: ServerPlayer, tick: Int) {
        val item = equipped(player)
        val moving = player.isSprinting || player.getDeltaMovement().horizontalDistanceSqr() > 0.0025
        when (item) {
            "hhfps:exoskeleton" -> exoskeletonTick(player, moving)
            "hhfps:rage_serum" -> if (isRaging(player)) rageTick(player) else clearSpeedModifier(player)
            "hhfps:silent_boots" -> {
                silentBootsTick(player)
                // 实体标志位会同步给所有客户端，客户端据此丢弃贴近该玩家的脚步声（Presence Footsteps 也在内）
                if (!player.isSilent) player.isSilent = true
            }
            "hhfps:jet_pack" -> clearSpeedModifier(player)
            "hhfps:supply_pack" -> supplyTick(player)
            "hhfps:flare" -> clearSpeedModifier(player)
            else -> clearSpeedModifier(player)
        }
        if (item != "hhfps:silent_boots" && player.isSilent) player.isSilent = false
        if (item != "hhfps:exoskeleton" && reportedBattery.remove(player.uuid)) {
            runCatching {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                    player, com.hhfps.net.HhfpsPackets.SpecialStatePayload(-1, 1, false),
                )
            }
        }
        // 外骨骼与狂暴针剂自己管理移速加成；别的装备每次 tick 都要把加成清掉
        if (item != "hhfps:exoskeleton" && !isRaging(player)) clearSpeedModifier(player)
        // 狂暴针剂 also boosts ParCool stamina recovery; nothing to do when ParCool is absent
        com.hhfps.common.parkour.ParkourBridge.setRecoveryBoost(player, item == "hhfps:rage_serum")
        // 外骨骼: slide further (ParCool exposes deceleration, halving it roughly doubles the slide)
        com.hhfps.common.parkour.ParkourBridge.setSlideDistanceBoost(player, item == "hhfps:exoskeleton")
    }

    /** 外骨骼电量已经推到客户端的玩家；换成别的装备时要把 HUD 那条清掉。 */
    private val reportedBattery = HashSet<java.util.UUID>()

    /**
     * 电量在内存里维护：外骨骼每 tick 都要为跑酷体力扣电，每次都读盘上的 NBT 又慢又容易被
     * 「重新发放配装」清掉（resetForNewLoadout 会 remove BATTERY_KEY），表现出来就是电量反复回到满值。
     * 每 20 tick 落一次盘，重登/重启不会丢太多。
     */
    private val batteryCache = HashMap<java.util.UUID, Int>()
    private val batteryFraction = HashMap<java.util.UUID, Double>()

    /** Players we already warned about (ParCool stamina API unavailable) — one line each, not a spam loop. */
    private val parkourRefundWarned = HashSet<java.util.UUID>()

    /** Players whose first battery-paid stamina refund has already been logged. */
    private val refundAnnounced = HashSet<java.util.UUID>()


    /**
     * 外骨骼：有电时跑酷体力由电量支付。
     *
     * ParCool 的体力是**每 tick** 结算的，一秒补一次会出现「翻滚/滑铲中途体力见底」的观感，
     * 所以这里每一 tick 把已经花掉的体力补满，并把等量的电量扣掉（1 点电量 = 1 点体力）。
     */
    private fun parkourRefund(player: ServerPlayer) {
        val ceiling = com.hhfps.common.parkour.ParkourBridge.staminaMax(player) ?: return
        val current = com.hhfps.common.parkour.ParkourBridge.staminaValue(player) ?: return
        if (current >= ceiling) return
        val cap = EquipmentRules.exoBatteryCap(ceiling)
        val battery = batteryOf(player, cap)
        if (battery <= 0) return
        if (!com.hhfps.common.parkour.ParkourBridge.refillStamina(player, ceiling)) {
            if (parkourRefundWarned.add(player.uuid)) {
                HhfpsMod.LOGGER.warn("exoskeleton: {} stamina refund unsupported (ParCool API changed?)", player.gameProfile.name)
            }
            return
        }
        val spent = ceiling - current
        var frac = (batteryFraction[player.uuid] ?: 0.0) + spent
        val whole = frac.toInt()
        if (whole > 0) {
            frac -= whole
            if (refundAnnounced.add(player.uuid)) {
                HhfpsMod.LOGGER.info("exoskeleton: {} parkour stamina is paid by the battery", player.gameProfile.name)
            }
            batteryCache[player.uuid] = (battery - whole).coerceAtLeast(0)
            player.persistentData.putInt(BATTERY_KEY, batteryCache[player.uuid]!!)
        }
        batteryFraction[player.uuid] = frac
    }

    /** 当前电量：内存值优先，其次持久化值，首次装备给满电。 */
    private fun batteryOf(player: ServerPlayer, cap: Int): Int {
        batteryCache[player.uuid]?.let { return it.coerceIn(0, cap) }
        val data = player.persistentData
        val stored = if (data.contains(BATTERY_KEY)) data.getInt(BATTERY_KEY) else cap
        val value = stored.coerceIn(0, cap)
        batteryCache[player.uuid] = value
        if (!data.contains(BATTERY_KEY)) {
            data.putInt(BATTERY_KEY, value)
            HhfpsMod.LOGGER.info("exoskeleton: {} battery initialised to {}/{}", player.gameProfile.name, value, cap)
        }
        return value
    }

    /** 玩家下线：把只对在线玩家有意义的内存状态丢掉（电量已落盘）。 */
    fun forget(player: ServerPlayer) {
        batteryCache.remove(player.uuid)
        batteryFraction.remove(player.uuid)
        parkourRefundWarned.remove(player.uuid)
        refundAnnounced.remove(player.uuid)
        reportedBattery.remove(player.uuid)
    }

    /** 1. 战术外骨骼: +100% speed while the battery has charge; 1%/s regen, 2%/s drain in use. */
    private fun exoskeletonTick(player: ServerPlayer, moving: Boolean) {
        val data = player.persistentData
        // "电量 = 5x 体力上限": with ParCool installed the ceiling follows its stamina attribute
        val cap = com.hhfps.common.parkour.ParkourBridge.staminaMax(player)
            ?.let { EquipmentRules.exoBatteryCap(it) }
            ?: EquipmentRules.EXO_BATTERY_CAP
        var battery = batteryOf(player, cap)
        val usingBuff = moving && battery > 0
        val wasActive = EquipmentRules.exoskeletonActive("hhfps:exoskeleton", battery)
        battery = EquipmentRules.batteryAfterTick(battery, usingBuff, cap)
        batteryCache[player.uuid] = battery
        data.putInt(BATTERY_KEY, battery)
        val active = EquipmentRules.exoskeletonActive("hhfps:exoskeleton", battery)
        if (active) {
            applySpeedModifier(player, EquipmentRules.EXO_SPEED_MULTIPLIER)
        } else {
            clearSpeedModifier(player)
            // 只在从"有电"掉到"没电"的那一秒提示，别每秒刷屏
            if (wasActive) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("外骨骼电量耗尽，增益已禁用"))
            }
        }
        runCatching {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, com.hhfps.net.HhfpsPackets.SpecialStatePayload(battery, cap, active),
            )
        }
        reportedBattery += player.uuid
    }

    /** 4. 狂暴针剂: +150% speed, 1 HP per second; the TaCZ-side bonuses are logged as pending. */
    /**
     * 4. 狂暴针剂：右键注射，[EquipmentRules.RAGE_SERUM_SECONDS] 秒内生效（提前结束则什么都不发生）。
     * 已经在药效里时拒绝第二次注射，避免浪费针剂。
     */
    fun useRageSerum(player: ServerPlayer): Boolean {
        if (equipped(player) != "hhfps:rage_serum") return false
        val now = player.level().gameTime
        if (isRaging(player)) return false
        rageUntil[player.uuid] = now + EquipmentRules.RAGE_SERUM_SECONDS * 20L
        HhfpsMod.LOGGER.info("rage serum: {} injected ({}s)", player.gameProfile.name, EquipmentRules.RAGE_SERUM_SECONDS)
        return true
    }

    /** 药效是否还在持续（注射后 20 秒内）。 */
    fun isRaging(player: ServerPlayer): Boolean =
        (rageUntil[player.uuid] ?: 0L) > player.level().gameTime

    private fun rageTick(player: ServerPlayer) {
        applySpeedModifier(player, EquipmentRules.RAGE_SPEED_MULTIPLIER)
        if (player.health > EquipmentRules.RAGE_HEALTH_COST_PER_SECOND) {
            player.hurt(player.damageSources().magic(), EquipmentRules.RAGE_HEALTH_COST_PER_SECOND)
        } else {
            player.setHealth(1.0f)
        }
    }

    /** 5. 静步鞋: no sound at all, and no bunny-hopping while crouch-walking. */
    private fun silentBootsTick(player: ServerPlayer) {
        if (player.isShiftKeyDown && !player.onGround() && player.getDeltaMovement().y > 0.0) {
            val v = player.getDeltaMovement()
            player.setDeltaMovement(v.x, 0.0, v.z)
            player.hurtMarked = true
        }
    }

    /** 6. 喷气背包: one boost per airtime, in the current movement direction. */
    private fun jetPackTick(player: ServerPlayer) {
        clearSpeedModifier(player)
        if (player.onGround()) {
            lastJetAt[player.uuid] = false
            return
        }
        if (player.tickCount % 10 == 0) {
            HhfpsMod.LOGGER.info(
                "jet pack probe: {} air shift={} used={} deltaY={}",
                player.gameProfile.name, player.isShiftKeyDown, lastJetAt[player.uuid] == true,
                player.getDeltaMovement().y,
            )
        }
        if (lastJetAt[player.uuid] == true) return
        if (!player.isShiftKeyDown) return      // shares the key with the air-flip
        val dir = player.getDeltaMovement()
        val boost = Vec3(dir.x, 0.0, dir.z)
        val norm = if (boost.lengthSqr() > 1.0e-4) boost.normalize() else player.lookAngle.multiply(1.0, 0.0, 1.0).normalize()
        player.setDeltaMovement(norm.x * EquipmentRules.JET_BOOST, 0.55, norm.z * EquipmentRules.JET_BOOST)
        player.hurtMarked = true
        lastJetAt[player.uuid] = true
        player.level().playSound(null, player.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.6f, 1.4f)
        HhfpsMod.LOGGER.info("jet pack: {} boosted", player.gameProfile.name)
    }

    /** 3. 综合补给包: full heal + ammo refill after 20s out of combat. */
    private fun supplyTick(player: ServerPlayer) {
        clearSpeedModifier(player)
        // "脱战 20 秒" counts from the last hit; a player who has not been hit yet starts the clock now
        val now = player.level().gameTime
        val last = lastDamageAt.putIfAbsent(player.uuid, now) ?: now
        val seconds = ((now - last) / 20).toInt()
        if (seconds < EquipmentRules.SUPPLY_OOC_SECONDS) return
        // 回血是渐进的（每秒 2 点），不是一过 20 秒就瞬间满血
        val heal = com.hhfps.core.EquipmentRules.supplyHeal(
            "hhfps:supply_pack", seconds, player.health, player.maxHealth,
        )
        if (heal > 0f) player.setHealth((player.health + heal).coerceAtMost(player.maxHealth))
        com.hhfps.common.loadout.LoadoutService.topUpVirtualAmmo(player)
        refillMagazine(player)
    }

    /**
     * 10. 信号弹: throw a physical flare along the look vector. It lands where the ray hits
     * (max 24 blocks), stays for 20 seconds and reveals enemies around it to the whole team.
     * Returns false when the player cannot throw right now (wrong item / one already burning).
     */
    fun throwFlare(player: ServerPlayer): Boolean {
        if (equipped(player) != "hhfps:flare") return false
        val level = player.level() as? ServerLevel ?: return false
        val now = level.gameTime
        val active = flares.firstOrNull { (_, f) -> f.owner == player.uuid }
        if (active != null) {
            player.displayClientMessage(
                net.minecraft.network.chat.Component.literal("信号弹还在燃烧，等它熄灭再投"), true,
            )
            return false
        }
        if (flares.any { (_, f) -> f.owner == player.uuid && f.expiresAt > now }) return false
        clearSpeedModifier(player)
        // raycast the throw: 24 blocks forward, stopping on the first collider
        val eye = player.eyePosition
        val dir = player.lookAngle.normalize()
        val end = eye.add(dir.scale(FLARE_THROW_RANGE))
        val ctx = net.minecraft.world.level.ClipContext(
            eye, end,
            net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.NONE,
            player,
        )
        val hit = level.clip(ctx)
        val landing = if (hit.type == net.minecraft.world.phys.HitResult.Type.MISS) end else hit.location
        val flare = Flare(
            landing,
            now + EquipmentRules.FLARE_LIFETIME_SECONDS * 20L,
            player.uuid,
            spawnFlareDecor(level, landing),
        )
        flares += level to flare
        level.playSound(null, player.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.0f, 1.2f)
        level.sendParticles(
            net.minecraft.core.particles.ParticleTypes.FLAME,
            landing.x, landing.y + 0.4, landing.z, 24, 0.3, 0.3, 0.3, 0.02,
        )
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("信号弹已投出（20 秒共享标记）"), true)
        HhfpsMod.LOGGER.info(
            "flare: {} threw a marker to ({}, {}, {})",
            player.gameProfile.name, landing.x, landing.y, landing.z,
        )
        return true
    }

    /** The visible part of a flare: an item entity that cannot be picked up and never despawns. */
    private fun spawnFlareDecor(level: ServerLevel, pos: Vec3): net.minecraft.world.entity.item.ItemEntity? {
        val item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("fire_charge"),
        )
        val stack = net.minecraft.world.item.ItemStack(item)
        val entity = net.minecraft.world.entity.item.ItemEntity(level, pos.x, pos.y + 0.15, pos.z, stack)
        entity.setPickUpDelay(32767)   // nobody may grab the flare; it is discarded when it burns out
        entity.setGlowingTag(true)
        level.addFreshEntity(entity)
        return entity
    }

    /** Called once a second: reveals enemies near any live flare to its owner's team. */
    fun tickFlares() {
        if (flares.isEmpty()) return
        val now = flares.firstOrNull()?.first?.gameTime ?: 0L
        flares.removeIf { (level, f) ->
            val expired = level.gameTime > f.expiresAt
            if (expired) {
                f.decor?.discard()
                level.sendParticles(
                    net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,
                    f.pos.x, f.pos.y + 0.3, f.pos.z, 12, 0.2, 0.2, 0.2, 0.01,
                )
            }
            expired
        }
        for ((level, flare) in flares) {
            // burning plume so the marker stays visible on the ground
            level.sendParticles(
                net.minecraft.core.particles.ParticleTypes.FLAME,
                flare.pos.x, flare.pos.y + 0.35, flare.pos.z, 6, 0.12, 0.18, 0.12, 0.01,
            )
            val instance = com.hhfps.common.match.MatchManager.instances().firstOrNull { it.level === level }
            val owner = level.server?.playerList?.getPlayer(flare.owner)
            val team = owner?.let { instance?.teamOf(it.uuid) }
            val markers = StringBuilder()
            for (other in level.players()) {
                if (other.uuid == flare.owner) continue
                if (instance != null && team != null && instance.teamOf(other.uuid) === team) continue
                if (other.position().distanceTo(flare.pos) > EquipmentRules.FLARE_REVEAL_RADIUS) continue
                markers.append(other.x).append('|').append(other.y).append('|').append(other.z).append("|heard\n")
            }
            if (markers.isEmpty()) continue
            val targets = level.players().filter { p ->
                instance == null || instance.teamOf(p.uuid) === team || p.uuid == flare.owner
            }
            for (p in targets) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                    p, com.hhfps.net.HhfpsPackets.RadarPayload(markers.toString().trimEnd('\n')),
                )
            }
        }
    }

    // ---- damage rules ----

    /** Returns the damage that should be applied (0 = cancelled). */
    fun modifyDamage(player: ServerPlayer, amount: Float, roll: Double, isBullet: Boolean): Float {
        val item = equipped(player) ?: return amount
        lastDamageAt[player.uuid] = player.level().gameTime
        // 8. 爆反装甲: 10% of hits are converted into healing of the same amount
        if (EquipmentRules.reactiveHeals(item, roll)) {
            player.heal(amount)
            HhfpsMod.LOGGER.info("reactive armor: {} converted a hit into healing", player.gameProfile.name)
            return 0f
        }
        // 11. 磁偏转装甲: dodge chance climbs with dodges, decays with hits
        if (item == "hhfps:mag_deflect") {
            val data = player.persistentData
            var chance = if (data.contains(DEFLECT_KEY)) data.getInt(DEFLECT_KEY) else EquipmentRules.DEFLECT_START
            if (EquipmentRules.shouldDeflect(item, chance, roll)) {
                chance = EquipmentRules.nextDeflectChance(chance, dodged = true)
                data.putInt(DEFLECT_KEY, chance)
                HhfpsMod.LOGGER.info("mag deflect: {} dodged (next {}%)", player.gameProfile.name, chance)
                return 0f
            }
            data.putInt(DEFLECT_KEY, EquipmentRules.nextDeflectChance(chance, dodged = false))
        }
        return amount
    }

    /** 2. 起搏器: lethal hit -> 2s self revive ending at 1 HP, once per loadout. */
    /**
     * 2. 战术体内起搏器: a lethal hit does not kill the wearer — they go down for
     * [EquipmentRules.DEFIB_REVIVE_SECONDS] seconds and get back up with 1 health.
     * Returns true when the incoming damage must be cancelled.
     */
    fun trySelfRevive(player: ServerPlayer, amount: Float): Boolean {
        val used = player.persistentData.getBoolean(DEFIB_KEY)
        if (!EquipmentRules.shouldEnterDowned(equipped(player), used)) return false
        if (amount < player.health) return false
        if (downedAt.containsKey(player.uuid)) return false
        player.persistentData.putBoolean(DEFIB_KEY, true)
        downedAt[player.uuid] = player.level().gameTime
        player.setHealth(EquipmentRules.DEFIB_DOWNED_HEALTH)
        val ticks = EquipmentRules.DEFIB_DOWNED_TICKS
        player.addEffect(MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 6))
        player.addEffect(MobEffectInstance(MobEffects.BLINDNESS, ticks, 0))
        player.addEffect(MobEffectInstance(MobEffects.WEAKNESS, ticks, 4))
        player.addEffect(MobEffectInstance(MobEffects.DIG_SLOWDOWN, ticks, 3))
        player.displayClientMessage(
            net.minecraft.network.chat.Component.literal("起搏器：倒地 ${EquipmentRules.DEFIB_REVIVE_SECONDS} 秒后自救"), true,
        )
        HhfpsMod.LOGGER.info("defibrillator: {} went down", player.gameProfile.name)
        return true
    }

    fun isDowned(player: ServerPlayer): Boolean = downedAt.containsKey(player.uuid)

    /** Called once per second: finishes the downed phase and hands back 1 health. */
    fun tickDowned() {
        if (downedAt.isEmpty()) return
        val done = downedAt.filter { (uuid, at) ->
            val level = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer()
                ?.playerList?.getPlayer(uuid)?.level()
            val now = level?.gameTime ?: return@filter false
            EquipmentRules.downedTicksLeft(at, now) <= 0
        }
        for (uuid in done.keys) {
            downedAt.remove(uuid)
            val player = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer()
                ?.playerList?.getPlayer(uuid) ?: continue
            if (!player.isAlive) continue
            player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN)
            player.removeEffect(MobEffects.BLINDNESS)
            player.removeEffect(MobEffects.WEAKNESS)
            player.removeEffect(MobEffects.DIG_SLOWDOWN)
            player.setHealth(EquipmentRules.DEFIB_HEALTH_AFTER)
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("起搏器：自救成功（1 血）"), true)
            HhfpsMod.LOGGER.info("defibrillator: {} got back up with 1 health", player.gameProfile.name)
        }
    }

    /** 3. 综合补给包: a kill refills health (and the magazine). */
    fun onKill(player: ServerPlayer) {
        if (equipped(player) != "hhfps:supply_pack") return
        player.setHealth(player.maxHealth)
        refillMagazine(player)
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("补给包：状态已补满"))
    }

    /** 9. 自爆冷罐: freeze + slow every enemy in a 5 block ring for 5s. */
    fun onDeath(player: ServerPlayer) {
        downedAt.remove(player.uuid)
        if (equipped(player) == "hhfps:blast_canister") {
            val level = player.level()
            for (other in level.players()) {
                if (other.uuid == player.uuid) continue
                if (other.position().distanceTo(player.position()) > EquipmentRules.CANISTER_RADIUS) continue
                other.addEffect(MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, EquipmentRules.CANISTER_FREEZE_SECONDS * 20, 4))
                other.addEffect(MobEffectInstance(MobEffects.DIG_SLOWDOWN, EquipmentRules.CANISTER_FREEZE_SECONDS * 20, 4))
            }
            (level as? ServerLevel)?.sendParticles(
                net.minecraft.core.particles.ParticleTypes.SNOWFLAKE,
                player.x, player.y + 0.6, player.z, 90,
                EquipmentRules.CANISTER_RADIUS / 2, 1.0, EquipmentRules.CANISTER_RADIUS / 2, 0.02,
            )
            HhfpsMod.LOGGER.info("blast canister: {} froze nearby enemies", player.gameProfile.name)
        }
        clearSpeedModifier(player)
        lastDamageAt.remove(player.uuid)
        rageLastHit.remove(player.uuid)
    }

    // ---- helpers ----

    private fun applySpeedModifier(player: ServerPlayer, multiplier: Double) {
        val attr = player.getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val id = net.minecraft.resources.ResourceLocation.parse(MOD_SPEED)
        val existing = attr.getModifier(id)
        val target = multiplier - 1.0
        if (existing == null) {
            attr.addTransientModifier(AttributeModifier(id, target, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL))
        } else if (kotlin.math.abs(existing.amount - target) > 1.0e-3) {
            attr.removeModifier(id)
            attr.addTransientModifier(AttributeModifier(id, target, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL))
        }
    }

    private fun clearSpeedModifier(player: ServerPlayer) {
        val attr = player.getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val id = net.minecraft.resources.ResourceLocation.parse(MOD_SPEED)
        if (attr.getModifier(id) != null) attr.removeModifier(id)
    }

    /** Refill the loaded magazine of every TaCZ gun in the hotbar (补给包 / 起司器). */
    private fun refillMagazine(player: ServerPlayer) {
        val inv = player.inventory
        for (slot in 0 until 9) {
            val stack = inv.getItem(slot)
            if (stack.isEmpty) continue
            com.hhfps.common.loadout.TaczBridge.refillGun(stack)
        }
    }

    fun isExplosion(source: net.minecraft.world.damagesource.DamageSource): Boolean =
        source.`is`(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)

    fun isBullet(source: net.minecraft.world.damagesource.DamageSource): Boolean {
        val direct = source.directEntity ?: source.entity ?: return false
        val id = BuiltInRegistries.ENTITY_TYPE.getKey(direct.type) ?: return false
        return id.path.contains("bullet")
    }

    fun displayName(id: String?): String = if (id == null) "无" else SpecialEquipment.displayNameOf(id)

    fun resetForNewLoadout(player: ServerPlayer) {
        downedAt.remove(player.uuid)
        player.persistentData.putBoolean(DEFIB_KEY, false)
        player.persistentData.remove(BATTERY_KEY)
        player.persistentData.remove(DEFLECT_KEY)
        clearSpeedModifier(player)
    }
}
