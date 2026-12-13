package com.hhfps.common.equipment

import com.hhfps.core.Loadout
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player

/**
 * 静步鞋「行动无声」的判定。
 *
 * 之前这里把玩家的 [Entity.isSilent] 设成 true，结果完全没效果：原版的脚步声
 * （`Entity#playStepSound` → `Level#playSound`）根本不读那个字段，它只用于其它实体对玩家的感知。
 * 所以声音必须在派发点拦下来，而且**两边都要拦**：服务端这一份决定了别的玩家能不能听见，
 * 客户端这一份决定自己能不能听见。
 *
 * 服务端的装备状态直接读玩家数据；客户端读不到 `persistentData`（那是服务端独有的），
 * 因此由 [com.hhfps.client.loadout.LoadoutController] 每 tick 把同步过来的配装刷到 [clientSilent]。
 */
object SilentFlag {
    const val SILENT_BOOTS = "hhfps:silent_boots"

    /** Mirrors the client's own loadout; refreshed every client tick. */
    @Volatile
    var clientSilent: Boolean = false

    /** Called by the client with the loadout it currently shows/edits. */
    fun refresh(loadout: Loadout) {
        clientSilent = loadout.special == SILENT_BOOTS
    }

    fun isSilent(entity: Entity): Boolean {
        val player = entity as? Player ?: return false
        if (player.level().isClientSide) return clientSilent
        return player is ServerPlayer && SpecialEquipmentService.isEquipped(player, SILENT_BOOTS)
    }
}
