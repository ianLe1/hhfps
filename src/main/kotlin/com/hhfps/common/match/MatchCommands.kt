package com.hhfps.common.match

import com.hhfps.common.map.MapCatalog
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.event.RegisterCommandsEvent

/**
 * `/hhfps` commands (P1a dev driver):
 *   queue join [map] | queue leave | status | reload
 *   debug start [seconds] | debug startmap | end   (permission level 2)
 */
object MatchCommands {
    fun register(event: RegisterCommandsEvent) {
        val dispatcher: CommandDispatcher<CommandSourceStack> = event.dispatcher
        val root = Commands.literal("hhfps")

        root.then(
            Commands.literal("queue")
                .then(
                    Commands.literal("join")
                        .executes { ctx -> join(ctx.source, null) }
                        .then(
                            Commands.argument("map", StringArgumentType.greedyString())
                                .executes { ctx -> join(ctx.source, StringArgumentType.getString(ctx, "map")) },
                        ),
                )
                .then(Commands.literal("leave").executes { ctx -> leave(ctx.source) }),
        )

        root.then(
            Commands.literal("range")
                .executes { ctx ->
                    val player = ctx.source.playerOrException
                    com.hhfps.common.range.RangeService.enter(player)
                    1
                }
                .then(
                    Commands.literal("leave").executes { ctx ->
                        com.hhfps.common.range.RangeService.leave(ctx.source.playerOrException)
                        1
                    },
                ),
        )

        root.then(
            Commands.literal("rank").executes { ctx ->
                val player = ctx.source.playerOrException
                val s = com.hhfps.common.progress.ProgressionStore.statsOf(player.gameProfile.name)
                ok(
                    ctx.source,
                    "点数 ${s.points} · ${s.rankText()} · 击杀 ${s.kills} / 阵亡 ${s.deaths} · 对局 ${s.matches}（胜 ${s.wins}）",
                )
                com.hhfps.common.progress.ProgressionStore.sendRanking(player)
                1
            },
        )

        root.then(Commands.literal("status").executes { ctx -> status(ctx.source) })
        root.then(Commands.literal("menu").executes { ctx -> menu(ctx.source) })
        root.then(
            Commands.literal("flare").executes { ctx ->
                val player = ctx.source.playerOrException
                if (com.hhfps.common.equipment.SpecialEquipmentService.throwFlare(player)) {
                    ctx.source.sendSuccess({ net.minecraft.network.chat.Component.literal("信号弹已投出") }, false)
                } else {
                    ctx.source.sendFailure(net.minecraft.network.chat.Component.literal("现在不能投信号弹（需要装备信号弹且上一发已熄灭）"))
                }
                1
            },
        )

        root.then(
            Commands.literal("reload")
                .requires { it.hasPermission(2) }
                .executes { ctx ->
                    MapCatalog.reload()
                    ok(ctx.source, "地图已重新加载（${MapCatalog.all().size} 张）")
                },
        )

        root.then(
            Commands.literal("debug")
                .requires { it.hasPermission(2) }
                .then(
                    Commands.literal("bots")
                        .then(
                            Commands.argument("perTeam", IntegerArgumentType.integer(0, 7))
                                .executes { ctx ->
                                    val n = IntegerArgumentType.getInteger(ctx, "perTeam")
                                    val player = ctx.source.playerOrException
                                    val instance = com.hhfps.common.match.MatchManager.instanceOf(player)
                                    if (instance == null) {
                                        ctx.source.sendSystemMessage(Component.literal("你不在对局里"))
                                        0
                                    } else {
                                        val spawned = com.hhfps.common.match.BotManager.fill(instance, n)
                                        ctx.source.sendSystemMessage(
                                            Component.literal("已补位 $spawned 个假人（每队 $n）"),
                                        )
                                        spawned
                                    }
                                },
                        ),
                )
                .then(
                    Commands.literal("start")
                        .executes { ctx -> debugStart(ctx.source, null, null) }
                        .then(
                            Commands.argument("seconds", IntegerArgumentType.integer(5, 1800))
                                .executes { ctx -> debugStart(ctx.source, null, IntegerArgumentType.getInteger(ctx, "seconds")) },
                        ),
                )
                .then(
                    Commands.literal("startmap")
                        .then(
                            Commands.argument("map", StringArgumentType.greedyString())
                                .executes { ctx -> debugStart(ctx.source, StringArgumentType.getString(ctx, "map"), null) },
                        ),
                )
                .then(
                    Commands.literal("equip")
                        .then(
                            Commands.argument("special", StringArgumentType.word())
                                .executes { ctx ->
                                    val player = ctx.source.playerOrException
                                    val id = StringArgumentType.getString(ctx, "special")
                                    if (id == "none") {
                                        player.persistentData.remove("hhfps_special_equip")
                                        com.hhfps.common.loadout.LoadoutStore.set(
                                            player,
                                            com.hhfps.common.loadout.LoadoutStore.get(player).copy(special = ""),
                                        )
                                        com.hhfps.common.equipment.SpecialEquipmentService.resetForNewLoadout(player)
                                        ok(ctx.source, "特殊装备已清空")
                                        return@executes 1
                                    }
                                    val normalized = if (id.contains(":")) id else "hhfps:$id"
                                    if (!com.hhfps.core.SpecialEquipment.isValid(normalized)) {
                                        ctx.source.sendFailure(net.minecraft.network.chat.Component.literal("未知特殊装备: $normalized"))
                                        return@executes 0
                                    }
                                    player.persistentData.putString("hhfps_special_equip", normalized)
                                    com.hhfps.common.loadout.LoadoutStore.set(
                                        player,
                                        com.hhfps.common.loadout.LoadoutStore.get(player).copy(special = normalized),
                                    )
                                    com.hhfps.common.equipment.SpecialEquipmentService.resetForNewLoadout(player)
                                    player.persistentData.putString("hhfps_special_equip", normalized)
                                    ok(ctx.source, "特殊装备已设为 ${com.hhfps.core.SpecialEquipment.displayNameOf(normalized)}")
                                    1
                                },
                        ),
                )
                .then(
                    Commands.literal("genmap")
                        .then(
                            Commands.argument("map", StringArgumentType.greedyString())
                                .executes { ctx -> genMap(ctx.source, StringArgumentType.getString(ctx, "map")) },
                        ),
                ),
        )

        root.then(
            Commands.literal("end")
                .requires { it.hasPermission(2) }
                .executes { ctx -> endAll(ctx.source) },
        )

        dispatcher.register(root)
    }

