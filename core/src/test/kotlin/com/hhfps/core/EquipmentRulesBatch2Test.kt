package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EquipmentRulesBatch2Test {
    @Test
    fun exoskeletonSpeedAndFallImmunity() {
        assertEquals(0.15, EquipmentRules.movementSpeedBonus("hhfps:exoskeleton"), 0.001)
        assertEquals(0.0, EquipmentRules.movementSpeedBonus(null), 0.001)
        assertTrue(EquipmentRules.hasFallImmunity("hhfps:exoskeleton"))
        assertFalse(EquipmentRules.hasFallImmunity("hhfps:silent_boots"))
    }

    @Test
    fun hypersenseWidensRadar() {
        assertEquals(8, EquipmentRules.soundMemorySeconds("hhfps:hypersense_headset"))
        assertEquals(RadarRules.SOUND_MEMORY_SECONDS, EquipmentRules.soundMemorySeconds(null))
        assertTrue(EquipmentRules.revealDistance("hhfps:hypersense_headset") > RadarRules.MAX_REVEAL_DISTANCE)
    }

    @Test
    fun rageTriggersOnlyBelowThresholdAndOffCooldown() {
        assertTrue(EquipmentRules.shouldTriggerRage("hhfps:rage_serum", 6f, 20f, 60))
        assertFalse(EquipmentRules.shouldTriggerRage("hhfps:rage_serum", 6f, 20f, 10))
        assertFalse(EquipmentRules.shouldTriggerRage("hhfps:rage_serum", 15f, 20f, 60))
        assertFalse(EquipmentRules.shouldTriggerRage(null, 1f, 20f, 60))
    }
}
