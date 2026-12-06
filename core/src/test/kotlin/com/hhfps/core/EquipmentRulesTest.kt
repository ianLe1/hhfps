package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EquipmentRulesTest {

    @Test
    fun explosiveArmorReducesExplosions() {
        val raw = 40f
        assertEquals(raw * 0.45f, EquipmentRules.explosionDamageAfter("hhfps:reactive_armor", raw), 0.001f)
        assertEquals(raw, EquipmentRules.explosionDamageAfter(null, raw), 0.001f)
        assertEquals(raw, EquipmentRules.explosionDamageAfter("hhfps:mag_deflect", raw), 0.001f)
    }

    @Test
    fun magDeflectUsesChance() {
        assertTrue(EquipmentRules.shouldDeflectBullet("hhfps:mag_deflect", 0.0))
        assertTrue(EquipmentRules.shouldDeflectBullet("hhfps:mag_deflect", 0.149))
        assertFalse(EquipmentRules.shouldDeflectBullet("hhfps:mag_deflect", 0.15))
        assertFalse(EquipmentRules.shouldDeflectBullet(null, 0.0))
        assertFalse(EquipmentRules.shouldDeflectBullet("hhfps:reactive_armor", 0.0))
    }

    @Test
    fun supplyPackHealsAfterCombatCooldown() {
        assertEquals(0f, EquipmentRules.supplyHeal("hhfps:supply_pack", 0, 10f, 20f), 0.001f)
        assertEquals(0f, EquipmentRules.supplyHeal("hhfps:supply_pack", 4, 10f, 20f), 0.001f)
        assertEquals(1f, EquipmentRules.supplyHeal("hhfps:supply_pack", 5, 10f, 20f), 0.001f)
        assertEquals(0.5f, EquipmentRules.supplyHeal("hhfps:supply_pack", 9, 19.5f, 20f), 0.001f)
        assertEquals(0f, EquipmentRules.supplyHeal("hhfps:supply_pack", 9, 20f, 20f), 0.001f)
        assertEquals(0f, EquipmentRules.supplyHeal(null, 99, 1f, 20f), 0.001f)
    }

    @Test
    fun silentBootsSpeed() {
        assertEquals(1.35, EquipmentRules.sneakSpeedMultiplier("hhfps:silent_boots"), 0.001)
        assertEquals(1.0, EquipmentRules.sneakSpeedMultiplier(null), 0.001)
        assertEquals(1.0, EquipmentRules.sneakSpeedMultiplier("hhfps:supply_pack"), 0.001)
    }
}
