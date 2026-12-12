package com.hhfps.registry

import com.hhfps.HhfpsConstants
import net.minecraft.world.item.Item
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister

/**
 * 特殊装备里两件「要拿在手上用」的东西：狂暴针剂与信号弹。
 *
 * 其余 9 件是常驻被动（外骨骼、静步鞋、喷气背包……），第四格只记状态；这两件必须是真的物品，
 * 否则右键没有任何东西可以点。它们由 [com.hhfps.common.loadout.LoadoutService] 发到第 4 格。
 */
object HhfpsItems {
    val ITEMS: DeferredRegister.Items = DeferredRegister.createItems(HhfpsConstants.MOD_ID)

    /** 4. 狂暴针剂：右键注射，[com.hhfps.core.EquipmentRules.RAGE_SERUM_SECONDS] 秒内生效。 */
    val RAGE_SERUM: DeferredItem<Item> = ITEMS.registerSimpleItem("rage_serum", Item.Properties().stacksTo(1))

    /** 10. 信号弹：右键朝准星方向投出，落地后 20 秒标记敌人。 */
    val FLARE: DeferredItem<Item> = ITEMS.registerSimpleItem("flare", Item.Properties().stacksTo(4))

    fun register(bus: IEventBus) {
        ITEMS.register(bus)
    }
}
