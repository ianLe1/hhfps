package com.hhfps.core

/**
 * Slot semantics (user spec): 主武器 = long guns, 副武器 = pistol/melee, 战术装备 = heavy weapon or
 * throwable, 特殊装备 = the 11-item special pool. Gun *types* are the TaCZ `type` strings
 * ("rifle", "smg", "pistol", "rpg", ...), so filtering stays a pure string comparison and the
 * server can validate exactly what the client offers.
 */
object GunSlots {

    /** TaCZ gun types accepted by the primary slot (long guns). */
    val PRIMARY_TYPES: Set<String> = setOf("rifle", "smg", "dmr", "sniper", "shotgun", "mg")

    /** Secondary slot: sidearms / melee. */
    val SECONDARY_TYPES: Set<String> = setOf("pistol", "melee", "revolver")

    /** Tactical slot: heavy weapons and throwables. */
    val TACTICAL_TYPES: Set<String> = setOf("rpg", "throwable", "grenade", "heavy")

    fun typesFor(slot: String): Set<String> = when (slot) {
        Loadout.SLOT_PRIMARY -> PRIMARY_TYPES
        Loadout.SLOT_SECONDARY -> SECONDARY_TYPES
        Loadout.SLOT_TACTICAL -> TACTICAL_TYPES
        else -> emptySet()
    }

    fun slotAccepts(slot: String, gunType: String?): Boolean {
        if (slot == Loadout.SLOT_SPECIAL) return false
        val allowed = typesFor(slot)
        if (allowed.isEmpty()) return true
        if (gunType.isNullOrBlank()) return slot == Loadout.SLOT_PRIMARY   // unknown type: only the primary slot
        return gunType.lowercase() in allowed
    }

    fun describe(slot: String): String = when (slot) {
        Loadout.SLOT_PRIMARY -> "长枪（步枪/冲锋枪/射手步枪/狙击/霰弹/机枪）"
        Loadout.SLOT_SECONDARY -> "手枪或近战"
        Loadout.SLOT_TACTICAL -> "重武器或投掷物"
        Loadout.SLOT_SPECIAL -> "特殊装备（11 件池选 1）"
        else -> slot
    }
}
