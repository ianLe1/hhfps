package com.hhfps.client.refit

import com.hhfps.HhfpsMod
import com.hhfps.core.GunSpec
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/**
 * Client-side refit session: owns the candidate inventory handed to TaCZ's refit screen.
 *
 * Candidates come from TaCZ itself (`IGun.allowAttachment` over every known attachment); when the
 * client has no gun index yet (main menu, offline) the bundled snapshot is used, so the list is
 * always complete.
 */
object RefitSession {
    @Volatile
    private var inventory: RefitInventory? = null

    @Volatile
    var gunId: String = ""
        private set

    @Volatile
    var startAttachments: Map<String, String> = emptyMap()
        private set

    fun isActive(): Boolean = inventory != null

    /** Inventory the refit screen should use instead of the player's real one. */
    fun inventoryFor(player: LocalPlayer?): Inventory? = inventory

    fun begin(gunStack: ItemStack, gunSlot: Int): Boolean {
        val spec = com.hhfps.common.loadout.TaczBridge.specOf(gunStack)
        return beginWith(gunStack, gunSlot, spec?.gunId ?: return false, spec.attachments)
    }

    /** Start a session with an explicitly known gun id (offline stacks may not round-trip through TACZ). */
    fun beginWith(gunStack: ItemStack, gunSlot: Int, gunId: String, startAtts: Map<String, String>): Boolean {
        val id = gunId
        startAttachments = startAtts
        val candidates = candidatesFor(id)
        inventory = RefitInventory(Minecraft.getInstance().player, gunSlot.coerceIn(0, 8), gunStack, candidates.toMutableList())
        this.gunId = id
        HhfpsMod.LOGGER.info("refit session: {} with {} candidates", id, candidates.size)
        return true
    }

    fun end(): Pair<String, Map<String, String>>? {
        val inv = inventory ?: return null
        inventory = null
        val spec = inv.gunSpec()
            ?: com.hhfps.common.loadout.TaczBridge.specOf(inv.getItem(inv.selected))
            ?: return gunId to startAttachments
        return gunId to spec.attachments
    }

    /** attachment item stacks this gun can accept (TaCZ first, bundled snapshot as fallback). */
    private fun candidatesFor(gunId: String): List<ItemStack> {
        val loose = com.hhfps.common.loadout.TaczBridge.allowedAttachmentsLoose(gunId)
        if (loose.isNotEmpty()) return loose
        return com.hhfps.common.loadout.BundledCatalog.attachments(gunId).mapNotNull { (attId, _) ->
            com.hhfps.common.loadout.TaczBridge.buildAttachment(attId)
        }
    }
}
