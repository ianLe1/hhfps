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

    /** Loadout slot being refitted ("primary"/"secondary"/...), empty when it came from the world. */
    @Volatile
    var slotKey: String = ""
        private set

    /** Screen to return to when TaCZ's screen closes (the loadout screen when opened from there). */
    @Volatile
    var parent: net.minecraft.client.gui.screens.Screen? = null
        private set

    /** The gun stack TaCZ's screen is editing. */
    @Volatile
    private var gunStack: ItemStack = ItemStack.EMPTY

    fun currentStack(): ItemStack = gunStack

    fun currentGunId(): String? = gunId.takeIf { it.isNotBlank() }

    /** Authoritative attachment map (the stack's NBT is not always readable/writable offline). */
    @Volatile
    private var liveAttachments: Map<String, String> = emptyMap()

    fun noteAttachments(attachments: Map<String, String>) {
        liveAttachments = attachments
    }

    /** Registry access TaCZ needs when installing attachments. */
    fun provider(): net.minecraft.core.HolderLookup.Provider? =
        Minecraft.getInstance().level?.registryAccess()

    /** Live attachment map: the stack if it reads back, otherwise what we installed ourselves. */
    fun currentAttachments(): Map<String, String> {
        val fromStack = runCatching { com.hhfps.common.loadout.TaczBridge.specOf(gunStack)?.attachments }
            .getOrNull()
        return if (!fromStack.isNullOrEmpty()) fromStack else liveAttachments.ifEmpty { startAttachments }
    }

    fun isActive(): Boolean = inventory != null

    /** Inventory the refit screen should use instead of the player's real one. */
    fun inventoryFor(@Suppress("UNUSED_PARAMETER") player: LocalPlayer?): Inventory? = inventory

    fun begin(gunStack: ItemStack, gunSlot: Int): Boolean {
        val spec = com.hhfps.common.loadout.TaczBridge.specOf(gunStack)
        return beginWith(gunStack, gunSlot, spec?.gunId ?: return false, spec.attachments)
    }

    /** Start a session with an explicitly known gun id (offline stacks may not round-trip through TACZ). */
    fun beginWith(gunStack: ItemStack, gunSlot: Int, gunId: String, startAtts: Map<String, String>): Boolean {
        val id = gunId
        startAttachments = startAtts
        liveAttachments = startAtts
        val candidates = candidatesFor(id)
        this.gunStack = gunStack
        inventory = RefitInventory(Minecraft.getInstance().player, gunSlot.coerceIn(0, 8), gunStack, candidates.toMutableList())
        this.gunId = id
        val inStack = runCatching { com.hhfps.common.loadout.TaczBridge.specOf(gunStack)?.attachments }
            .getOrNull().orEmpty()
        HhfpsMod.LOGGER.info(
            "refit session: {} with {} candidates; gun starts with {}/{} attachments readable from its NBT ({})",
            id, candidates.size, inStack.size, startAtts.size, inStack,
        )
        return true
    }

    /**
     * Replace the whole attachment map on the gun stack TaCZ's screen is editing.
     * Clears first (so slots not in [attachments] get emptied), then installs the requested ones.
     */
    fun applyAttachments(attachments: Map<String, String>): Boolean {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(gunStack) ?: return false
        val types = com.hhfps.common.loadout.TaczImpl.ATTACHMENT_TYPES
        runCatching {
            types.forEach { (name, enum) ->
                if (attachments[name] == null) gun.setAttachmentTag(gunStack, enum, net.minecraft.nbt.CompoundTag())
            }
            val provider = provider()
            attachments.forEach { (name, attId) ->
                val enum = types.firstOrNull { it.first == name }?.second ?: return@forEach
                val attStack = com.tacz.guns.api.item.builder.AttachmentItemBuilder.create()
                    .setId(net.minecraft.resources.ResourceLocation.parse(attId))
                    .build() ?: return@forEach
                if (provider != null) gun.installAttachment(provider, gunStack, attStack)
            }
        }.onFailure { HhfpsMod.LOGGER.warn("refit: apply attachments failed: {}", it.toString()) }
        liveAttachments = attachments
        return true
    }

    fun beginContext(slot: String, parentScreen: net.minecraft.client.gui.screens.Screen?) {
        slotKey = slot
        parent = parentScreen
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
