package com.hhfps.core

/**
 * Numeric rules for the first batch of special equipment (P5). Pure functions so the balance is
 * unit-testable and the mod side only wires them to events.
 */
object EquipmentRules {
    /** 爆反装甲: fraction of explosion damage removed. */
    const val EXPLOSION_REDUCTION = 0.55

    /** 磁偏转: chance a bullet is deflected (no damage). */
    const val DEFLECT_CHANCE = 0.15

    /** 综合补给包: health restored per second while out of combat. */
    const val SUPPLY_HEAL_PER_SECOND = 1.0f

    /** 综合补给包: seconds after taking damage before healing resumes. */
    const val SUPPLY_COMBAT_COOLDOWN_SECONDS = 5

    /** 静步鞋: sneaking speed multiplier (and no footstep noise at all). */
    const val SILENT_SNEAK_SPEED_MULTIPLIER = 1.35

    fun explosionDamageAfter(equipped: String?, raw: Float): Float {
        if (equipped != "hhfps:reactive_armor") return raw
        return raw * (1.0 - EXPLOSION_REDUCTION).toFloat()
    }

    /** `roll` is a 0..1 random value; true means the bullet is deflected. */
    fun shouldDeflectBullet(equipped: String?, roll: Double): Boolean =
        equipped == "hhfps:mag_deflect" && roll < DEFLECT_CHANCE

    fun supplyHeal(equipped: String?, secondsSinceDamage: Int, currentHealth: Float, maxHealth: Float): Float {
        if (equipped != "hhfps:supply_pack") return 0f
        if (secondsSinceDamage < SUPPLY_COMBAT_COOLDOWN_SECONDS) return 0f
        if (currentHealth >= maxHealth) return 0f
        return SUPPLY_HEAL_PER_SECOND.coerceAtMost(maxHealth - currentHealth)
    }

    /** 外骨骼: extra movement speed (fraction) and fall-damage immunity. */
    const val EXOSKELETON_SPEED_BONUS = 0.15

    /** 起搏器: health fraction restored when it self-revives. */
    const val DEFIB_HEAL_FRACTION = 0.4

    /** 狂暴针剂: triggers below this health fraction, once per cooldown. */
    const val RAGE_HEALTH_THRESHOLD = 0.4f
    const val RAGE_COOLDOWN_SECONDS = 60
    const val RAGE_DURATION_SECONDS = 5

    /** 超感耳机: wider/longer sound radar. */
    const val HYPERSENSE_SOUND_MEMORY_SECONDS = 8
    const val HYPERSENSE_REVEAL_DISTANCE = 140.0

    /** 自爆冷罐: smoke radius on death. */
    const val CANISTER_SMOKE_RADIUS = 5.0

    /** 信号弹: period and radius of the automatic team-wide flare ping. */
    const val FLARE_PERIOD_SECONDS = 45
    const val FLARE_RADIUS = 40.0

    fun hasFallImmunity(equipped: String?): Boolean = equipped == "hhfps:exoskeleton"

    fun movementSpeedBonus(equipped: String?): Double =
        if (equipped == "hhfps:exoskeleton") EXOSKELETON_SPEED_BONUS else 0.0

    fun soundMemorySeconds(equipped: String?): Int =
        if (equipped == "hhfps:hypersense_headset") HYPERSENSE_SOUND_MEMORY_SECONDS else RadarRules.SOUND_MEMORY_SECONDS

    fun revealDistance(equipped: String?): Double =
        if (equipped == "hhfps:hypersense_headset") HYPERSENSE_REVEAL_DISTANCE else RadarRules.MAX_REVEAL_DISTANCE

    fun shouldTriggerRage(equipped: String?, health: Float, maxHealth: Float, secondsSinceLastRage: Int): Boolean =
        equipped == "hhfps:rage_serum" && maxHealth > 0f &&
            health / maxHealth <= RAGE_HEALTH_THRESHOLD && secondsSinceLastRage >= RAGE_COOLDOWN_SECONDS

    fun sneakSpeedMultiplier(equipped: String?): Double =
        if (equipped == "hhfps:silent_boots") SILENT_SNEAK_SPEED_MULTIPLIER else 1.0
}
