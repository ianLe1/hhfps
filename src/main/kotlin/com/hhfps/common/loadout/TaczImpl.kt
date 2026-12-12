package com.hhfps.common.loadout

import com.hhfps.core.GunSpec
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * The only place that touches TaCZ classes directly. Never load this class unless
 * `ModList.get().isLoaded("tacz")` is true: an absent TaCZ would otherwise blow up link-time.
 */
internal object TaczImpl {

    /** id + TaCZ type + lang key, straight from the gun index (server has the whole pack). */
    fun gunCatalog(): List<Triple<String, String, String>> {
        val out = mutableListOf<Triple<String, String, String>>()
        for (entry in com.tacz.guns.api.TimelessAPI.getAllCommonGunIndex()) {
            val id = entry.key.toString()
            val pojo = entry.value.pojo
            val type = pojo.type?.lowercase().orEmpty()
            val nameKey = pojo.name ?: "tacz.gun.${entry.key.path}.name"
            out += Triple(id, type, nameKey)
        }
        return out.sortedBy { it.first }
    }

    /**
     * Build a gun stack *without* consulting the common gun index (which a client only gets after
     * joining a server). Used by the offline virtual refit screen; invalid ids simply produce an
     * unusable stack rather than throwing.
     */
    fun buildGunLoose(spec: GunSpec): ItemStack? {
        val rl = ResourceLocation.tryParse(spec.gunId) ?: return null
        val builder = com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(rl)
        for ((type, attId) in spec.attachments) {
            val typeEnum = attachmentType(type) ?: continue
            val arl = ResourceLocation.tryParse(attId) ?: continue
            runCatching { builder.putAttachment(typeEnum, arl) }
        }
        return runCatching { builder.build(RegistryProviders.current()) }.getOrNull()
    }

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

    private val typeCache = HashMap<String, String?>()

    /** TaCZ gun type ("rifle", "pistol", "rpg", ...); null when unknown. */
    fun gunType(gunId: String): String? {
        if (typeCache.containsKey(gunId)) return typeCache[gunId]
        val rl = ResourceLocation.tryParse(gunId)
        val idx = rl?.let { com.tacz.guns.api.TimelessAPI.getCommonGunIndex(it).orElse(null) }
        val type = idx?.type?.lowercase()
        typeCache[gunId] = type
        return type
    }

