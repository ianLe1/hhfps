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

    @Volatile
    private var reopening = false

    fun isReopening(): Boolean = reopening

    /**
     * TaCZ only builds its attachment widgets on open, so a change is shown by reopening the screen
     * with the same (virtual) gun stack in place. The session stays alive across the swap.
     */
    fun reopen() {
        val mc = net.minecraft.client.Minecraft.getInstance()
        if (mc.screen?.javaClass?.name != "com.tacz.guns.client.gui.GunRefitScreen") return
        reopening = true
        runCatching {
            mc.setScreen(com.tacz.guns.client.gui.GunRefitScreen())
        }.onFailure { com.hhfps.HhfpsMod.LOGGER.warn("refit reopen failed: {}", it.toString()) }
        reopening = false
    }

    /** Attachments of the gun currently open in the refit screen (live, as TaCZ edits it). */
    fun currentSpec(): GunSpec? = if (active) GunSpec(com.hhfps.client.refit.RefitSession.gunId, com.hhfps.client.refit.RefitSession.currentAttachments()) else null

    /** Replace the whole attachment map on the virtual stack (used by the preset buttons). */
    fun applyAttachments(attachments: Map<String, String>): Boolean {
        if (!active) return false
        val ok = com.hhfps.client.refit.RefitSession.applyAttachments(attachments)
        if (ok) applied = GunSpec(com.hhfps.client.refit.RefitSession.gunId, attachments)
        return ok
    }
    fun currentStack(): ItemStack? = if (active && !stack.isEmpty) stack else null

    fun inventory(): Inventory? {
        if (!active) return null
        // the candidate list lives in the refit session; this placeholder is only a last resort
        com.hhfps.client.refit.RefitSession.inventoryFor(Minecraft.getInstance().player)?.let { return it }
        fakeInventory?.let { return it }
        val mc = Minecraft.getInstance()
        val inv = Inventory(mc.player ?: return null)
        fakeInventory = inv
        return inv
    }

    /** Open TaCZ's refit screen for the loadout's slot, purely client side. */
    fun open(slot: String, gunId: String, startAttachments: Map<String, String>): Boolean {
        // the saved per-gun configuration is the fallback: the refit screen must never open empty
        // just because the loadout copy lost its attachments somewhere along the way
        val attachments = if (startAttachments.isEmpty()) {
            val remembered = com.hhfps.client.loadout.GunPresetStore.attachmentsOf(gunId)
            if (remembered.isNotEmpty()) {
                com.hhfps.HhfpsMod.LOGGER.info("refit: slot {} had no attachments, restoring {} remembered ones", slot, remembered.size)
            }
            remembered
        } else {
            startAttachments
        }
        // only ids TaCZ actually knows may be written into the stack, otherwise the whole build fails
        val safe = attachments.filter { (_, id) ->
            runCatching { com.hhfps.common.loadout.TaczBridge.isAttachment(id) }.getOrDefault(false)
        }
        var built = com.hhfps.common.loadout.TaczBridge.buildGunLoose(GunSpec(gunId, safe))
            ?: com.hhfps.common.loadout.TaczBridge.buildGun(GunSpec(gunId, safe))
        if (built == null && safe.isNotEmpty()) {
            com.hhfps.HhfpsMod.LOGGER.warn("virtual refit: {} rejected its attachments {}, retrying bare", gunId, safe)
            built = com.hhfps.common.loadout.TaczBridge.buildGunLoose(GunSpec(gunId, emptyMap()))
                ?: com.hhfps.common.loadout.TaczBridge.buildGun(GunSpec(gunId, emptyMap()))
        }
        if (built == null) {
            com.hhfps.HhfpsMod.LOGGER.warn("virtual refit: cannot build {} (TaCZ data missing)", gunId)
            return false
        }
        active = true
        stack = built
        com.hhfps.client.refit.RefitSession.beginWith(built, 0, gunId, safe)
        com.hhfps.client.refit.RefitSession.beginContext(slot, Minecraft.getInstance().screen)
        slotKey = slot
        applied = GunSpec(gunId, safe)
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
                val provider = com.hhfps.client.refit.RefitSession.provider()
                if (provider != null) {
                    runCatching { gun.unloadAttachment(provider, gunStack, enum) }
                        .onFailure { com.hhfps.HhfpsMod.LOGGER.warn("virtual refit: unload failed: {}", it.toString()) }
                } else {
                    runCatching { gun.setAttachmentTag(gunStack, enum, net.minecraft.nbt.CompoundTag()) }
                }
                atts.remove(type)
            }
            pendingUnloadType = null
            applied = spec.copy(attachments = atts)
            com.hhfps.client.refit.RefitSession.noteAttachments(atts)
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
            val provider = com.hhfps.client.refit.RefitSession.provider()
            if (provider == null) {
                com.hhfps.HhfpsMod.LOGGER.warn("virtual refit: no registry access yet, keeping the change in the session map")
            } else {
                runCatching { gun.installAttachment(provider, gunStack, attStack) }
                    .onFailure { com.hhfps.HhfpsMod.LOGGER.warn("virtual refit: install failed: {}", it.toString()) }
            }
            atts[entry.second] = entry.first
            applied = spec.copy(attachments = atts)
            com.hhfps.client.refit.RefitSession.noteAttachments(atts)
            return atts
        }
        return null
    }

    /**
     * attachmentId + typeName for a slot of the candidate inventory TaCZ's screen is showing.
     * The inventory is [RefitSession]'s: slots 0-8 are the gun row, 9+ are the candidate stacks.
     */
    private fun resolveAttachment(invSlot: Int): Pair<String, String>? {
        val inv = com.hhfps.client.refit.RefitSession.inventoryFor(net.minecraft.client.Minecraft.getInstance().player)
            ?: return null
        val stack = inv.getItem(invSlot)
        if (stack.isEmpty) return null
        val attachment = com.tacz.guns.api.item.IAttachment.getIAttachmentOrNull(stack) ?: return null
        val id = attachment.getAttachmentId(stack).toString()
        val type = attachment.getType(stack)?.serializedName ?: return null
        return id to type
    }

    /** Applies whatever packet the screen tried to send (called from the packet mixin). */
    @JvmStatic
    fun applyCaptured() {
        val result = applyPending()
        if (result != null) {
            com.hhfps.HhfpsMod.LOGGER.info("virtual refit applied, now {} attachments", result.size)
            // TaCZ caches the attachment stacks inside its widgets: rebuild so the click shows up
            com.hhfps.client.refit.RefitOverlay.refreshScreen()
        }
    }

    fun close(): Pair<String, Map<String, String>>? {
        val spec = applied ?: return null
        // the stack is the source of truth: the overlay buttons may have rewritten it
        val live = com.hhfps.client.refit.RefitSession.currentAttachments()
        active = false
        applied = null
        fakeInventory = null
        stack = ItemStack.EMPTY
        com.hhfps.client.refit.RefitSession.end()
        return slotKey to live
    }
}
