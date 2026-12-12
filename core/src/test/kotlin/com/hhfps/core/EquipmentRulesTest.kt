package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Numeric behaviour of the special equipment pool (11 items). */
class EquipmentRulesTest {

    @Test
    fun speedMultipliers() {
        assertEquals(2.0, EquipmentRules.movementSpeedMultiplier("hhfps:exoskeleton"), 1.0e-9)
        assertEquals(2.5, EquipmentRules.movementSpeedMultiplier("hhfps:rage_serum"), 1.0e-9)
        assertEquals(1.0, EquipmentRules.movementSpeedMultiplier(null), 1.0e-9)
        assertEquals(1.0, EquipmentRules.movementSpeedMultiplier("hhfps:mag_deflect"), 1.0e-9)
        assertEquals(1.0, EquipmentRules.movementSpeedBonus("hhfps:exoskeleton"), 1.0e-9)
    }

    @Test
    fun exoBatteryCeilingFollowsStamina() {
        // "电量 = 5x 体力上限": ParCool default 200 stamina -> 1000 battery
        assertEquals(500, EquipmentRules.exoBatteryCap(100.0))
        assertEquals(1000, EquipmentRules.exoBatteryCap(200.0))
        // no stamina information (ParCool missing) keeps the built-in ceiling
        assertEquals(EquipmentRules.EXO_BATTERY_CAP, EquipmentRules.exoBatteryCap(0.0))
        // the per-second delta scales with the cap instead of the constant
        assertEquals(1000, EquipmentRules.batteryAfterTick(999, usingBuff = false, cap = 1000))
        assertTrue(EquipmentRules.batteryAfterTick(500, usingBuff = true, cap = 1000) < 500)
    }

    @Test
    fun exoskeletonBatteryCycle() {
        val cap = EquipmentRules.EXO_BATTERY_CAP
        assertEquals(500, cap)
        // regenerates while idle, drains while using the bonus, clamped at both ends
        assertTrue(EquipmentRules.batteryAfterTick(cap, usingBuff = false) == cap)
        assertTrue(EquipmentRules.batteryAfterTick(0, usingBuff = false) > 0)
        assertTrue(EquipmentRules.batteryAfterTick(100, usingBuff = true) < 100)
        assertEquals(0, EquipmentRules.batteryAfterTick(1, usingBuff = true))
        assertTrue(EquipmentRules.exoskeletonActive("hhfps:exoskeleton", cap))
        assertFalse(EquipmentRules.exoskeletonActive("hhfps:exoskeleton", 0))
        assertFalse(EquipmentRules.exoskeletonActive(null, cap))
        assertTrue(EquipmentRules.hasFallImmunity("hhfps:exoskeleton"))
        assertFalse(EquipmentRules.hasFallImmunity("hhfps:rage_serum"))
    }

    @Test
    fun reactiveArmorConvertsHits() {
        assertTrue(EquipmentRules.reactiveHeals("hhfps:reactive_armor", 0.0))
        assertTrue(EquipmentRules.reactiveHeals("hhfps:reactive_armor", 0.099))
        assertFalse(EquipmentRules.reactiveHeals("hhfps:reactive_armor", 0.10))
        assertFalse(EquipmentRules.reactiveHeals(null, 0.0))
        assertFalse(EquipmentRules.reactiveHeals("hhfps:mag_deflect", 0.0))
        // base implementation keeps raw explosion damage (reactive armor is the heal-on-hit item)
        assertEquals(40f, EquipmentRules.explosionDamageAfter("hhfps:reactive_armor", 40f), 1.0e-4f)
    }

    @Test
    fun magDeflectWalksBetweenOneAndNinetyNine() {
        assertEquals(60, EquipmentRules.nextDeflectChance(50, dodged = true))
        assertEquals(40, EquipmentRules.nextDeflectChance(50, dodged = false))
        assertEquals(EquipmentRules.DEFLECT_MAX, EquipmentRules.nextDeflectChance(95, dodged = true))
        assertEquals(EquipmentRules.DEFLECT_MIN, EquipmentRules.nextDeflectChance(5, dodged = false))
        assertTrue(EquipmentRules.shouldDeflect("hhfps:mag_deflect", 50, 0.49))
        assertFalse(EquipmentRules.shouldDeflect("hhfps:mag_deflect", 50, 0.5))
        assertFalse(EquipmentRules.shouldDeflect(null, 50, 0.0))
        // the bullet helper evaluates against the starting chance
        assertTrue(EquipmentRules.shouldDeflectBullet("hhfps:mag_deflect", 0.2))
        assertFalse(EquipmentRules.shouldDeflectBullet("hhfps:mag_deflect", 0.6))
    }

    @Test
    fun supplyPackHealsAfterCombatCooldown() {
        val pack = "hhfps:supply_pack"
        assertEquals(0f, EquipmentRules.supplyHeal(pack, EquipmentRules.SUPPLY_OOC_SECONDS - 1, 10f, 20f), 1.0e-4f)
        // gradual: at most SUPPLY_REGEN_HP_PER_SECOND per call, never a full instant heal
        assertEquals(
            EquipmentRules.SUPPLY_REGEN_HP_PER_SECOND,
            EquipmentRules.supplyHeal(pack, EquipmentRules.SUPPLY_OOC_SECONDS, 10f, 20f), 1.0e-4f,
        )
        assertEquals(0f, EquipmentRules.supplyHeal(pack, 99, 20f, 20f), 1.0e-4f)
        assertEquals(0f, EquipmentRules.supplyHeal(null, 99, 1f, 20f), 1.0e-4f)
    }

