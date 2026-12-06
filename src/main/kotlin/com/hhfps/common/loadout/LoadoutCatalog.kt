package com.hhfps.common.loadout

import com.hhfps.core.GunSlots
import com.hhfps.core.Loadout
import com.hhfps.core.SpecialEquipment

/**
 * The classified loadout catalog: `slot|itemId|display` lines.
 *
 * The server builds it and pushes it (`GunCatalogPayload`), but the *client* can build the exact same
 * string locally from its own TaCZ index — that keeps every slot correctly filtered even when the
 * player is sitting in the main menu while offline (and it is cached to disk either way).
 */
object LoadoutCatalog {

    fun build(): String {
        val lines = mutableListOf<String>()
        for ((id, type, nameKey) in TaczBridge.gunCatalog()) {
            val slot = when {
                GunSlots.acceptsItem(Loadout.SLOT_SECONDARY, id, type) -> Loadout.SLOT_SECONDARY
                GunSlots.acceptsItem(Loadout.SLOT_TACTICAL, id, type) -> Loadout.SLOT_TACTICAL
                type in GunSlots.PRIMARY_TYPES || type.isBlank() -> Loadout.SLOT_PRIMARY
                else -> continue
            }
            lines += "$slot|$id|K:$nameKey"
        }
        for (id in GunSlots.MELEE_ITEMS) {
            if (LoadoutItems.isRegistered(id)) lines += "${Loadout.SLOT_SECONDARY}|$id|${GunSlots.greenGrapeName(id)}"
        }
        for (id in GunSlots.THROWABLE_ITEMS) {
            if (LoadoutItems.isRegistered(id)) lines += "${Loadout.SLOT_TACTICAL}|$id|${GunSlots.greenGrapeName(id)}"
        }
        for (item in SpecialEquipment.POOL) {
            lines += "${Loadout.SLOT_SPECIAL}|${item.id}|${item.displayName}"
        }
        return lines.joinToString("\n")
    }

    /** Debug helper: "primary=53 secondary=18 ...". */
    fun summary(catalog: String = build()): String {
        val counts = catalog.split('\n').filter { it.contains('|') }.groupingBy { it.substringBefore('|') }.eachCount()
        return "primary=${counts["primary"] ?: 0} secondary=${counts["secondary"] ?: 0} " +
            "tactical=${counts["tactical"] ?: 0} special=${counts["special"] ?: 0} total=${counts.values.sum()}"
    }
}
