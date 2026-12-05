package com.hhfps.common.loadout

import com.hhfps.core.GunSpec
import com.hhfps.core.GunSlots
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * Builds the item for a loadout slot from either source: a TaCZ gun (with attachments and optional
 * virtual ammo) or a 绿葡萄/lrtactical item (grenades, melee). Only registry lookups are used for the
 * latter, so no lrtactical classes are referenced and a missing pack simply yields nothing.
 */
object LoadoutItems {

    fun isRegistered(id: String): Boolean {
        if (GunSlots.isThrowableItem(id)) return hasItem("lrtactical:throwable")
        if (GunSlots.isMeleeItem(id)) return hasItem("lrtactical:melee")
        return hasItem(id)
    }

    private fun hasItem(id: String): Boolean {
        val rl = ResourceLocation.tryParse(id) ?: return false
        return BuiltInRegistries.ITEM.containsKey(rl)
    }

    /**
     * 绿葡萄 builds its gear as one base item plus a variant id in custom data
     * (`lrtactical:throwable` + `ThrowableId`, `lrtactical:melee` + `MeleeWeaponId`), exactly like the
     * mod's own smith-table recipes do.
     */
    private fun buildGreenGrape(variantId: String): ItemStack? {
        val (baseId, key) = when {
            GunSlots.isThrowableItem(variantId) -> "lrtactical:throwable" to "ThrowableId"
            GunSlots.isMeleeItem(variantId) -> "lrtactical:melee" to "MeleeWeaponId"
            else -> return null
        }
        val base = ResourceLocation.tryParse(baseId) ?: return null
        if (!BuiltInRegistries.ITEM.containsKey(base)) return null
        val stack = ItemStack(BuiltInRegistries.ITEM.get(base))
        if (stack.isEmpty) return null
        val tag = net.minecraft.nbt.CompoundTag()
        tag.putString(key, variantId)
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag))
        return stack
    }

    /** Throwable stacks: grenades are consumed, so hand out a small pile. */
    fun countFor(spec: GunSpec): Int = when {
        GunSlots.isThrowableItem(spec.gunId) -> 4
        GunSlots.isMeleeItem(spec.gunId) -> 1
        else -> 1
    }

    fun build(spec: GunSpec, virtualAmmo: Boolean, virtualAmmoAmount: Int): ItemStack? {
        if (TaczBridge.isGun(spec.gunId)) {
            val stack = TaczBridge.buildGun(spec) ?: return null
            if (virtualAmmo) TaczBridge.setVirtualAmmo(stack, virtualAmmoAmount)
            return stack
        }
        // 绿葡萄 gear (throwables / melee): base item + variant id in custom data
        buildGreenGrape(spec.gunId)?.let { return it.copyWithCount(countFor(spec).coerceAtLeast(1)) }
        // any other plain registry item
        val rl = ResourceLocation.tryParse(spec.gunId) ?: return null
        if (!BuiltInRegistries.ITEM.containsKey(rl)) return null
        val stack = ItemStack(BuiltInRegistries.ITEM.get(rl))
        if (stack.isEmpty) return null
        return stack.copyWithCount(countFor(spec).coerceAtLeast(1))
    }

    /** Display name for any loadout item id (works for TaCZ guns and registry items alike). */
    fun displayName(id: String): String {
        buildGreenGrape(id)?.let { return it.hoverName.string }
        val rl = ResourceLocation.tryParse(id) ?: return id
        if (!BuiltInRegistries.ITEM.containsKey(rl)) return id.substringAfter(':')
        return net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(rl)).hoverName.string
    }
}
