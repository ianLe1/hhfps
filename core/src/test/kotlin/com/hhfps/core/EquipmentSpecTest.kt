package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EquipmentSpecTest {

    @Test
    fun exoskeletonBatteryCycle() {
        assertEquals(2.0, EquipmentRules.movementSpeedMultiplier("hhfps:exoskeleton"), 0.001)
        assertTrue(EquipmentRules.exoskeletonActive("hhfps:exoskeleton", 10))
        assertFalse(EquipmentRules.exoskeletonActive("hhfps:exoskeleton", 0))
        // 1% of a 500 cap = 5 per second of regeneration
        assertEquals(105, EquipmentRules.batteryAfterTick(100, usingBuff = false))
        // 2% drain = 10 per second
        assertEquals(90, EquipmentRules.batteryAfterTick(100, usingBuff = true))
        assertEquals(0, EquipmentRules.batteryAfterTick(5, usingBuff = true))
        assertEquals(500, EquipmentRules.batteryAfterTick(499, usingBuff = false))
    }

    @Test
    fun rageSerumNumbers() {
        assertEquals(2.5, EquipmentRules.movementSpeedMultiplier("hhfps:rage_serum"), 0.001)
        assertEquals(1.0f, EquipmentRules.RAGE_HEALTH_COST_PER_SECOND, 0.001f)
        assertEquals(1.0, EquipmentRules.movementSpeedMultiplier(null), 0.001)
    }

    @Test
    fun reactiveArmorConvertsTenPercent() {
        assertTrue(EquipmentRules.reactiveHeals("hhfps:reactive_armor", 0.05))
        assertFalse(EquipmentRules.reactiveHeals("hhfps:reactive_armor", 0.1))
        assertFalse(EquipmentRules.reactiveHeals(null, 0.0))
    }

    @Test
    fun magnetDeflectClimbsAndDecays() {
        assertEquals(60, EquipmentRules.nextDeflectChance(50, dodged = true))
        assertEquals(40, EquipmentRules.nextDeflectChance(50, dodged = false))
        assertEquals(99, EquipmentRules.nextDeflectChance(95, dodged = true))
        assertEquals(1, EquipmentRules.nextDeflectChance(5, dodged = false))
        assertTrue(EquipmentRules.shouldDeflect("hhfps:mag_deflect", 50, 0.49))
        assertFalse(EquipmentRules.shouldDeflect("hhfps:mag_deflect", 50, 0.51))
    }

    @Test
    fun supplyPackNeedsTwentySecondsOutOfCombat() {
        assertEquals(0f, EquipmentRules.supplyHeal("hhfps:supply_pack", 19, 10f, 20f), 0.001f)
        // 脱战后是逐秒回复（2 点/秒），不是瞬间补满
        assertEquals(2f, EquipmentRules.supplyHeal("hhfps:supply_pack", 20, 10f, 20f), 0.001f)
        assertEquals(2f, EquipmentRules.supplyHeal("hhfps:supply_pack", 21, 11f, 20f), 0.001f)
        assertEquals(0f, EquipmentRules.supplyHeal("hhfps:supply_pack", 99, 20f, 20f), 0.001f)
    }

    @Test
    fun flareAndCanisterConstants() {
        assertEquals(20, EquipmentRules.FLARE_LIFETIME_SECONDS)
        assertEquals(12.0, EquipmentRules.FLARE_REVEAL_RADIUS, 0.001)
        assertEquals(5.0, EquipmentRules.CANISTER_RADIUS, 0.001)
        assertEquals(5, EquipmentRules.CANISTER_FREEZE_SECONDS)
        assertEquals(2, EquipmentRules.DEFIB_REVIVE_SECONDS)
        assertEquals(1.0f, EquipmentRules.DEFIB_HEALTH_AFTER, 0.001f)
        assertEquals(100, EquipmentRules.EXO_STAMINA_MAX_ML)
        assertEquals(500, EquipmentRules.EXO_BATTERY_CAP)
    }

    @Test
    fun hypersenseWidensRadar() {
        assertEquals(8, EquipmentRules.soundMemorySeconds("hhfps:hypersense_headset"))
        assertEquals(60.0, EquipmentRules.revealDistance("hhfps:hypersense_headset"), 0.001)
    }
}