    private fun join(source: CommandSourceStack, preferred: String?): Int {
        val player = source.player
        if (player == null) {
            return fail(source, "只有玩家可以使用该命令")
        }
        return if (MatchManager.enqueue(player, preferred)) 1 else 0
    }

    private fun leave(source: CommandSourceStack): Int {
        val player = source.player
        if (player == null) return fail(source, "只有玩家可以使用该命令")
        return if (MatchManager.dequeue(player)) 1 else 0
    }

    private fun menu(source: CommandSourceStack): Int {
        val player = source.player ?: return fail(source, "只有玩家可以使用该命令")
        MatchManager.sendQueueStatus(player, open = true)
        return 1
    }

    private fun status(source: CommandSourceStack): Int {
        val matches = MatchManager.activeMatches()
        val text = buildString {
            append("对局数：").append(matches.size).append("；")
            append("队列：").append("（由 /hhfps queue join 加入）")
            matches.forEach { m ->
                append("\n - ").append(m.metadata.id).append(" [").append(m.state).append("] ")
                    .append("队伍分：").append(m.teams.joinToString(",") { it.score.toString() })
            }
        }
        return ok(source, text.ifEmpty { "无进行中对局" })
    }

    private fun debugStart(source: CommandSourceStack, mapId: String?, seconds: Int?): Int {
        val server = source.server
        val ok = MatchManager.debugStart(server, mapId, seconds, source.player)
        return if (ok) ok(source, "调试对局已开始") else fail(source, "无法开始调试对局（检查地图与维度池）")
    }

    private fun genMap(source: CommandSourceStack, mapId: String): Int {
        return runCatching {
            com.hhfps.common.map.DebugMapGenerator.generate(source.level, mapId, "Generated $mapId")
        }.fold(
            onSuccess = { ok(source, "已生成结构地图 $mapId（config/hhfps/nbt + maps）") },
            onFailure = { e -> fail(source, "生成失败：${e.message}") },
        )
    }

    private fun endAll(source: CommandSourceStack): Int {
        MatchManager.endAll()
        return ok(source, "已结束所有对局")
    }

    private fun ok(source: CommandSourceStack, message: String): Int {
        source.sendSuccess({ Component.literal(message) }, false)
        return 1
    }

    private fun fail(source: CommandSourceStack, message: String): Int {
        source.sendFailure(Component.literal(message))
        return 0
    }
}
