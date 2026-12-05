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

    /** 绿葡萄 (lrtactical) throwables: they live in the tactical slot. */
    val THROWABLE_ITEMS: List<String> = listOf(
        "lrtactical:m67",
        "lrtactical:rgn",
        "lrtactical:smoke_grenade",
        "lrtactical:flash_grenade",
        "lrtactical:molotov",
        "lrtactical:c4",
    )

    /** 绿葡萄 melee weapons: they live in the secondary slot next to pistols. */
    val MELEE_ITEMS: List<String> = listOf(
        "lrtactical:karambit",
        "lrtactical:dagger",
        "lrtactical:baseball_bat",
    )

    /** Chinese names for the 绿葡萄 gear (kept in core so both sides agree and no lang lookup is needed). */
    val GREEN_GRAPE_NAMES: Map<String, String> = mapOf(
        "lrtactical:m67" to "M67 手雷",
        "lrtactical:rgn" to "RGN 手雷",
        "lrtactical:smoke_grenade" to "M18 烟雾弹",
        "lrtactical:flash_grenade" to "闪光弹",
        "lrtactical:molotov" to "燃烧瓶",
        "lrtactical:c4" to "C4 遥控炸药",
        "lrtactical:karambit" to "爪刀",
        "lrtactical:dagger" to "军用匕首",
        "lrtactical:baseball_bat" to "棒球棍",
    )

    fun greenGrapeName(id: String): String = GREEN_GRAPE_NAMES[id] ?: id.substringAfter(':')

    fun isThrowableItem(id: String): Boolean = id in THROWABLE_ITEMS

    fun isMeleeItem(id: String): Boolean = id in MELEE_ITEMS

    /** Full acceptance test for an item id in a slot (covers both TaCZ guns and 绿葡萄 items). */
    fun acceptsItem(slot: String, itemId: String, gunType: String?): Boolean = when (slot) {
        Loadout.SLOT_SPECIAL -> false
        Loadout.SLOT_SECONDARY -> isMeleeItem(itemId) || (gunType?.lowercase() in SECONDARY_TYPES)
        Loadout.SLOT_TACTICAL -> isThrowableItem(itemId) || (gunType?.lowercase() in TACTICAL_TYPES)
        Loadout.SLOT_PRIMARY -> !isMeleeItem(itemId) && !isThrowableItem(itemId) &&
            (gunType.isNullOrBlank() || gunType.lowercase() in PRIMARY_TYPES)
        else -> true
    }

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
