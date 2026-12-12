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
    private var allowEmptyPush = false

    val loadout: Loadout get() = current

    /** Called every client tick to flush debounced changes. */
    fun tick() {
        val code = ClientState.loadoutCode
        if (code != lastSyncedServerCode) {
            lastSyncedServerCode = code
            // adopt the server copy unless the player has unsaved local edits
            if (!localEdited) current = decode(code)
        }
        if (dirtyAt == 0L || System.currentTimeMillis() - dirtyAt < 120L) return
        dirtyAt = 0L
        flush()
    }

    fun equip(slot: String, gunId: String) {
        if (slot !in Loadout.GUN_SLOTS) return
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
        val spec = current.gunOf(slot) ?: return
        current = current.withGun(slot, spec.withAttachment(type, attId))
        markEdited()
    }

    fun setSpecial(id: String) {
        current = current.copy(special = id)
        markEdited()
    }

    fun clearSlot(slot: String) {
        current = if (slot == Loadout.SLOT_SPECIAL) current.copy(special = "")
        else current.withGun(slot, null)
        allowEmptyPush = current.isEmpty
        markEdited()
    }

    fun replaceAll(loadout: Loadout) {
        current = loadout
        markEdited()
    }

    fun codeOrNull(): String? = runCatching { LoadoutCodec.encode(current) }.getOrNull()

    private fun markEdited() {
        localEdited = true
        dirtyAt = System.currentTimeMillis()
    }

    private fun flush() {
        val code = runCatching { LoadoutCodec.encode(current) }.getOrNull() ?: return
        // An all-empty loadout is almost never an intent: a fresh client starts empty and used to push
        // that over the server copy right after spawning, which is how players ended up in a match with
        // "0 gun(s)". Only push emptiness after the player cleared the last slot themselves.
        if (current.isEmpty && !allowEmptyPush) {
            PendingLoadout.clear()
            return
        }
        allowEmptyPush = false
        if (code == lastPushed) return
        lastPushed = code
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

    private fun decode(code: String): Loadout {
        if (code.isBlank()) return Loadout()
        return when (val r = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Ok -> r.loadout
            is LoadoutCodec.DecodeResult.Err -> Loadout()
        }
    }
}
