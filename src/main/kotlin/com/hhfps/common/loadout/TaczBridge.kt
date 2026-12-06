package com.hhfps.common.loadout

import com.hhfps.core.GunSpec
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.ModList

/**
 * Safe facade over TaCZ: every entry point is guarded, so the mod keeps working when TaCZ is not
 * installed (loadout slots simply give nothing and the UI shows "未检测到 TaCZ").
 */
object TaczBridge {
    const val MOD_ID = "tacz"

    val available: Boolean get() = ModList.get().isLoaded(MOD_ID)

    /** (id, type, langKey) for every gun the server knows. Empty when TaCZ is absent. */
    fun gunCatalog(): List<Triple<String, String, String>> =
        if (!available) emptyList() else runCatching { TaczImpl.gunCatalog() }.getOrDefault(emptyList())

    fun gunIds(): List<String> = if (!available) emptyList() else runCatching { TaczImpl.gunIds() }.getOrDefault(emptyList())

    fun isGun(id: String): Boolean = available && runCatching { TaczImpl.isGun(id) }.getOrDefault(false)

    fun isAttachment(id: String): Boolean = available && runCatching { TaczImpl.isAttachment(id) }.getOrDefault(false)

    /** Ready-made attachment stacks the gun accepts (refit screen candidate list). */
    fun allowedAttachmentsLoose(gunId: String): List<ItemStack> =
        if (!available) emptyList() else runCatching { TaczImpl.allowedAttachmentStacks(gunId) }.getOrDefault(emptyList())

    fun buildAttachment(attId: String): ItemStack? =
        if (!available) null else runCatching { TaczImpl.buildAttachmentStack(attId) }.getOrNull()

    fun allowedAttachments(gunId: String): List<Pair<String, String>> =
        if (!available) emptyList() else runCatching { TaczImpl.allowedAttachments(gunId) }.getOrDefault(emptyList())

    fun attachmentAllowed(gunId: String, attId: String): Boolean =
        available && runCatching { TaczImpl.attachmentAllowed(gunId, attId) }.getOrDefault(false)

    /** Turn a built gun stack into a virtual-ammo ("虚拟子弹") weapon. */
    fun setVirtualAmmo(stack: ItemStack, amount: Int): Boolean =
        available && runCatching { TaczImpl.setVirtualAmmo(stack, amount) }.getOrDefault(false)

    fun hasVirtualAmmo(stack: ItemStack): Boolean = available && runCatching { TaczImpl.hasVirtualAmmo(stack) }.getOrDefault(false)

    fun topUpVirtualAmmo(stack: ItemStack, amount: Int): Boolean =
        available && runCatching { TaczImpl.topUpVirtualAmmo(stack, amount) }.getOrDefault(false)

    /** TaCZ gun type used for slot filtering (rifle / pistol / rpg / ...). */
    fun gunType(gunId: String): String? = if (!available) null else runCatching { TaczImpl.gunType(gunId) }.getOrNull()

    fun gunAmmoId(gunId: String): String? = if (!available) null else runCatching { TaczImpl.gunAmmoId(gunId) }.getOrNull()

    /** Index-free build (offline main-menu refit). */
    fun buildGunLoose(spec: GunSpec): ItemStack? =
        if (!available) null else runCatching { TaczImpl.buildGunLoose(spec) }.getOrNull()

    fun buildGun(spec: GunSpec): ItemStack? = if (!available) null else runCatching { TaczImpl.buildGun(spec) }.getOrNull()

    /** Read gun id + attachments back out of an item stack (for syncing TaCZ-UI edits). */
    fun specOf(stack: ItemStack): GunSpec? = if (!available) null else runCatching { TaczImpl.specOf(stack) }.getOrNull()

    fun refillGun(stack: ItemStack): Boolean = available && runCatching { TaczImpl.refillGun(stack) }.getOrDefault(false)

    fun buildAmmo(ammoId: String, count: Int): ItemStack? =
        if (!available) null else runCatching { TaczImpl.buildAmmo(ammoId, count) }.getOrNull()
}
