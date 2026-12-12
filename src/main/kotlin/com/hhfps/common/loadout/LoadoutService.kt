package com.hhfps.common.loadout

import com.hhfps.HhfpsMod
import com.hhfps.core.GunSpec
import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.network.PacketDistributor
import java.util.UUID

/**
 * Server-side loadout authority: validates codes, persists them, hands guns out on match start and
 * keeps the owning client in sync. The client is never trusted: every id is re-validated against
 * the TaCZ index and unknown guns/attachments are dropped (and reported) instead of failing.
 */
object LoadoutService {

    /** Marker slot layout inside the hotbar. */
    private const val SLOT_PRIMARY = 0
    private const val SLOT_SECONDARY = 1
    private const val SLOT_TACTICAL = 2
    private const val SLOT_AMMO_FIRST = 3

    /** 第四格（特殊装备里的针剂/信号弹）在快捷栏里的位置：前三格是长短枪与重武器。 */
    private const val SLOT_SPECIAL_ITEM = 3
    private const val AMMO_STACKS = 3

    data class Sanitized(val loadout: Loadout, val droppedGuns: List<String>, val droppedAttachments: Int)

    /** Drop anything the current mod set cannot build (missing gun, missing attachment, no TaCZ). */
    fun sanitize(loadout: Loadout): Sanitized {
        var droppedGuns = 0
        var droppedAttachments = 0
        val missingGuns = mutableListOf<String>()
        fun clean(spec: GunSpec?, slot: String): GunSpec? {
            if (spec == null) return null
            val isGun = TaczBridge.isGun(spec.gunId)
            if (!isGun) {
                // 绿葡萄/lrtactical items (or vanilla items) are allowed as long as they exist
                if (!LoadoutItems.isRegistered(spec.gunId)) {
                    droppedGuns++
                    missingGuns += spec.gunId
                    return null
                }
                if (!com.hhfps.core.GunSlots.acceptsItem(slot, spec.gunId, null)) {
                    droppedGuns++
                    missingGuns += "${spec.gunId}（不适合${Loadout.slotDisplayName(slot)}）"
                    return null
                }
                return spec.copy(attachments = emptyMap())
            }
            if (!com.hhfps.core.GunSlots.acceptsItem(slot, spec.gunId, TaczBridge.gunType(spec.gunId))) {
                droppedGuns++
                missingGuns += "${spec.gunId}（不适合${Loadout.slotDisplayName(slot)}）"
                return null
            }
            val kept = spec.attachments.filter { (_, id) ->
                TaczBridge.isAttachment(id) && TaczBridge.attachmentAllowed(spec.gunId, id)
            }
            droppedAttachments += spec.attachments.size - kept.size
            return spec.copy(attachments = kept)
        }
        var special = loadout.special
        if (special.isNotBlank() && !com.hhfps.core.SpecialEquipment.isValid(special)) {
            HhfpsMod.LOGGER.warn("dropping unknown special equipment id: {}", special)
            special = ""
        }
        val clean2 = loadout.copy(
            special = special,
            primary = clean(loadout.primary, Loadout.SLOT_PRIMARY),
            secondary = clean(loadout.secondary, Loadout.SLOT_SECONDARY),
            tactical = clean(loadout.tactical, Loadout.SLOT_TACTICAL),
        )
        return Sanitized(clean2, missingGuns, droppedAttachments)
    }

    /** Fill the hotbar from the stored loadout. Called on match start (inventory has just been cleared). */
    /**
     * Starter kit handed to a player who has no saved loadout yet, so the first match is not spent
     * empty-handed. Validated against the installed TaCZ pack - a pack without these guns leaves the
     * player with nothing rather than handing out an invalid stack.
     */
    private val DEFAULT_LOADOUT = Loadout(
        primary = GunSpec("tacz:hk416d"),
        secondary = GunSpec("tacz:glock_17"),
    )

    fun ensureDefaultLoadout(player: ServerPlayer): Loadout {
        val stored = LoadoutStore.get(player)
        if (!stored.isEmpty) return stored
        val usable = sanitize(DEFAULT_LOADOUT).loadout
        if (usable.isEmpty) return stored
        LoadoutStore.set(player, usable)
        HhfpsMod.LOGGER.info("no saved loadout for {}, applying the starter kit", player.gameProfile.name)
        return usable
    }

