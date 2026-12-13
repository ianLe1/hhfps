package com.hhfps.common.match

import com.hhfps.HhfpsMod
import com.hhfps.common.loadout.LoadoutService
import com.mojang.authlib.GameProfile
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.common.util.FakePlayerFactory
import java.util.UUID

/**
 * 训练/测试用的「假人」补位。
 *
 * 目的不是做一个会打的 AI，而是让一个真实玩家也能把对局流程跑完整：计分、击杀提示、
 * 阵亡、结束条件都需要有人站在对面。这里用 NeoForge 的 FakePlayer：它是真正的 ServerPlayer，
 * 会被注册进对局、有血量、会被打死、也会被客户端渲染出来，但没有连接，所以不会移动、不会开枪，
 * 只是站在出生点上当靶子。
 *
 * 默认不启用：只有环境变量 `HHFPS_BOTS=<每队数量>` 或 `/hhfps debug bots <数量>` 才会补位。
 */
object BotManager {
    private val bots: MutableMap<UUID, ServerPlayer> = HashMap()
    private val byInstance: MutableMap<MatchInstance, MutableList<ServerPlayer>> = HashMap()

    /** How many bots per team to add when a match starts (0 = disabled). */
    fun perTeamFromEnv(): Int =
        System.getenv("HHFPS_BOTS")?.trim()?.toIntOrNull()?.coerceIn(0, 7) ?: 0

    fun isBot(uuid: UUID): Boolean = bots.containsKey(uuid)

    fun botsOf(instance: MatchInstance): List<ServerPlayer> = byInstance[instance]?.toList() ?: emptyList()

    /**
     * Add [perTeam] bots to every team of [instance]. Called right after the arena is placed, so the
     * fake players spawn inside the match dimension and can be teleported onto the team pads.
     */
    fun fill(instance: MatchInstance, perTeam: Int): Int {
        val level = instance.level ?: return 0
        if (perTeam <= 0) return 0
        var spawned = 0
        for (teamIndex in instance.teams.indices) {
            for (n in 1..perTeam) {
                val name = "BOT${teamIndex + 1}${n}"
                val bot = try {
                    spawn(level, name)
                } catch (t: Throwable) {
                    HhfpsMod.LOGGER.warn("bots: could not spawn {}: {}", name, t.message)
                    continue
                }
                instance.addPlayer(bot, teamIndex)
                MatchManager.registerBot(bot, instance)
                runCatching { instance.teleportToTeamSpawn(bot) }
                    .onFailure { HhfpsMod.LOGGER.warn("bots: teleport of {} failed: {}", name, it.message) }
                runCatching { LoadoutService.giveLoadout(bot) }
                bot.health = bot.maxHealth
                bots[bot.uuid] = bot
                byInstance.getOrPut(instance) { ArrayList() } += bot
                spawned++
            }
        }
        if (spawned > 0) {
            HhfpsMod.LOGGER.info("bots: filled {} bot(s) in {} ({} per team)", spawned, instance.metadata.id, perTeam)
            runCatching { instance.requestHud() }
        }
        return spawned
    }

    private fun spawn(level: ServerLevel, name: String): ServerPlayer {
        val uuid = UUID.nameUUIDFromBytes("hhfps:bot:$name".toByteArray())
        val bot = FakePlayerFactory.get(level, GameProfile(uuid, name))
        if (bot.level() !== level) {
            // the factory may hand back a player parked in the overworld on first use
            runCatching { level.addNewPlayer(bot) }
        }
        return bot
    }

    /** Match over: drop the fake players from the world and forget them. */
    fun clear(instance: MatchInstance) {
        val list = byInstance.remove(instance) ?: return
        for (bot in list) {
            bots.remove(bot.uuid)
            MatchManager.unregisterBot(bot)
            runCatching { bot.discard() }
        }
        if (list.isNotEmpty()) HhfpsMod.LOGGER.info("bots: cleared {} bot(s) from {}", list.size, instance.metadata.id)
    }
}
