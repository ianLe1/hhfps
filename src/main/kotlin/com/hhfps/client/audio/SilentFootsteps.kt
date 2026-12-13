package com.hhfps.client.audio

import com.hhfps.common.equipment.SilentFlag
import net.minecraft.client.Minecraft
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent

/**
 * 静步鞋：把**已经合成好的**脚步声在播放前拦掉。
 *
 * 光取消 `Entity#playStepSound` 是不够的：装了 Presence Footsteps 之后，原版脚步声根本不会被播放，
 * 脚步声是它自己按方块材质合成后直接丢给 SoundEngine 的，所以我们那条 mixin 一次都不会命中
 * （日志里 `silent steps: hook` 从来不出现就是这个原因）。
 *
 * 这里改成在播放阶段判断：只要声音来源是玩家、且落点就贴在某个"静音玩家"身上，就不放。
 * 静音玩家的判定用 `Entity#isSilent()` —— 服务端把静步鞋装备者的这个字段置真，
 * 实体标志位会同步给所有客户端，所以别的玩家那边也能静音。
 */
object SilentFootsteps {
    private const val HORIZONTAL_TOLERANCE = 1.4
    private const val VERTICAL_TOLERANCE = 2.4

    fun onPlaySound(event: PlaySoundEvent) {
        val sound = event.sound ?: return
        if (sound.source != SoundSource.PLAYERS) return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        // 自己的装备状态由配装同步，别人的由实体标志位（服务端设置的 isSilent）同步
        val ownSilent = SilentFlag.clientSilent
        for (player in level.players()) {
            val silent = if (player === mc.player) ownSilent else player.isSilent
            if (!silent) continue
            if (near(sound.x, sound.y, sound.z, player)) {
                event.sound = null
                return
            }
        }
    }

    private fun near(x: Double, y: Double, z: Double, player: Player): Boolean {
        val dx = x - player.x
        val dz = z - player.z
        return dx * dx + dz * dz <= HORIZONTAL_TOLERANCE * HORIZONTAL_TOLERANCE &&
            y >= player.y - VERTICAL_TOLERANCE && y <= player.y + VERTICAL_TOLERANCE
    }
}
