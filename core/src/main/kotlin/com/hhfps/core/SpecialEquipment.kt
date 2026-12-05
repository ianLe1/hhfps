package com.hhfps.core

/**
 * The 11-item special equipment pool (P5). Pure data so both the loadout screen and the server
 * validation agree on ids; the actual gameplay effects are implemented per item in the mod.
 */
data class SpecialEquipment(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    /** 1 = first (passive, low risk) batch, 2 = second (state/active) batch. */
    val batch: Int,
) {
    companion object {
        val POOL: List<SpecialEquipment> = listOf(
            SpecialEquipment("hhfps:reactive_armor", "爆反装甲", "爆反", "受到爆炸伤害大幅降低", 1),
            SpecialEquipment("hhfps:mag_deflect", "磁偏转", "磁偏", "子弹有概率偏转", 1),
            SpecialEquipment("hhfps:supply_pack", "综合补给包", "补给", "缓慢回复生命与弹药", 1),
            SpecialEquipment("hhfps:silent_boots", "静步鞋", "静步", "移动噪音降低", 1),
            SpecialEquipment("hhfps:exoskeleton", "外骨骼", "外骨", "冲刺更快、抗摔落", 2),
            SpecialEquipment("hhfps:defibrillator", "起搏器", "起搏", "濒死可自救一次", 2),
            SpecialEquipment("hhfps:rage_serum", "狂暴针剂", "狂暴", "短时增伤提速", 2),
            SpecialEquipment("hhfps:jet_pack", "喷气背包", "喷气", "短距推进滞空", 2),
            SpecialEquipment("hhfps:hypersense_headset", "超感耳机", "超感", "放大附近敌人脚步", 2),
            SpecialEquipment("hhfps:blast_canister", "自爆冷罐", "冷罐", "倒下后爆出冷气烟幕", 2),
            SpecialEquipment("hhfps:flare", "信号弹", "信号", "标记区域并暴露敌人", 2),
        )

        private val byId = POOL.associateBy { it.id }

        fun byId(id: String): SpecialEquipment? = byId[id]

        fun isValid(id: String): Boolean = byId.containsKey(id)

        fun displayNameOf(id: String): String = byId[id]?.displayName ?: id.ifBlank { "未选择" }
    }
}
