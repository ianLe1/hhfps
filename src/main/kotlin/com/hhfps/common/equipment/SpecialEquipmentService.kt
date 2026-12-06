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
            else -> {
                clearSneakBoost(player)
                player.isSilent = false
            }
        }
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
