package com.hhfps.registry

import com.hhfps.HhfpsConstants
import net.minecraft.core.registries.Registries
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.RangedAttribute
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import java.util.function.Supplier

/**
 * Player attributes owned by HHFPS. All gameplay buffs/debuffs that need to be visible to
 * both sides go through synced attributes so the client HUD never trusts client state.
 */
object HhfpsAttributes {
    private val ATTRIBUTES: DeferredRegister<Attribute> =
        DeferredRegister.create(Registries.ATTRIBUTE, HhfpsConstants.MOD_ID)

    /**
     * Tactical exoskeleton battery (0..max). Max is 5x the ParCool stamina ceiling
     * (see docs/schemas.md "Exoskeleton"). Synced to the client for the HUD.
     */
    @JvmField
    val EXO_BATTERY: DeferredHolder<Attribute, Attribute> = ATTRIBUTES.register(
        "exo_battery",
        Supplier { RangedAttribute("attribute.hhfps.exo_battery", 500.0, 0.0, 5000.0).setSyncable(true) },
    )

    /**
     * Magnetic deflection dodge chance, percent. Starts at 30 (per spec answer 2.6.11),
     * clamped to [1, 99].
     */
    @JvmField
    val MAG_DEFLECT: DeferredHolder<Attribute, Attribute> = ATTRIBUTES.register(
        "mag_deflect",
        Supplier { RangedAttribute("attribute.hhfps.mag_deflect", 30.0, 1.0, 99.0).setSyncable(true) },
    )

    fun register(bus: IEventBus) = ATTRIBUTES.register(bus)
}
