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
    private val slideDeceleration: Holder<Attribute>? by lazy { attribute("slide_down_deceleration") }

    private val BOOST_ID: ResourceLocation =
        ResourceLocation.fromNamespaceAndPath("hhfps", "rage_stamina_recovery")
    private val SLIDE_ID: ResourceLocation =
        ResourceLocation.fromNamespaceAndPath("hhfps", "exo_slide_distance")

    private fun attribute(path: String): Holder<Attribute>? = try {
        BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID, path))
            .orElse(null)
    } catch (t: Throwable) {
        null
    }

    /** The player's stamina ceiling (ParCool attribute), or null when ParCool is not installed. */
    fun staminaMax(player: Player): Double? =
        maxStamina?.let { attr -> runCatching { player.getAttributeValue(attr) }.getOrNull() }

    /**
     * Reflection handles resolved once: the exoskeleton refunds stamina every tick, so a
     * `Class.forName` + `getMethod` per call would sit on the server tick path.
     */
    private class StaminaApi(
        val readable: java.lang.reflect.Method,
        val value: java.lang.reflect.Method,
        val setValue: java.lang.reflect.Method?,
        val setDirty: java.lang.reflect.Method?,
        val exhausted: java.lang.reflect.Method?,
    )

    /** Built lazily on first use with a real player, cached afterwards. */
    @Volatile
    private var api: StaminaApi? = null

    private fun apiFor(player: Player): StaminaApi? {
        api?.let { return it }
        synchronized(this) {
            api?.let { return it }
            val built = runCatching {
                val cls = Class.forName("com.alrex.parcool.api.stamina.IReadableStamina")
                val readable = cls.getMethod("get", Player::class.java)
                val handle = readable.invoke(null, player) ?: return@runCatching null
                val impl = handle.javaClass
                StaminaApi(
                    readable = readable,
                    value = impl.getMethod("value"),
                    setValue = impl.methods.firstOrNull {
                        it.name == "setValue" && it.parameterCount == 1 &&
                            it.parameterTypes[0] == Double::class.javaPrimitiveType
                    },
                    setDirty = impl.methods.firstOrNull { it.name == "setDirty" && it.parameterCount == 0 },
                    exhausted = impl.methods.firstOrNull { it.name == "isExhausted" && it.parameterCount == 0 },
                )
            }.getOrNull()
            // ParCool 的内部实现类可能是包私有的，用反射调用前先开个口子
            built?.let { safe ->
                listOfNotNull(safe.value, safe.setValue, safe.setDirty, safe.exhausted).forEach {
                    runCatching { it.isAccessible = true }
                }
            }
            api = built
            return built
        }
    }

    private fun handle(player: Player): Any? {
        val a = apiFor(player) ?: return null
        return runCatching { a.readable.invoke(null, player) }.getOrNull()
    }

    /** Current stamina and the exhausted flag, read through ParCool's own API by reflection. */
    fun staminaState(player: Player): Pair<Double, Boolean>? = try {
        val a = apiFor(player) ?: return null
        val h = handle(player) ?: return null
        val value = a.value.invoke(h) as Double
        val exhausted = a.exhausted?.invoke(h) as? Boolean ?: false
        value to exhausted
    } catch (t: Throwable) {
        null
    }

    /** Current stamina only — the hot path used by the exoskeleton refund. */
    fun staminaValue(player: Player): Double? = try {
        val a = apiFor(player) ?: return null
        val h = handle(player) ?: return null
        a.value.invoke(h) as Double
    } catch (t: Throwable) {
        null
    }

    /**
     * Exoskeleton: "电量 = 5x 体力上限" means the battery pays for parkour, not the player's stamina.
     *
     * ParCool has no "stamina is free while X" switch, so the honest equivalent is to put the stamina
     * back after it was spent — the caller then charges the battery for the difference. `setValue` /
     * `setDirty` live on ParCool's `AbstractLocalStamina`, hence the reflective lookup.
     */
    fun refillStamina(player: Player, target: Double): Boolean = try {
        val a = apiFor(player) ?: return false
        val setter = a.setValue ?: return false
        val h = handle(player) ?: return false
        setter.invoke(h, target)
        a.setDirty?.invoke(h)
        true
    } catch (t: Throwable) {
        false
    }

    /**
     * Rage serum: +50% stamina recovery, as a transient modifier on ParCool's recovery attribute.
     * Nothing happens when ParCool is missing.
     */
    fun setRecoveryBoost(player: Player, active: Boolean) {
        apply(player, staminaRecovery, BOOST_ID, 0.5, active, "recovery")
    }

    /**
     * Exoskeleton: the spec asks for "翻滚/滑铲距离 +100%".
     *
     * ParCool exposes no dodge/slide *distance* attribute; the honest lever it does expose is
     * `parcool:slide_down_deceleration` — halving the deceleration makes a slide carry about twice
     * as far. Dodge distance is not exposed at all and would need a mixin into the action itself
     * (documented as a known gap in docs/known-issues.md).
     */
    fun setSlideDistanceBoost(player: Player, active: Boolean) {
        apply(
            player, slideDeceleration, SLIDE_ID,
            com.hhfps.core.EquipmentRules.EXO_SLIDE_DECELERATION_MULTIPLIER, active, "slide",
        )
    }

    private fun apply(
        player: Player,
        holder: Holder<Attribute>?,
        id: ResourceLocation,
        amount: Double,
        active: Boolean,
        tag: String,
    ) {
        val attr = holder ?: return
        runCatching {
            val instance = player.getAttribute(attr) ?: return
            val existing = instance.getModifier(id)
            if (active && existing == null) {
                instance.addTransientModifier(
                    AttributeModifier(id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                )
            } else if (!active && existing != null) {
                instance.removeModifier(id)
            }
        }.onFailure { HhfpsMod.LOGGER.debug("parkour: {} modifier failed: {}", tag, it.message) }
    }
}
