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
            SpecialEquipment("hhfps:reactive_armor", "爆反装甲", "爆反", "10% 概率把敌方伤害转换为等量治疗", 1),
            SpecialEquipment("hhfps:mag_deflect", "磁偏转装甲", "磁偏", "初始闪避 50%，每次闪避+10%、被命中-10%，范围 1%~99%", 1),
            SpecialEquipment("hhfps:supply_pack", "综合补给包", "补给", "击倒可补满血量；脱战 20 秒自动补满血量与弹药（含枪内子弹）", 1),
            SpecialEquipment("hhfps:silent_boots", "静步鞋", "静步", "行动时不会发出任何声音；蹲走时不能连续跳跃", 1),
            SpecialEquipment("hhfps:exoskeleton", "战术外骨骼", "外骨", "移速+100%，翻滚/滑铲距离+100%；体力可转电量（上限 5 倍体力），每秒回电 1%，电量耗尽则禁用增益", 2),
            SpecialEquipment("hhfps:defibrillator", "战术体内起搏器", "起搏", "倒地后可自救，耗时 2 秒，完成后血量为 1 点", 2),
            SpecialEquipment("hhfps:rage_serum", "狂暴针剂", "狂暴", "移速+150%、换弹+50%、每秒-1 血、体力恢复+50%、散布恢复+50%，大幅提升后坐力控制与精准度", 2),
            SpecialEquipment("hhfps:jet_pack", "喷气背包", "喷气", "空中可向当前移动方向喷气，落地重置，不能连续喷气", 2),
            SpecialEquipment("hhfps:hypersense_headset", "超感耳机", "超感", "收集并标记所有发出声音且声音可达的敌人，实时同步小地图", 2),
            SpecialEquipment("hhfps:blast_canister", "自爆冷罐", "冷罐", "死亡后产生半径 5 格冰冻圈，范围内敌人冰冻并减速 5 秒", 2),
            SpecialEquipment("hhfps:flare", "信号弹", "信号", "发射信号弹，存续 20 秒不掉落消失，标记附近敌人并与队友共享", 2),
        )

        private val byId = POOL.associateBy { it.id }

        fun byId(id: String): SpecialEquipment? = byId[id]

        fun isValid(id: String): Boolean = byId.containsKey(id)

        fun displayNameOf(id: String): String = byId[id]?.displayName ?: id.ifBlank { "未选择" }
    }
}