    private fun virtualAmmoEnabled(): Boolean =
        runCatching { com.hhfps.config.HhfpsConfig.loadoutVirtualAmmo.get() }.getOrDefault(true)

    private fun virtualAmmoAmount(): Int =
        runCatching { com.hhfps.config.HhfpsConfig.loadoutVirtualAmmoAmount.get() }.getOrDefault(999)

    fun giveLoadout(player: ServerPlayer, loadout: Loadout = LoadoutStore.get(player)): Int {
        val source = if (loadout.isEmpty) ensureDefaultLoadout(player) else loadout
        val clean = sanitize(source).loadout
        var given = 0
        val inv = player.inventory
        val virtual = virtualAmmoEnabled() && TaczBridge.available
        fun putGun(index: Int, spec: GunSpec?) {
            if (spec == null) return
            val stack = LoadoutItems.build(spec, virtual, virtualAmmoAmount()) ?: return
            inv.setItem(index, stack)
            given++
        }
        putGun(SLOT_PRIMARY, clean.primary)
        putGun(SLOT_SECONDARY, clean.secondary)
        putGun(SLOT_TACTICAL, clean.tactical)

        // Slot 4 lives in persistent data, not in the inventory, so it must be applied on every path —
        // it used to sit below the virtual-ammo early return and therefore disappeared (外骨骼等全部失效).
        applySpecial(player, clean.special)

        // virtual ammo needs no items; only fall back to physical magazines when it is disabled
        if (virtual) {
            HhfpsMod.LOGGER.info("gave loadout to {}: {} gun(s) with virtual ammo", player.gameProfile.name, given)
            return given
        }
        // ammo: a few spare stacks for each equipped gun, sized from the gun's magazine
        var ammoSlot = SLOT_AMMO_FIRST
        for (slot in Loadout.GUN_SLOTS) {
            val spec = clean.gunOf(slot) ?: continue
            val ammoId = TaczBridge.gunAmmoId(spec.gunId) ?: continue
            repeat(AMMO_STACKS) {
                if (ammoSlot > 8) return@repeat
                val ammo = TaczBridge.buildAmmo(ammoId, 64) ?: return@repeat
                inv.setItem(ammoSlot, ammo)
                ammoSlot++
                given++
            }
        }
        return given
    }

    /** Slot 4 is state, not an item: remember it and reset its runtime charge when the loadout changes. */
    private fun applySpecial(player: ServerPlayer, special: String) {
        val svc = com.hhfps.common.equipment.SpecialEquipmentService
        // the two usable pieces are real items in the fourth slot; everything else is state only
        val previous = player.inventory.getItem(SLOT_SPECIAL_ITEM)
        if (previous.item === com.hhfps.registry.HhfpsItems.FLARE.get() ||
            previous.item === com.hhfps.registry.HhfpsItems.RAGE_SERUM.get()
        ) {
            player.inventory.setItem(SLOT_SPECIAL_ITEM, net.minecraft.world.item.ItemStack.EMPTY)
        }
        when (special) {
            "hhfps:flare" -> player.inventory.setItem(
                SLOT_SPECIAL_ITEM, net.minecraft.world.item.ItemStack(com.hhfps.registry.HhfpsItems.FLARE.get(), 2),
            )
            "hhfps:rage_serum" -> player.inventory.setItem(
                SLOT_SPECIAL_ITEM, net.minecraft.world.item.ItemStack(com.hhfps.registry.HhfpsItems.RAGE_SERUM.get()),
            )
        }
        svc.resetForNewLoadout(player)
        if (special.isNotBlank()) {
            player.persistentData.putString("hhfps_special_equip", special)
        } else {
            player.persistentData.remove("hhfps_special_equip")
        }
        HhfpsMod.LOGGER.info(
            "special equipment for {}: {}", player.gameProfile.name,
            if (special.isBlank()) "无" else com.hhfps.common.equipment.SpecialEquipmentService.displayName(special),
        )
    }

