package com.hhfps.common.equipment

import com.hhfps.HhfpsMod
import com.hhfps.core.EquipmentRules
import com.hhfps.core.SpecialEquipment
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3

/**
 * Server-side effects of the equipped special item (P5 first batch). The numbers live in
 * [EquipmentRules] (unit-tested); this object only maps them onto events/attributes.
 *
 *  - 爆反装甲  reactive_armor : explosion damage reduced
 *  - 磁偏转    mag_deflect    : chance to fully deflect a bullet
 *  - 综合补给包 supply_pack   : heals after being out of combat for a few seconds
 *  - 静步鞋    silent_boots   : no footstep noise while sneaking + faster crouch-walk
 */
object SpecialEquipmentService {
    private const val EQUIP_KEY = "hhfps_special_equip"
    private const val SNEAK_MODIFIER_ID = "hhfps:silent_boots_sneak"
    private val lastDamageAt = HashMap<java.util.UUID, Long>()
    private val lastRageAt = HashMap<java.util.UUID, Long>()
    private val lastFlareAt = HashMap<java.util.UUID, Long>()
    private const val DEFIB_KEY = "hhfps_defib_used"

    fun equipped(player: ServerPlayer): String? =
        player.persistentData.getString(EQUIP_KEY).orEmpty().ifBlank { null }

    fun isEquipped(player: ServerPlayer, id: String): Boolean = equipped(player) == id

    /** Called from the server tick (once per second per relevant player). */
    fun tick(player: ServerPlayer, tick: Int) {
        val item = equipped(player)
        if (item == null) {
            clearSneakBoost(player)
            player.isSilent = false
            return
        }
        when (item) {
            "hhfps:supply_pack" -> {
                val last = lastDamageAt[player.uuid] ?: Long.MIN_VALUE
                val secondsSinceDamage = if (last == Long.MIN_VALUE) 999 else ((player.level().gameTime - last) / 20).toInt()
                val heal = EquipmentRules.supplyHeal(item, secondsSinceDamage, player.health, player.maxHealth)
                if (heal > 0f) player.heal(heal)
            }
            "hhfps:silent_boots" -> {
                player.isSilent = player.isShiftKeyDown
                applySneakBoost(player)
            }
            "hhfps:exoskeleton" -> {
                clearSneakBoost(player)
                player.isSilent = false
                applyExoskeleton(player)
            }
            "hhfps:hypersense_headset" -> {
                clearSneakBoost(player)
                player.isSilent = false
            }
            "hhfps:flare" -> {
                clearSneakBoost(player)
                player.isSilent = false
                tryFlarePing(player, tick)
            }
            else -> {
                clearSneakBoost(player)
                player.isSilent = false
            }
        }
        // 狂暴针剂 works independently of the equipped branch above
        tryRageSerum(player)
    }

