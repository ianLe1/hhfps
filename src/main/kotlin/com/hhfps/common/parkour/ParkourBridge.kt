package com.hhfps.common.parkour

import com.hhfps.HhfpsMod
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.core.Holder
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.player.Player

/**
 * Soft bridge to ParCool (the parkour mod), by registry id and reflection only.
 *
 * HHFPS must still load and behave when ParCool is absent, so nothing here is a hard dependency:
 * every lookup is nullable and every failure is swallowed.
 */
object ParkourBridge {
    private const val MOD_ID = "parcool"

    private val maxStamina: Holder<Attribute>? by lazy { attribute("max_stamina") }
    private val staminaRecovery: Holder<Attribute>? by lazy { attribute("stamina_recovery") }

    private val BOOST_ID: ResourceLocation =
        ResourceLocation.fromNamespaceAndPath("hhfps", "rage_stamina_recovery")

    private fun attribute(path: String): Holder<Attribute>? = try {
        BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID, path))
            .orElse(null)
    } catch (t: Throwable) {
        null
    }

    /** The player's stamina ceiling (ParCool attribute), or null when ParCool is not installed. */
    fun staminaMax(player: Player): Double? =
        maxStamina?.let { attr -> runCatching { player.getAttributeValue(attr) }.getOrNull() }

    /** Current stamina and the exhausted flag, read through ParCool's own API by reflection. */
    fun staminaState(player: Player): Pair<Double, Boolean>? = try {
        val api = Class.forName("com.alrex.parcool.api.stamina.IReadableStamina")
        val readable = api.getMethod("get", Player::class.java).invoke(null, player) ?: return null
        val value = readable.javaClass.getMethod("value").invoke(readable) as Double
        val exhausted = readable.javaClass.getMethod("isExhausted").invoke(readable) as Boolean
        value to exhausted
    } catch (t: Throwable) {
        null
    }

    /**
     * Rage serum: +50% stamina recovery, as a transient modifier on ParCool's recovery attribute.
     * Nothing happens when ParCool is missing.
     */
    fun setRecoveryBoost(player: Player, active: Boolean) {
        val attr = staminaRecovery ?: return
        runCatching {
            val instance = player.getAttribute(attr) ?: return
            val existing = instance.getModifier(BOOST_ID)
            if (active && existing == null) {
                instance.addTransientModifier(
                    AttributeModifier(BOOST_ID, 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                )
            } else if (!active && existing != null) {
                instance.removeModifier(BOOST_ID)
            }
        }.onFailure { HhfpsMod.LOGGER.debug("parkour: recovery modifier failed: {}", it.message) }
    }
}
