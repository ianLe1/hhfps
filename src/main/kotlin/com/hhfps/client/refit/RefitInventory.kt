package com.hhfps.client.refit

import com.hhfps.core.GunSpec
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack

/**
 * Virtual inventory fed to TaCZ's GunRefitScreen (port of codPattern's `AttachmentRefitInventory`):
 * hotbar slots 0..8 hold an empty row with the gun in [gunSlot], and every slot from 9 on holds one
 * attachment candidate this gun accepts. That is what makes the refit screen list **all** legal
 * attachments instead of only what the player happens to carry.
 */
class RefitInventory(
    player: Player?,
    private val gunSlot: Int,
    private var gunStack: ItemStack,
    private val candidates: MutableList<ItemStack>,
) : Inventory(player) {
    companion object {
        const val HOTBAR = 9
    }

    init {
        selected = gunSlot.coerceIn(0, HOTBAR - 1)
    }

    override fun getContainerSize(): Int = HOTBAR + candidates.size

    override fun isEmpty(): Boolean = gunStack.isEmpty && candidates.all { it.isEmpty }

    override fun getItem(slot: Int): ItemStack {
        if (slot == gunSlot) return gunStack
        if (slot in 0 until HOTBAR) return ItemStack.EMPTY
        val idx = slot - HOTBAR
        return candidates.getOrNull(idx) ?: ItemStack.EMPTY
    }

    override fun removeItem(slot: Int, amount: Int): ItemStack {
        val stack = getItem(slot)
        if (stack.isEmpty) return ItemStack.EMPTY
        if (slot >= HOTBAR) {
            val idx = slot - HOTBAR
            if (idx < candidates.size) candidates.removeAt(idx)
            return stack
        }
        return ItemStack.EMPTY
    }

    override fun removeItemNoUpdate(slot: Int): ItemStack = ItemStack.EMPTY

    override fun setItem(slot: Int, stack: ItemStack) {
        if (slot == gunSlot) {
            // TaCZ's unload path writes the removed attachment here; keep the gun in place
            val isGun = !stack.isEmpty && com.tacz.guns.api.item.IGun.getIGunOrNull(stack) != null
            if (isGun || stack.isEmpty) {
                if (!stack.isEmpty) gunStack = stack
            } else {
                com.hhfps.HhfpsMod.LOGGER.info(
                    "refit inventory: ignored non-gun write into the gun slot ({})",
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.item),
                )
            }
            return
        }
        if (slot < HOTBAR) return
        val idx = slot - HOTBAR
        if (idx < candidates.size) {
            if (stack.isEmpty) candidates.removeAt(idx) else candidates[idx] = stack
        }
    }

    override fun setChanged() {}

    override fun stillValid(player: Player): Boolean = true

    override fun clearContent() {}

    fun gunSpec(): GunSpec? = com.hhfps.common.loadout.TaczBridge.specOf(gunStack)
}