    @Test
    fun hypersenseUsesItsOwnWindowAndRadius() {
        val headset = "hhfps:hypersense_headset"
        assertEquals(EquipmentRules.HYPERSENSE_SOUND_MEMORY_SECONDS, EquipmentRules.soundMemorySeconds(headset))
        assertEquals(RadarRules.SOUND_MEMORY_SECONDS, EquipmentRules.soundMemorySeconds(null))
        assertEquals(EquipmentRules.HYPERSENSE_REVEAL_DISTANCE, EquipmentRules.revealDistance(headset), 1.0e-9)
        assertEquals(RadarRules.MAX_REVEAL_DISTANCE, EquipmentRules.revealDistance(null), 1.0e-9)
    }

    @Test
    fun hypersenseRevealsOnlyForItsWearer() {
        assertTrue(EquipmentRules.hypersenseReveals("hhfps:hypersense_headset", 3, 20.0))
        assertFalse(EquipmentRules.hypersenseReveals(null, 3, 20.0))
        assertFalse(EquipmentRules.hypersenseReveals("hhfps:silent_boots", 3, 20.0))
    }

    @Test
    fun hypersenseRespectsRangeAndSoundWindow() {
        val headset = "hhfps:hypersense_headset"
        val edge = EquipmentRules.HYPERSENSE_REVEAL_DISTANCE
        assertTrue(EquipmentRules.hypersenseReveals(headset, 0, edge))
        assertFalse(EquipmentRules.hypersenseReveals(headset, 0, edge + 0.01))
        assertFalse(EquipmentRules.hypersenseReveals(headset, 0, -1.0))
        val window = EquipmentRules.HYPERSENSE_SOUND_MEMORY_SECONDS
        assertTrue(EquipmentRules.hypersenseReveals(headset, window, 10.0))
        assertFalse(EquipmentRules.hypersenseReveals(headset, window + 1, 10.0))
    }

    @Test
    fun defibrillatorDownedState() {
        val defib = "hhfps:defibrillator"
        assertTrue(EquipmentRules.shouldEnterDowned(defib, alreadyUsed = false))
        assertFalse(EquipmentRules.shouldEnterDowned(defib, alreadyUsed = true))
        assertFalse(EquipmentRules.shouldEnterDowned(null, alreadyUsed = false))
        assertEquals(40, EquipmentRules.DEFIB_DOWNED_TICKS)
        assertEquals(1.0f, EquipmentRules.DEFIB_HEALTH_AFTER)
        assertTrue(EquipmentRules.DEFIB_DOWNED_HEALTH > 0f)
        // countdown: full window at entry, zero once it elapses, never negative
        assertEquals(EquipmentRules.DEFIB_DOWNED_TICKS, EquipmentRules.downedTicksLeft(100, 100))
        assertEquals(20, EquipmentRules.downedTicksLeft(100, 120))
        assertEquals(0, EquipmentRules.downedTicksLeft(100, 140))
        assertEquals(0, EquipmentRules.downedTicksLeft(100, 9999))
    }

    @Test
    fun silentBootsBlockChainedSneakJumps() {
        val boots = "hhfps:silent_boots"
        val lock = EquipmentRules.SILENT_BOOTS_JUMP_LOCK_TICKS
        assertTrue(EquipmentRules.sneakJumpBlocked(boots, true, 0))
        assertTrue(EquipmentRules.sneakJumpBlocked(boots, true, lock))
        assertFalse(EquipmentRules.sneakJumpBlocked(boots, true, lock + 1))
        assertFalse(EquipmentRules.sneakJumpBlocked(boots, false, 0))
        assertFalse(EquipmentRules.sneakJumpBlocked(null, true, 0))
    }

    @Test
    fun exoSlideDecelerationHalves() {
        // negative ADD_MULTIPLIED_TOTAL => deceleration drops by half => roughly double the slide
        assertEquals(-0.5, EquipmentRules.EXO_SLIDE_DECELERATION_MULTIPLIER, 1e-9)
    }

    @Test
    fun dodgeBaseDistanceComesFromConfig() {
        // movement.dodge_blocks in hhfps-client.toml: the exoskeleton still doubles it
        assertEquals(3.0, EquipmentRules.dodgeDistanceBlocks(1.0, 3.0), 1.0e-4)
        assertEquals(6.0, EquipmentRules.dodgeDistanceBlocks(2.0, 3.0), 1.0e-4)
        assertEquals(1.5, EquipmentRules.dodgeDistanceBlocks(1.0, 1.5), 1.0e-4)
    }

    @Test
    fun dodgeIsTwoBlocksAndFourWithExoskeleton() {
        // 默认：2 格 / 12 tick
        assertEquals(2.0, EquipmentRules.dodgeDistanceBlocks(1.0), 1e-9)
        assertEquals(2.0 / 12.0, EquipmentRules.dodgeSpeedPerTick(1.0), 1e-9)
        // 外骨骼 +100% 移速：4 格
        assertEquals(4.0, EquipmentRules.dodgeDistanceBlocks(2.0), 1e-9)
        // 上限 3 倍，防止极端加成把玩家甩出地图
        assertEquals(6.0, EquipmentRules.dodgeDistanceBlocks(5.0), 1e-9)
        assertEquals(2.0, EquipmentRules.dodgeDistanceBlocks(0.5), 1e-9)
    }
}
