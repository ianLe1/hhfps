package com.hhfps.client.refit

import com.hhfps.core.GunSpec
import com.hhfps.core.LoadoutCodec
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/**
 * Client-side "virtual gun" context that lets TaCZ's own GunRefitScreen run in the **main menu**
 * (no LocalPlayer, no connection).
 *
 * How it works:
 *  - mixins return [stack] from `LocalPlayer#getMainHandItem` and [fakeInventory] from
 *    `LocalPlayer#getInventory`, so the screen renders and offers every attachment as if it were in
 *    the player's inventory;
 *  - the screen's install/uninstall packets are captured by [recordIntent] and cancelled, and the
 *    change is applied to [stack] locally;
 *  - on close we read the attachments back into the loadout and persist them.
 */
object VirtualRefit {
    @Volatile
    private var active = false

    @Volatile
    private var stack: ItemStack = ItemStack.EMPTY

    private var fakeInventory: Inventory? = null
    private var applied: GunSpec? = null
    private var slotKey: String = "primary"

    // captured from the intercepted packets
    @Volatile
    var pendingRefitInvSlot: Int = -1
    @Volatile
    var pendingUnloadType: String? = null

    fun isActive(): Boolean = active
    fun currentStack(): ItemStack? = if (active && !stack.isEmpty) stack else null

    fun inventory(): Inventory? {
        if (!active) return null
        fakeInventory?.let { return it }
        val mc = Minecraft.getInstance()
        val inv = Inventory(mc.player ?: return null)
        val attIdx = com.hhfps.core.AttachmentTypes.NAMES
        attIdx.forEachIndexed { i, type -> inv.setItem(i, ItemStack.EMPTY) }
        fakeInventory = inv
        return inv
    }

    /** Open TaCZ's refit screen for the loadout's slot, purely client side. */
    fun open(slot: String, gunId: String, attachments: Map<String, String>): Boolean {
        val built = com.hhfps.common.loadout.TaczBridge.buildGunLoose(GunSpec(gunId, attachments))
            ?: com.hhfps.common.loadout.TaczBridge.buildGun(GunSpec(gunId, attachments))
        if (built == null) return false
        active = true
        stack = built
        com.hhfps.client.refit.RefitSession.beginWith(built, 0, gunId, attachments)
        slotKey = slot
        applied = GunSpec(gunId, attachments)
        pendingRefitInvSlot = -1
        pendingUnloadType = null
        net.minecraft.client.Minecraft.getInstance().setScreen(com.tacz.guns.client.gui.GunRefitScreen())
        com.hhfps.HhfpsMod.LOGGER.info("virtual refit opened for {} ({} attachments)", gunId, attachments.size)
        return true
    }

    /** Called from the intercepted ClientMessageRefitGun constructor. */
    fun recordRefit(invSlot: Int) {
        if (active) pendingRefitInvSlot = invSlot
    }

    /** Called from the intercepted ClientMessageUnloadAttachment constructor. */
    fun recordUnload(typeName: String?) {
        if (active) pendingUnloadType = typeName
    }

    /**
     * Apply a captured intent to the virtual stack. Returns the new attachment map or null when the
     * intent could not be resolved (then nothing changes).
     */
    fun applyPending(): Map<String, String>? {
        if (!active) return null
        val spec = applied ?: return null
        val atts = spec.attachments.toMutableMap()
        val gunStack = stack
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(gunStack) ?: return null

        pendingUnloadType?.let { type ->
            val enum = com.hhfps.common.loadout.TaczImpl.ATTACHMENT_TYPES.firstOrNull { it.first == type }?.second
            if (enum != null) {
                com.tacz.guns.api.item.nbt.GunItemDataAccessor::class.java // no-op reference to keep import
                runCatching { gun.setAttachmentTag(gunStack, enum, net.minecraft.nbt.CompoundTag()) }
                atts.remove(type)
            }
            pendingUnloadType = null
            applied = spec.copy(attachments = atts)
            return atts
        }

        val invSlot = pendingRefitInvSlot
        if (invSlot >= 0) {
            pendingRefitInvSlot = -1
            val entry = resolveAttachment(invSlot) ?: return null
            val enum = com.hhfps.common.loadout.TaczImpl.ATTACHMENT_TYPES
                .firstOrNull { it.first == entry.second }?.second ?: return null
            val attStack = com.tacz.guns.api.item.builder.AttachmentItemBuilder.create()
                .setId(net.minecraft.resources.ResourceLocation.parse(entry.first))
                .build() ?: return null
            runCatching { gun.installAttachment(null, gunStack, attStack) }
            atts[entry.second] = entry.first
            applied = spec.copy(attachments = atts)
            return atts
        }
        return null
    }

    /** attachmentId + typeName for a fake-inventory slot (slots are filled from the bundled table). */
    private fun resolveAttachment(invSlot: Int): Pair<String, String>? {
        val spec = applied ?: return null
        val table = com.hhfps.common.loadout.BundledCatalog.attachments(spec.gunId)
        return table.getOrNull(invSlot)
    }

    /** Applies whatever packet the screen tried to send (called from the packet mixin). */
    @JvmStatic
    fun applyCaptured() {
        val result = applyPending()
        if (result != null) {
            com.hhfps.HhfpsMod.LOGGER.info("virtual refit applied, now {} attachments", result.size)
        }
    }

    fun close(): Pair<String, Map<String, String>>? {
        val spec = applied ?: return null
        active = false
        applied = null
        fakeInventory = null
        stack = ItemStack.EMPTY
        com.hhfps.client.refit.RefitSession.end()
        return slotKey to spec.attachments
    }
}
