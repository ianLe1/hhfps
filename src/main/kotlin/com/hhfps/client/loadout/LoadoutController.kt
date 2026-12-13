package com.hhfps.client.loadout

import com.hhfps.client.ClientState
import com.hhfps.client.loadout.GunPresetStore
import com.hhfps.core.GunSpec
import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import com.hhfps.net.HhfpsPackets
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.network.PacketDistributor

/**
 * Single source of truth for the loadout the player is *editing*. Every mutation applies
 * immediately: offline it is written to [PendingLoadout], online it is pushed to the server
 * (debounced) so a running match / the practice range updates on the spot - no "save" button.
 */
object LoadoutController {
    private var current: Loadout = Loadout()
    private var dirtyAt = 0L
    private var lastPushed: String = ""
    private var lastSyncedServerCode: String = ""

    /** Set when the server snapshot changed and the local copy was not edited yet. */
    private var localEdited = false

    /** True only after the player emptied the last slot on purpose: an empty copy is never pushed otherwise. */

    /**
     * The special-equipment slot is edited on its own, so it must not ride along on gun edits.
     * Without this flag a gun click made before the first server sync pushed an empty special slot
     * and silently unequipped the item.
     */
    private var specialEdited = false

    val loadout: Loadout get() = current

    /** Called every client tick to flush debounced changes. */
    fun tick() {
        // 静步鞋的「行动无声」在客户端也要拦（自己听不听得到），服务端读不到这份配装
        com.hhfps.common.equipment.SilentFlag.refresh(current)
        val code = ClientState.loadoutCode
        if (code != lastSyncedServerCode) {
            lastSyncedServerCode = code
            // adopt the server copy: the guns unless the player has unsaved edits, and always the
            // special slot unless the player changed that slot themselves in this session
            // adopting the server copy is not an edit: remember it as "already pushed" so the next
            // flush does not echo it straight back (that echo is what re-gave the kit every few
            // seconds and kept wiping the special equipment state).
            lastPushed = code
            if (!localEdited) {
                current = decode(code)
                specialEdited = false
                // a server without a save answers with the starter kit; that must not overwrite what
                // the player picked before connecting (the "进服后永远回退到 k416" report)
                if (current.looksLikeStarterKit()) {
                    val mine = LocalLoadout.load()
                    if (mine.isNotBlank() && mine != code) {
                        val restored = decode(mine)
                        if (!restored.isEmpty) {
                            current = restored
                            markEdited()
                        }
                    }
                }
            } else {
                val server = decode(code)
                if (!specialEdited) current = current.copy(special = server.special)
            }
        }
        // 局内禁止改枪/换配装: drop the edit instead of queueing it. A pending push used to survive the
        // match and overwrite the server copy with whatever the match hands out ("配装回退" again).
        if (ClientState.inMatch) {
            if (dirtyAt != 0L) {
                dirtyAt = 0L
                PendingLoadout.clear()
            }
            return
        }
        if (dirtyAt == 0L || System.currentTimeMillis() - dirtyAt < 120L) return
        dirtyAt = 0L
        flush()
    }

    fun equip(slot: String, gunId: String) {
        if (slot !in Loadout.GUN_SLOTS) return
        seedFromServer()
        val prev = current.gunOf(slot)
        // same gun -> keep what is on the slot; new gun -> restore what it was last configured with
        val attachments = when {
            prev?.gunId == gunId -> prev.attachments
            else -> GunPresetStore.attachmentsOf(gunId)
        }
        current = current.withGun(slot, GunSpec(gunId, attachments))
        markEdited()
    }

    fun setAttachment(slot: String, type: String, attId: String?) {
        seedFromServer()
        val spec = current.gunOf(slot) ?: return
        current = current.withGun(slot, spec.withAttachment(type, attId))
        markEdited()
    }

    fun setSpecial(id: String) {
        seedFromServer()
        current = current.copy(special = id)
        specialEdited = true
        markEdited()
    }

    fun clearSlot(slot: String) {
        current = if (slot == Loadout.SLOT_SPECIAL) current.copy(special = "")
        else current.withGun(slot, null)
        markEdited()
    }

    fun replaceAll(loadout: Loadout) {
        current = loadout
        markEdited()
    }

    fun codeOrNull(): String? = runCatching { LoadoutCodec.encode(current) }.getOrNull()

    /**
     * Fold in the last server snapshot before an edit, so a change to one slot never pushes a stale
     * copy of the other three (that is what silently emptied the special slot).
     */
    private fun seedFromServer() {
        val code = ClientState.loadoutCode
        if (code.isBlank()) return
        val server = decode(code)
        current = Loadout(
            primary = current.primary ?: server.primary,
            secondary = current.secondary ?: server.secondary,
            tactical = current.tactical ?: server.tactical,
            special = if (specialEdited) current.special else server.special,
        )
    }

    private fun markEdited() {
        localEdited = true
        dirtyAt = System.currentTimeMillis()
    }

    private fun flush() {
        val code = runCatching { LoadoutCodec.encode(current) }.getOrNull() ?: return
        // An all-empty loadout is never an intent: a fresh client starts empty, and pushing that over
        // the server copy is how players ended up holding "0 gun(s)". The store is only ever written
        // by a loadout that actually contains a gun, so emptiness here is dropped locally (the server
        // refuses it too) and the previous loadout stays in place.
        if (current.isEmpty) {
            PendingLoadout.clear()
            return
        }
        if (ClientState.inMatch) {
            // the server rejects loadout changes during a live match; never leave it pending
            PendingLoadout.clear()
            return
        }
        if (code == lastPushed) return
        lastPushed = code
        LocalLoadout.save(code)
        val mc = Minecraft.getInstance()
        if (mc.connection == null) {
            PendingLoadout.save(code)
            return
        }
        PacketDistributor.sendToServer(HhfpsPackets.SetLoadoutPayload(code))
        // once it reached the server the pending file is obsolete
        PendingLoadout.clear()
        localEdited = false
    }

    private fun Loadout.looksLikeStarterKit(): Boolean =
        tactical == null && special.isBlank() &&
            primary?.gunId == "tacz:hk416d" && secondary?.gunId == "tacz:glock_17"

    private fun decode(code: String): Loadout {
        if (code.isBlank()) return Loadout()
        return when (val r = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Ok -> r.loadout
            is LoadoutCodec.DecodeResult.Err -> Loadout()
        }
    }
}