    fun gunAmmoId(gunId: String): String? {
        val rl = ResourceLocation.tryParse(gunId) ?: return null
        val idx = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).orElse(null) ?: return null
        return idx.gunData.ammoId.toString()
    }

    fun buildGun(spec: GunSpec): ItemStack? {
        val rl = ResourceLocation.tryParse(spec.gunId) ?: return null
        if (com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).isEmpty) {
            com.hhfps.HhfpsMod.LOGGER.warn("buildGun: {} is not in the TaCZ gun index", spec.gunId)
            return null
        }
        val builder = com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(rl)
        for ((type, attId) in spec.attachments) {
            val typeEnum = attachmentType(type)
            if (typeEnum == null) {
                com.hhfps.HhfpsMod.LOGGER.warn("buildGun {}: unknown attachment type '{}' (skipped)", spec.gunId, type)
                continue
            }
            val arl = ResourceLocation.tryParse(attId)
            if (arl == null) {
                com.hhfps.HhfpsMod.LOGGER.warn("buildGun {}: bad attachment id '{}' (skipped)", spec.gunId, attId)
                continue
            }
            if (com.tacz.guns.api.TimelessAPI.getCommonAttachmentIndex(arl).isEmpty) {
                com.hhfps.HhfpsMod.LOGGER.warn(
                    "buildGun {}: attachment {} ({}) is not in the TaCZ attachment index (skipped)",
                    spec.gunId, attId, type,
                )
                continue
            }
            runCatching { builder.putAttachment(typeEnum, arl) }
                .onFailure {
                    com.hhfps.HhfpsMod.LOGGER.warn(
                        "buildGun {}: putAttachment({} -> {}) rejected: {}",
                        spec.gunId, type, attId, it.toString(),
                    )
                }
        }
        val built = runCatching { builder.build(RegistryProviders.current()) }
            .onFailure {
                com.hhfps.HhfpsMod.LOGGER.warn(
                    "buildGun {}: builder.build() failed with attachments {}: {}",
                    spec.gunId, spec.attachments, it.toString(),
                )
            }
            .getOrNull()
        return built?.let { prepareForSpawn(it) }
    }

    /** Every attachment known to TaCZ as (id, typeName). */
    /**
     * Every attachment stack this gun accepts, built without needing the gun index — used to fill the
     * refit screen's candidate inventory (main menu included).
     */
    fun allowedAttachmentStacks(gunId: String): List<ItemStack> {
        val loose = buildGunLoose(com.hhfps.core.GunSpec(gunId)) ?: return emptyList()
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(loose) ?: return emptyList()
        val out = mutableListOf<ItemStack>()
        for ((attId, _) in allAttachments()) {
            val rl = ResourceLocation.tryParse(attId) ?: continue
            val stack = com.tacz.guns.api.item.builder.AttachmentItemBuilder.create().setId(rl).build() ?: continue
            if (runCatching { gun.allowAttachment(loose, stack) }.getOrDefault(false)) out += stack
        }
        return out
    }

    fun buildAttachmentStack(attId: String): ItemStack? {
        val rl = ResourceLocation.tryParse(attId) ?: return null
        return runCatching {
            com.tacz.guns.api.item.builder.AttachmentItemBuilder.create().setId(rl).build()
        }.getOrNull()
    }

    fun allAttachments(): List<Pair<String, String>> =
        com.tacz.guns.api.TimelessAPI.getAllCommonAttachmentIndex()
            .map { it.key.toString() to it.value.type.serializedName }
            .sortedBy { it.first }

    private val allowedCache = HashMap<String, List<Pair<String, String>>>()

    /** Attachments this specific gun accepts (TaCZ validates compatibility itself). */
    fun allowedAttachments(gunId: String): List<Pair<String, String>> {
        allowedCache[gunId]?.let { return it }
        val gunStack = buildGun(GunSpec(gunId)) ?: return emptyList()
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(gunStack) ?: return emptyList()
        val out = allAttachments().mapNotNull { (attId, type) ->
            val rl = ResourceLocation.tryParse(attId) ?: return@mapNotNull null
            val attStack = com.tacz.guns.api.item.builder.AttachmentItemBuilder.create().setId(rl).build()
                ?: return@mapNotNull null
            if (runCatching { gun.allowAttachment(gunStack, attStack) }.getOrDefault(false)) attId to type else null
        }
        allowedCache[gunId] = out
        return out
    }

    /** Does this gun accept this attachment? (used to sanitize incoming loadouts) */
    fun attachmentAllowed(gunId: String, attId: String): Boolean =
        allowedAttachments(gunId).any { it.first == attId }

    /**
     * Switch a gun to TaCZ "virtual ammo": the item carries a DummyAmmo tag, so reloads consume the
     * gun's own pool instead of inventory ammo items (no ammo pickups needed, COD style).
     */
    /**
     * A gun handed out by the server must be ready to fight with: full-auto when the weapon supports
     * it (TaCZ otherwise starts on SEMI) and a loaded magazine. TaCZ only tracks the reserve as dummy
     * ammo, so the magazine has to be filled explicitly or the first trigger pull is an empty click.
     */
    fun prepareForSpawn(stack: ItemStack): ItemStack {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return stack
        val rl = runCatching { gun.getGunId(stack) }.getOrNull() ?: return stack
        val data = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(rl).orElse(null)?.gunData ?: return stack
        val modes = data.fireModeSet ?: emptyList()
        val preferred = if (modes.contains(com.tacz.guns.api.item.gun.FireMode.AUTO)) {
            com.tacz.guns.api.item.gun.FireMode.AUTO
        } else {
            modes.firstOrNull() ?: com.tacz.guns.api.item.gun.FireMode.SEMI
        }
        runCatching { gun.setFireMode(stack, preferred) }
            .onFailure { com.hhfps.HhfpsMod.LOGGER.warn("buildGun {}: setFireMode failed: {}", rl, it.toString()) }
        val magazine = data.ammoAmount
        if (magazine > 0) {
            runCatching { gun.setCurrentAmmoCount(stack, magazine) }
                .onFailure { com.hhfps.HhfpsMod.LOGGER.warn("buildGun {}: fill magazine failed: {}", rl, it.toString()) }
        }
        return stack
    }

    fun setVirtualAmmo(stack: ItemStack, amount: Int): Boolean {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return false
        gun.setMaxDummyAmmoAmount(stack, amount)
        gun.setDummyAmmoAmount(stack, amount)
        return true
    }

    fun hasVirtualAmmo(stack: ItemStack): Boolean =
        com.tacz.guns.api.item.IGun.getIGunOrNull(stack)?.useDummyAmmo(stack) == true

    fun topUpVirtualAmmo(stack: ItemStack, amount: Int): Boolean {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return false
        if (!gun.useDummyAmmo(stack)) return false
        if (gun.getDummyAmmoAmount(stack) >= amount) return true
        gun.setMaxDummyAmmoAmount(stack, amount)
        gun.setDummyAmmoAmount(stack, amount)
        return true
    }

    /** Read a gun stack back into a [GunSpec] (gun id + installed attachments). */
    fun specOf(stack: ItemStack): com.hhfps.core.GunSpec? {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return null
        val gunId = gun.getGunId(stack)?.toString() ?: return null
        val atts = LinkedHashMap<String, String>()
        for ((name, type) in ATTACHMENT_TYPES) {
            val id = runCatching { gun.getAttachmentId(stack, type) }.getOrNull() ?: continue
            val s = id.toString()
            if (s.isBlank() || s == "minecraft:empty" || s.endsWith(":empty")) continue
            atts[name] = s
        }
        return com.hhfps.core.GunSpec(gunId, atts)
    }

    val ATTACHMENT_TYPES: List<Pair<String, com.tacz.guns.api.item.attachment.AttachmentType>> = listOf(
        "scope" to com.tacz.guns.api.item.attachment.AttachmentType.SCOPE,
        "muzzle" to com.tacz.guns.api.item.attachment.AttachmentType.MUZZLE,
        "stock" to com.tacz.guns.api.item.attachment.AttachmentType.STOCK,
        "grip" to com.tacz.guns.api.item.attachment.AttachmentType.GRIP,
        "laser" to com.tacz.guns.api.item.attachment.AttachmentType.LASER,
        "extended_mag" to com.tacz.guns.api.item.attachment.AttachmentType.EXTENDED_MAG,
    )

    /** Refill the magazine of a gun stack (used by 综合补给包 / 起搏器 style effects). */
    fun refillGun(stack: ItemStack): Boolean {
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return false
        val gunId = gun.getGunId(stack) ?: return false
        val index = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(gunId).orElse(null) ?: return false
        val magSize = index.gunData.ammoAmount
        if (magSize <= 0) return false
        gun.setCurrentAmmoCount(stack, magSize)
        return true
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
