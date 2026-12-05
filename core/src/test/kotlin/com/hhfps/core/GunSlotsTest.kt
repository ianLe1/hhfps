package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GunSlotsTest {

    @Test
    fun primaryTakesLongGuns() {
        listOf("rifle", "smg", "dmr", "sniper", "shotgun", "mg").forEach {
            assertTrue(GunSlots.slotAccepts(Loadout.SLOT_PRIMARY, it), it)
        }
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_PRIMARY, "pistol"))
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_PRIMARY, "rpg"))
    }

    @Test
    fun secondaryTakesPistolsAndMelee() {
        assertTrue(GunSlots.slotAccepts(Loadout.SLOT_SECONDARY, "pistol"))
        assertTrue(GunSlots.slotAccepts(Loadout.SLOT_SECONDARY, "melee"))
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_SECONDARY, "rifle"))
    }

    @Test
    fun tacticalTakesHeavyAndThrowables() {
        assertTrue(GunSlots.slotAccepts(Loadout.SLOT_TACTICAL, "rpg"))
        assertTrue(GunSlots.slotAccepts(Loadout.SLOT_TACTICAL, "throwable"))
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_TACTICAL, "rifle"))
    }

    @Test
    fun greenGrapeItemsGoToTheirSlots() {
        assertTrue(GunSlots.acceptsItem(Loadout.SLOT_TACTICAL, "lrtactical:m67", null))
        assertTrue(GunSlots.acceptsItem(Loadout.SLOT_TACTICAL, "lrtactical:flash_grenade", null))
        assertTrue(GunSlots.acceptsItem(Loadout.SLOT_SECONDARY, "lrtactical:karambit", null))
        assertFalse(GunSlots.acceptsItem(Loadout.SLOT_PRIMARY, "lrtactical:m67", null))
        assertFalse(GunSlots.acceptsItem(Loadout.SLOT_PRIMARY, "lrtactical:dagger", null))
        assertFalse(GunSlots.acceptsItem(Loadout.SLOT_SECONDARY, "lrtactical:m67", null))
        assertTrue(GunSlots.acceptsItem(Loadout.SLOT_PRIMARY, "tacz:hk416d", "rifle"))
        assertFalse(GunSlots.acceptsItem(Loadout.SLOT_TACTICAL, "tacz:hk416d", "rifle"))
    }

    @Test
    fun unknownTypeOnlyInPrimary() {
        assertTrue(GunSlots.slotAccepts(Loadout.SLOT_PRIMARY, null))
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_SECONDARY, null))
        assertFalse(GunSlots.slotAccepts(Loadout.SLOT_SPECIAL, "rifle"))
    }
}