    /**
     * Keep every equipped gun's virtual reserve topped up (called ~1/s for players in a match or the
     * practice range). Cheap no-op for physical-ammo loadouts.
     */
    fun topUpVirtualAmmo(player: ServerPlayer): Int {
        if (!virtualAmmoEnabled() || !TaczBridge.available) return 0
        val amount = virtualAmmoAmount()
        var touched = 0
        val inv = player.inventory
        for (slot in 0 until 9) {
            val stack = inv.getItem(slot)
            if (stack.isEmpty) continue
            if (TaczBridge.topUpVirtualAmmo(stack, amount)) touched++
        }
        return touched
    }

    /**
     * Persist what the player actually holds (hotbar slots 0-2 + special NBT). This makes edits done in
     * TaCZ's own refit screen authoritative, without us re-implementing the attachment UI.
     * Returns true when something changed.
     */
    fun syncFromInventory(player: ServerPlayer): Boolean {
        // 局内禁止改枪: never absorb refit changes while the player's match is running
        val live = com.hhfps.common.match.MatchManager.instanceOf(player)
        if (live != null && live.state == com.hhfps.common.match.MatchState.LIVE) return false
        // The hotbar only counts as truth where the mod itself handed the kit out (range / match).
        // In the lobby the player still carries the previous session's guns, so reading them would
        // undo whatever was just picked in the menu — that is the "总是回退到 k416" report.
        val outfitted = com.hhfps.common.range.RangeService.isInRange(player) || live != null
        if (!outfitted) return false
        val inv = player.inventory
        fun specAt(index: Int): GunSpec? = TaczBridge.specOf(inv.getItem(index))
        var loadout = Loadout(
            primary = specAt(0),
            secondary = specAt(1),
            tactical = specAt(2),
            // the persistent-data key is wiped when the lobby world is rebuilt; the mirrored loadout
            // file keeps the answer, so fall back to it instead of recording "no special equipment"
            special = player.persistentData.getString("hhfps_special_equip").orEmpty()
                .ifBlank { LoadoutStore.get(player).special },
        )
        // an empty hand (inventory being cleared while the world switches) must never erase the
        // saved loadout: that would re-apply the starter kit on the next login
        if (loadout.primary == null && loadout.secondary == null && loadout.tactical == null) return false
        val sanitized = sanitize(loadout).loadout
        if (sanitized.isEmpty) return false
        if (sanitized == LoadoutStore.get(player)) return false
        LoadoutStore.set(player, sanitized)
        HhfpsMod.LOGGER.info(
            "loadout synced from inventory for {}: primary={} secondary={} tactical={}",
            player.gameProfile.name,
            sanitized.primary?.let { it.gunId + "/" + it.attachments.size },
            sanitized.secondary?.let { it.gunId + "/" + it.attachments.size },
            sanitized.tactical?.let { it.gunId + "/" + it.attachments.size },
        )
        sync(player, ok = true, message = "已同步游戏内改枪结果")
        return true
    }

