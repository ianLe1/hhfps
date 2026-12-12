package com.hhfps.core

/**
 * Numeric rules for the 11 special-equipment items, exactly as specified by the user.
 * Pure functions so the balance stays unit-testable; the mod side only wires them to events.
 */
object EquipmentRules {
    // ---- 1. 战术外骨骼 exoskeleton: +100% speed, stamina(100ml) <-> battery (cap 5x), +1%/s regen
    const val EXO_SPEED_MULTIPLIER = 2.0
    const val EXO_STAMINA_MAX_ML = 100
    const val EXO_BATTERY_CAP = EXO_STAMINA_MAX_ML * 5      // 500
    /**
     * 翻滚（ParCool `Dodge`）的固定时长：`Dodge.canContinue` 里是 `getDoingTick() < 12`，
     * 也就是说动作期间每 tick 都被 `BehaviorEnforcer` 钉住速度，位移 ≈ 速度 × 12 tick。
     */
    const val DODGE_TICKS = 12

    /** 默认翻滚距离（格）。外骨骼 / 狂暴这类移速加成按比例放大：+100% 移速 → 4 格。 */
    const val DODGE_BLOCKS_DEFAULT = 2.0

    /** 翻滚距离：以默认 2 格为基准，跟着移速倍率走，最多按 3 倍算（避免长枪冲刺时飞出去）。 */
    fun dodgeDistanceBlocks(
        speedRatio: Double,
        baseBlocks: Double = DODGE_BLOCKS_DEFAULT,
    ): Double = baseBlocks * speedRatio.coerceIn(1.0, 3.0)

    /** 翻滚时每 tick 应该给的速度（格/tick），供 ParCool 的 `Dodge` 注入直接使用。 */
    fun dodgeSpeedPerTick(
        speedRatio: Double,
        baseBlocks: Double = DODGE_BLOCKS_DEFAULT,
    ): Double = dodgeDistanceBlocks(speedRatio, baseBlocks) / DODGE_TICKS

    /**
     * 外骨骼"滑铲距离 +100%": ParCool 没有滑铲距离属性，只有 `slide_down_deceleration`。
     * 把减速按乘算下调 50%，滑铲就能滑出大约两倍的距离。
     */
    const val EXO_SLIDE_DECELERATION_MULTIPLIER = -0.5

    const val EXO_BATTERY_MULTIPLIER = 5
    const val EXO_REGEN_PERCENT_PER_SECOND = 1.0            // of the cap
    const val EXO_DRAIN_PERCENT_PER_SECOND = 2.0            // while the bonus is being used

    // ---- 2. 起搏器 defibrillator: self-revive takes 2s and ends with 1 HP
    const val DEFIB_REVIVE_SECONDS = 2
    const val DEFIB_HEALTH_AFTER = 1.0f
    /** 起搏器: 倒地阶段持续的 tick 数，结束时才回 1 血。 */
    const val DEFIB_DOWNED_TICKS = DEFIB_REVIVE_SECONDS * 20
    /** 起搏器: 倒地期间保持的血量（不能是 0，否则立刻判死）。 */
    const val DEFIB_DOWNED_HEALTH = 0.5f

    // ---- 3. 综合补给包 supply_pack: kill => full heal; 20s out of combat => full heal + ammo
    const val SUPPLY_OOC_SECONDS = 20

    /** 综合补给包脱战后每秒回复的生命值（回满需要一段时间，而不是瞬间满血）。 */
    const val SUPPLY_REGEN_HP_PER_SECOND = 2.0f

    // ---- 4. 狂暴针剂 rage_serum: +150% speed, -1 HP/s
    const val RAGE_SPEED_MULTIPLIER = 2.5
    const val RAGE_HEALTH_COST_PER_SECOND = 1.0f

    /** 狂暴针剂注射后的持续时间（秒）：右键一针，到期自动结束。 */
    const val RAGE_SERUM_SECONDS = 20

    /** 狂暴针剂: +50% reload speed, i.e. a reload finishes in 1/1.5 of its normal time. */
    const val RAGE_RELOAD_SPEED_MULTIPLIER = 1.5