    private fun applyExoskeleton(player: ServerPlayer) {
        val attr = player.getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val id = net.minecraft.resources.ResourceLocation.parse("hhfps:exoskeleton_speed")
        if (attr.getModifier(id) == null) {
            attr.addTransientModifier(
                AttributeModifier(id, EquipmentRules.movementSpeedBonus("hhfps:exoskeleton"), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
            )
        }
    }

    /** 狂暴针剂: below 40% health, once per minute, grant speed + strength for a few seconds. */
    private fun tryRageSerum(player: ServerPlayer) {
        val item = equipped(player) ?: return
        val last = lastRageAt[player.uuid] ?: Long.MIN_VALUE
        val seconds = if (last == Long.MIN_VALUE) 9999 else ((player.level().gameTime - last) / 20).toInt()
        if (!EquipmentRules.shouldTriggerRage(item, player.health, player.maxHealth, seconds)) return
        lastRageAt[player.uuid] = player.level().gameTime
        player.addEffect(net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, EquipmentRules.RAGE_DURATION_SECONDS * 20, 1))
        player.addEffect(net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, EquipmentRules.RAGE_DURATION_SECONDS * 20, 0))
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("狂暴针剂生效"))
        HhfpsMod.LOGGER.info("rage serum: {} triggered", player.gameProfile.name)
    }

    /** 信号弹: every 45s, reveal every enemy within 40 blocks to the team (sent as "heard" markers). */
    private fun tryFlarePing(player: ServerPlayer, tick: Int) {
        val last = lastFlareAt[player.uuid] ?: Long.MIN_VALUE
        val seconds = if (last == Long.MIN_VALUE) 9999 else ((player.level().gameTime - last) / 20).toInt()
        if (seconds < EquipmentRules.FLARE_PERIOD_SECONDS) return
        lastFlareAt[player.uuid] = player.level().gameTime
        val instance = com.hhfps.common.match.MatchManager.instanceOf(player)
        val team = instance?.teamOf(player)
        val level = player.level()
        val radius = EquipmentRules.FLARE_RADIUS
        val markers = StringBuilder()
        for (other in level.players()) {
            if (other.uuid == player.uuid) continue
            if (instance != null && instance.teamOf(other.uuid) === team) continue
            if (other.position().distanceTo(player.position()) > radius) continue

            markers.append(other.x).append('|').append(other.y).append('|').append(other.z).append("|heard\n")
        }
        if (markers.isNotEmpty()) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player,
                com.hhfps.net.HhfpsPackets.RadarPayload(markers.toString().trimEnd('\n')),
            )
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("信号弹：标记附近敌人"))
        }
    }

    /** 起搏器: survive one lethal hit, then it is spent until re-equipped. */
    fun tryDefibrillator(player: ServerPlayer, amount: Float): Boolean {
        if (equipped(player) != "hhfps:defibrillator") return false
        if (player.persistentData.getBoolean(DEFIB_KEY)) return false
        if (amount < player.health) return false
        player.persistentData.putBoolean(DEFIB_KEY, true)
        player.setHealth((player.maxHealth * EquipmentRules.DEFIB_HEAL_FRACTION).toFloat())
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("起搏器：你被电了回来"))
        HhfpsMod.LOGGER.info("defibrillator: {} survived a lethal hit", player.gameProfile.name)
        return true
    }

    /** 自爆冷罐: on death, drop a smoke screen and slow nearby enemies. */
    fun onDeath(player: ServerPlayer) {
        if (equipped(player) == "hhfps:blast_canister") {
            val level = player.level()
            val r = EquipmentRules.CANISTER_SMOKE_RADIUS
            for (other in level.players()) {
                if (other.uuid == player.uuid) continue
                if (other.distanceTo(player) <= r) {
                    other.addEffect(net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 100, 1))
                }
            }
            if (level is net.minecraft.server.level.ServerLevel) {
                level.sendParticles(
                    net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    player.x, player.y + 0.5, player.z, 120, r / 2, 1.2, r / 2, 0.02,
                )
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("自爆冷罐：冷气扩散"))
            HhfpsMod.LOGGER.info("blast canister: {} popped", player.gameProfile.name)
        }
        clearOnDeath(player)
    }

    /** Explosion reduction (爆反装甲). Returns the new damage amount. */
    fun modifyDamage(player: ServerPlayer, isExplosion: Boolean, isBullet: Boolean, amount: Float, roll: Double): Float {
        val item = equipped(player) ?: return amount
        lastDamageAt[player.uuid] = player.level().gameTime
        if (isExplosion) return EquipmentRules.explosionDamageAfter(item, amount)
        if (isBullet && EquipmentRules.shouldDeflectBullet(item, roll)) {
            HhfpsMod.LOGGER.info("mag deflect: {} deflected a bullet", player.gameProfile.name)
            return 0f
        }
        return amount
    }

    fun isExplosion(source: net.minecraft.world.damagesource.DamageSource): Boolean =
        source.`is`(DamageTypeTags.IS_EXPLOSION)

    fun isBullet(source: net.minecraft.world.damagesource.DamageSource): Boolean {
        val direct = source.directEntity ?: source.entity ?: return false
        val id = BuiltInRegistries.ENTITY_TYPE.getKey(direct.type)
        return id != null && id.path.contains("bullet")
    }

    fun clearOnDeath(player: ServerPlayer) {
        clearSneakBoost(player)
        player.isSilent = false
        lastDamageAt.remove(player.uuid)
    }

    private fun applySneakBoost(player: ServerPlayer) {
        val attr = player.getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val id = net.minecraft.resources.ResourceLocation.parse(SNEAK_MODIFIER_ID)
        val existing = attr.getModifier(id)
        if (!player.isShiftKeyDown) {
            if (existing != null) attr.removeModifier(id)
            return
        }
        val amount = EquipmentRules.sneakSpeedMultiplier(equipped(player)) - 1.0
        if (existing == null) {
            attr.addTransientModifier(
                AttributeModifier(id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
            )
        }
    }

    private fun clearSneakBoost(player: ServerPlayer) {
        val attr = player.getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val id = net.minecraft.resources.ResourceLocation.parse(SNEAK_MODIFIER_ID)
        if (attr.getModifier(id) != null) attr.removeModifier(id)
    }

    fun displayName(id: String?): String = if (id == null) "无" else SpecialEquipment.displayNameOf(id)

    /** Kept for future teleport/落点 checks; unused flag helper. */
    fun lookDirection(player: ServerPlayer): Vec3 = player.lookAngle
}
