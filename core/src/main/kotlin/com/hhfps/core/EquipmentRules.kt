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

    fun sneakSpeedMultiplier(equipped: String?): Double =
        if (equipped == "hhfps:silent_boots") SILENT_SNEAK_SPEED_MULTIPLIER else 1.0
}