    /** Milliseconds the reload timer is pulled back for a [reloadMillis]-long reload while raging. */
    fun rageReloadSavingMillis(reloadMillis: Long): Long {
        if (reloadMillis <= 0L) return 0L
        return (reloadMillis * (1.0 - 1.0 / RAGE_RELOAD_SPEED_MULTIPLIER)).toLong()
    }

    // ---- 6. 喷气背包 jet_pack
    const val JET_BOOST = 0.75

    // ---- 7. 超感耳机 hypersense_headset: every noise the ears can reach
    const val HYPERSENSE_REVEAL_DISTANCE = 60.0
    const val HYPERSENSE_SOUND_MEMORY_SECONDS = 8

    // ---- 8. 爆反装甲 reactive_armor: 10% chance to convert the hit into healing
    const val REACTIVE_HEAL_CHANCE = 0.10

    // ---- 9. 自爆冷罐 blast_canister: 5 block freeze ring, enemies frozen+slowed for 5s
    const val CANISTER_RADIUS = 5.0
    const val CANISTER_FREEZE_SECONDS = 5

    // ---- 10. 信号弹 flare: 20s marker, shares nearby enemies with the team
    /** 静步鞋: minimum ticks between two jumps while sneak-walking. */
    const val SILENT_BOOTS_JUMP_LOCK_TICKS = 12

    const val FLARE_LIFETIME_SECONDS = 20
    const val FLARE_REVEAL_RADIUS = 12.0

    // ---- 11. 磁偏转装甲 mag_deflect: dodge starts 50%, +10 per dodge, -10 per hit, 1..99
    const val DEFLECT_START = 50
    const val DEFLECT_STEP = 10
    const val DEFLECT_MIN = 1
    const val DEFLECT_MAX = 99

    /** Generic chance helper kept for callers that only need a roll test. */
    const val DEFLECT_CHANCE = 0.15

    /** 静步鞋: no sound at all; cannot bunny-hop while crouch-walking. */
    const val SILENT_SNEAK_SPEED_MULTIPLIER = 1.0

    fun hasFallImmunity(equipped: String?): Boolean = equipped == "hhfps:exoskeleton"

    fun movementSpeedMultiplier(equipped: String?): Double = when (equipped) {
        "hhfps:exoskeleton" -> EXO_SPEED_MULTIPLIER
        "hhfps:rage_serum" -> RAGE_SPEED_MULTIPLIER
        else -> 1.0
    }

    fun movementSpeedBonus(equipped: String?): Double = movementSpeedMultiplier(equipped) - 1.0

    /** 外骨骼 speed bonus only applies while the battery still has charge. */
    fun exoskeletonActive(equipped: String?, battery: Int): Boolean =
        equipped == "hhfps:exoskeleton" && battery > 0

    fun batteryAfterTick(battery: Int, usingBuff: Boolean, cap: Int = EXO_BATTERY_CAP): Int {
        val safeCap = cap.coerceAtLeast(1)
        val deltaPercent = if (usingBuff) EXO_DRAIN_PERCENT_PER_SECOND else EXO_REGEN_PERCENT_PER_SECOND
        val delta = (safeCap * deltaPercent / 100.0).toInt().coerceAtLeast(1)
        return (if (usingBuff) battery - delta else battery + delta).coerceIn(0, safeCap)
    }

    /**
     * Exoskeleton battery ceiling: the spec ties it to the wearer's stamina ceiling
     * ("电量 = 5×体力上限"), so a ParCool stamina buff raises the battery too.
     */
    fun exoBatteryCap(staminaMax: Double): Int {
        if (staminaMax <= 0.0) return EXO_BATTERY_CAP
        return (staminaMax * EXO_BATTERY_MULTIPLIER).toInt().coerceAtLeast(1)
    }

    fun soundMemorySeconds(equipped: String?): Int =
        if (equipped == "hhfps:hypersense_headset") HYPERSENSE_SOUND_MEMORY_SECONDS else RadarRules.SOUND_MEMORY_SECONDS

