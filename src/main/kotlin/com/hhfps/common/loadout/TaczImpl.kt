package com.hhfps.common.loadout

import com.hhfps.core.GunSpec
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * The only place that touches TaCZ classes directly. Never load this class unless
 * `ModList.get().isLoaded("tacz")` is true: an absent TaCZ would otherwise blow up link-time.
 */
internal object TaczImpl {

    fun gunIds(): List<String> =
        com.tacz.guns.api.TimelessAPI.getAllCommonGunIndex().map { it.key.toString() }.sorted()

    fun isGun(id: String): Boolean {
        val rl = ResourceLocation.tryParse(id) ?: return false
        return com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).isPresent
    }

    fun isAttachment(id: String): Boolean {
        val rl = ResourceLocation.tryParse(id) ?: return false
        return com.tacz.guns.api.TimelessAPI.getCommonAttachmentIndex(rl).isPresent
    }

    fun gunAmmoId(gunId: String): String? {
        val rl = ResourceLocation.tryParse(gunId) ?: return null
        val idx = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).orElse(null) ?: return null
        return idx.gunData.ammoId.toString()
    }

    fun buildGun(spec: GunSpec): ItemStack? {
        val rl = ResourceLocation.tryParse(spec.gunId) ?: return null
        if (com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).isEmpty) return null
        val builder = com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(rl)
        for ((type, attId) in spec.attachments) {
            val typeEnum = attachmentType(type) ?: continue
            val arl = ResourceLocation.tryParse(attId) ?: continue
            if (com.tacz.guns.api.TimelessAPI.getCommonAttachmentIndex(arl).isEmpty) continue
            builder.putAttachment(typeEnum, arl)
        }
        return builder.build()
    }

    fun buildAmmo(ammoId: String, count: Int): ItemStack? {
        val rl = ResourceLocation.tryParse(ammoId) ?: return null
        return com.tacz.guns.api.item.builder.AmmoItemBuilder.create()
            .setId(rl)
            .setCount(count.coerceIn(1, 64))
            .build()
    }

    private fun attachmentType(name: String): com.tacz.guns.api.item.attachment.AttachmentType? = when (name) {
        "scope" -> com.tacz.guns.api.item.attachment.AttachmentType.SCOPE
        "muzzle" -> com.tacz.guns.api.item.attachment.AttachmentType.MUZZLE
        "stock" -> com.tacz.guns.api.item.attachment.AttachmentType.STOCK
        "grip" -> com.tacz.guns.api.item.attachment.AttachmentType.GRIP
        "laser" -> com.tacz.guns.api.item.attachment.AttachmentType.LASER
        "extended_mag" -> com.tacz.guns.api.item.attachment.AttachmentType.EXTENDED_MAG
        else -> null
    }
}