    /** Handle a client-supplied code: validate, store, answer with the canonical state. */
    /**
     * Players whose own client-side loadout has already been pushed this session.
     *
     * The first push right after connecting carries what the player built locally (the client mirror),
     * not an in-match edit, so it must be accepted even when the match already went LIVE: otherwise a
     * brand-new server copy stays the starter kit and every respawn reverted to HK416.
     */
    private val seededThisSession: MutableSet<UUID> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<UUID, Boolean>())

    fun forgetSession(player: ServerPlayer) {
        seededThisSession.remove(player.uuid)
    }

    fun handleSetCode(player: ServerPlayer, code: String) {
        val live = com.hhfps.common.match.MatchManager.instanceOf(player)
        val firstOfSession = seededThisSession.add(player.uuid)
        if (live != null && live.state == com.hhfps.common.match.MatchState.LIVE && !firstOfSession) {
            sync(player, ok = false, message = "对局中禁止改枪／换配装")
            HhfpsMod.LOGGER.info("loadout change rejected during live match: {}", player.gameProfile.name)
            return
        }
        if (live != null && live.state == com.hhfps.common.match.MatchState.LIVE) {
            HhfpsMod.LOGGER.info("loadout seeded from the client during a live match: {}", player.gameProfile.name)
        }
        // An empty loadout never reaches the store: the client refuses to send one, and the server
        // refuses it again here, because an overwritten store means the player respawns with nothing.
        if (code.isBlank()) {
            sync(player, ok = false, message = "配装不能为空")
            return
        }
        when (val decoded = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Err -> sync(player, ok = false, message = decoded.reason)
            is LoadoutCodec.DecodeResult.Ok -> {
                val s = sanitize(decoded.loadout)
                if (s.loadout.isEmpty) {
                    sync(player, ok = false, message = "配装不能为空（至少需要一把主武器）")
                    HhfpsMod.LOGGER.info("loadout rejected as empty: {}", player.gameProfile.name)
                    return
                }
                val previousCode = runCatching { LoadoutCodec.encode(LoadoutStore.get(player)) }.getOrDefault("")
                LoadoutStore.set(player, s.loadout)
                val msg = buildString {
                    if (!TaczBridge.available) {
                        append("未检测到 TACZ：配装已保存但进对局不会发枪")
                    } else if (s.droppedGuns.isNotEmpty()) {
                        append("已忽略未知枪械：${s.droppedGuns.joinToString("、")}")
                        if (s.droppedAttachments > 0) append("（另有 ${s.droppedAttachments} 个配件无效）")
                    } else if (s.droppedAttachments > 0) {
                        append("已忽略 ${s.droppedAttachments} 个无效配件")
                    } else {
                        append("配装已保存")
                    }
                }
                HhfpsMod.LOGGER.info("loadout accepted for {} ({})", player.gameProfile.name, msg)

                // A duplicate push (the client echoing what it just received) must not re-hand the
                // kit: clearing the inventory reset the special equipment state every few seconds.
                if (previousCode == LoadoutCodec.encode(s.loadout)) {
                    sync(player, ok = true, message = msg)
                    return
                }
                if (live != null && live.state == com.hhfps.common.match.MatchState.LIVE) {
                    // the match had already handed out the starter kit: replace it on the spot
                    giveLoadout(player)
                }
                sync(player, ok = true, message = msg)
                // lobby background: the standing character should hold the newly selected weapon
                com.hhfps.common.lobby.LobbyService.equipShowcaseWeapon(player)
                // mid-match change: hand the new kit out immediately
                if (com.hhfps.common.range.RangeService.isInRange(player)) {
                    com.hhfps.common.range.RangeService.reapply(player)
                }
                val instance = com.hhfps.common.match.MatchManager.instanceOf(player)
                if (instance != null) {
                    player.inventory.clearContent()
                    giveLoadout(player, s.loadout)
                }
            }
        }
    }

    /** Push the canonical loadout + the gun list the client may pick from. */
    fun sync(player: ServerPlayer, ok: Boolean, message: String) {
        val code = runCatching { LoadoutCodec.encode(LoadoutStore.get(player)) }.getOrDefault("")
        val guns = TaczBridge.gunIds().joinToString("\n")
        PacketDistributor.sendToPlayer(player, com.hhfps.net.HhfpsPackets.LoadoutSyncPayload(code, ok, message, guns))
    }

    fun onLogin(player: ServerPlayer) {
        ensureDefaultLoadout(player)
        sync(player, ok = true, message = if (TaczBridge.available) "配装已同步" else "未检测到 TACZ")
        sendCatalog(player)
    }

    /** Classified catalog so the client never has to guess slot categories or gun names. */
    fun buildCatalog(): String = LoadoutCatalog.build()

    fun sendCatalog(player: ServerPlayer) {
        val catalog = buildCatalog()
        val counts = catalog.split('\n').filter { it.contains('|') }.groupingBy { it.substringBefore('|') }.eachCount()
        HhfpsMod.LOGGER.info(
            "catalog for {}: primary={} secondary={} tactical={} special={}",
            player.gameProfile.name, counts["primary"] ?: 0, counts["secondary"] ?: 0,
            counts["tactical"] ?: 0, counts["special"] ?: 0,
        )
        PacketDistributor.sendToPlayer(player, com.hhfps.net.HhfpsPackets.GunCatalogPayload(catalog))
    }
}
