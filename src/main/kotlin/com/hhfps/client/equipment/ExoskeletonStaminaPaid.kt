package com.hhfps.client.equipment

import com.hhfps.client.ClientState
import com.hhfps.common.parkour.ParkourBridge
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries

/**
 * 外骨骼「有电时不消耗体力」的客户端半边。
 *
 * ParCool 的体力是客户端本地模拟并驱动 HUD 与动作判定的，服务端补满只能改服务端那份，
 * 玩家看到的体力条和翻滚判定仍然按本地那份走（所以只做服务端时会觉得"还在掉体力"）。
 * 这里在客户端每 tick 把本地体力补回上限，服务端那份由 SpecialEquipmentService 同步抵扣电量。
 */
object ExoskeletonStaminaPaid {
    private const val EXOSKELETON = "hhfps:exoskeleton"

    fun tick(mc: Minecraft) {
        val player = mc.player ?: return
        if (ClientState.specialBattery <= 0) return
        val stack = player.inventory.getItem(3)
        if (stack.isEmpty) return
        if (BuiltInRegistries.ITEM.getKey(stack.item).toString() != EXOSKELETON) return
        val ceiling = ParkourBridge.staminaMax(player) ?: return
        val current = ParkourBridge.staminaValue(player) ?: return
        if (current < ceiling) ParkourBridge.refillStamina(player, ceiling)
    }
}