    /**
     * 超感耳机: an enemy is revealed when their sound is reachable, i.e. inside the headset's
     * listening radius, regardless of field of view or walls.
     */
    fun hypersenseReveals(equipped: String?, secondsSinceSound: Int, distance: Double): Boolean {
        if (equipped != "hhfps:hypersense_headset") return false
        if (distance < 0 || distance > HYPERSENSE_REVEAL_DISTANCE) return false
        return secondsSinceSound in 0..HYPERSENSE_SOUND_MEMORY_SECONDS
    }

    /** 静步鞋: while sneak-walking jumps cannot be chained (used by the jump guard). */
    fun sneakJumpBlocked(equipped: String?, sneaking: Boolean, ticksSinceLastJump: Int): Boolean {
        if (equipped != "hhfps:silent_boots") return false
        if (!sneaking) return false
        return ticksSinceLastJump in 0..SILENT_BOOTS_JUMP_LOCK_TICKS
    }

    fun revealDistance(equipped: String?): Double =
        if (equipped == "hhfps:hypersense_headset") HYPERSENSE_REVEAL_DISTANCE else RadarRules.MAX_REVEAL_DISTANCE

    /** 起搏器: a lethal hit puts the wearer into the downed state once per life. */
    fun shouldEnterDowned(equipped: String?, alreadyUsed: Boolean): Boolean =
        equipped == "hhfps:defibrillator" && !alreadyUsed

    /** Ticks left before the downed wearer gets back up (never negative). */
    fun downedTicksLeft(enteredAt: Long, now: Long): Int {
        val elapsed = now - enteredAt
        return (DEFIB_DOWNED_TICKS - elapsed).coerceIn(0, DEFIB_DOWNED_TICKS.toLong()).toInt()
    }

    /** 爆反装甲: 10% of incoming hits are converted into healing instead. */
    fun reactiveHeals(equipped: String?, roll: Double): Boolean =
        equipped == "hhfps:reactive_armor" && roll < REACTIVE_HEAL_CHANCE

    /** 磁偏转装甲: chance evolves after every hit / dodge. */
    fun nextDeflectChance(current: Int, dodged: Boolean): Int {
        val next = if (dodged) current + DEFLECT_STEP else current - DEFLECT_STEP
        return next.coerceIn(DEFLECT_MIN, DEFLECT_MAX)
    }

    fun shouldDeflect(equipped: String?, chancePercent: Int, roll: Double): Boolean =
        equipped == "hhfps:mag_deflect" && roll * 100.0 < chancePercent.coerceIn(DEFLECT_MIN, DEFLECT_MAX)

    fun sneakSpeedMultiplier(equipped: String?): Double =
        if (equipped == "hhfps:silent_boots") SILENT_SNEAK_SPEED_MULTIPLIER else 1.0

    /** Kept for callers that still want the old boolean helpers. */
    fun explosionDamageAfter(equipped: String?, raw: Float): Float = raw

    fun shouldDeflectBullet(equipped: String?, roll: Double): Boolean = shouldDeflect(equipped, DEFLECT_START, roll)

    /**
     * 综合补给包：脱战 [SUPPLY_OOC_SECONDS] 秒后开始回血，每秒 [SUPPLY_REGEN_HP_PER_SECOND] 点，
     * 直到回满。原来这里一次就返回「缺多少补多少」，实测手感是脱战一过立刻满血。
     */
    fun supplyHeal(equipped: String?, secondsSinceDamage: Int, currentHealth: Float, maxHealth: Float): Float {
        if (equipped != "hhfps:supply_pack") return 0f
        if (secondsSinceDamage < SUPPLY_OOC_SECONDS) return 0f
        return (maxHealth - currentHealth).coerceIn(0f, SUPPLY_REGEN_HP_PER_SECOND)
    }

    fun shouldTriggerRage(equipped: String?, health: Float, maxHealth: Float, secondsSinceLastRage: Int): Boolean =
        equipped == "hhfps:rage_serum" && health > RAGE_HEALTH_COST_PER_SECOND
}
