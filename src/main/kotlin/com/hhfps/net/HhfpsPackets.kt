package com.hhfps.net

import com.hhfps.HhfpsConstants
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadHandler
import org.slf4j.LoggerFactory

/**
 * Network channel bootstrap for HHFPS.
 *
 * Protocol conventions (documented in docs/schemas.md):
 *  - channel version string is bumped whenever payload shapes change; clients with a
 *    mismatched channel version are refused at join time.
 *  - S2C payloads are "state snapshots" or "event pings"; C2S payloads are intents that the
 *    server always validates (never trust the client).
 */
object HhfpsPackets {
    private val LOGGER = LoggerFactory.getLogger("hhfps/net")
    const val CHANNEL_VERSION: String = "1"

    fun register(event: RegisterPayloadHandlersEvent) {
        val registrar = event.registrar(CHANNEL_VERSION)

        registrar.playToClient(
            SpecialStatePayload.TYPE,
            SpecialStatePayload.STREAM_CODEC,
            object : IPayloadHandler<SpecialStatePayload> {
                override fun handle(payload: SpecialStatePayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork {
                        com.hhfps.client.ClientState.onSpecialState(payload.battery, payload.cap, payload.active)
                    }
                }
            },
        )

        registrar.playToClient(
            RangeStatePayload.TYPE,
            RangeStatePayload.STREAM_CODEC,
            object : IPayloadHandler<RangeStatePayload> {
                override fun handle(payload: RangeStatePayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.ClientState.onRangeState(payload.inRange) }
                }
            },
        )

        registrar.playToClient(
            MatchStatePayload.TYPE,
            MatchStatePayload.STREAM_CODEC,
            object : IPayloadHandler<MatchStatePayload> {
                override fun handle(payload: MatchStatePayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.MatchUi.handleMatchState(payload.state) }
                }
            },
        )

        registrar.playToServer(
            JetBoostPayload.TYPE,
            JetBoostPayload.STREAM_CODEC,
            object : IPayloadHandler<JetBoostPayload> {
                override fun handle(payload: JetBoostPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    val player = context.player() as? net.minecraft.server.level.ServerPlayer ?: return
                    context.enqueueWork {
                        com.hhfps.common.equipment.SpecialEquipmentService.requestJetBoost(player)
                    }
                }
            },
        )

        registrar.playToServer(
            QueueJoinPayload.TYPE,
            QueueJoinPayload.STREAM_CODEC,
            object : IPayloadHandler<QueueJoinPayload> {
                override fun handle(payload: QueueJoinPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    // P0 stub: the matchmaking service (P1) will consume this intent.
                    LOGGER.debug("queue join request, preferred map={}", payload.preferredMap)
                }
            },
        )

        registrar.playToClient(
            LoadingOverlayPayload.TYPE,
            LoadingOverlayPayload.STREAM_CODEC,
            object : IPayloadHandler<LoadingOverlayPayload> {
                override fun handle(
                    payload: LoadingOverlayPayload,
                    context: net.neoforged.neoforge.network.handling.IPayloadContext,
                ) {
                    com.hhfps.client.ClientState.loadingOverlayText = if (payload.show) payload.text else null
                    LOGGER.info("client received loading_overlay show={} text={}", payload.show, payload.text)
                    if (payload.show) {
                        // dev sync probe: answer S2C with a C2S ack so both directions are exercised
                        runCatching {
                            net.neoforged.neoforge.network.PacketDistributor.sendToServer(SyncTestPayload("ack:" + payload.text))
                        }
                    }
                }
            },
        )

        registrar.playToServer(
            SyncTestPayload.TYPE,
            SyncTestPayload.STREAM_CODEC,
            object : IPayloadHandler<SyncTestPayload> {
                override fun handle(
                    payload: SyncTestPayload,
                    context: net.neoforged.neoforge.network.handling.IPayloadContext,
                ) {
                    LOGGER.info("server received sync ack from client: {}", payload.message)
                }
            },
        )

        registrar.playToClient(
            QueueStatusPayload.TYPE,
            QueueStatusPayload.STREAM_CODEC,
            object : IPayloadHandler<QueueStatusPayload> {
                override fun handle(
                    payload: QueueStatusPayload,
                    context: net.neoforged.neoforge.network.handling.IPayloadContext,
                ) {
                    context.enqueueWork { com.hhfps.client.MatchUi.handleStatus(payload) }
                }
            },
        )

        registrar.playToClient(
            MatchAssignedPayload.TYPE,
            MatchAssignedPayload.STREAM_CODEC,
            object : IPayloadHandler<MatchAssignedPayload> {
                override fun handle(payload: MatchAssignedPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.ClientState.onMatchAssigned(payload.mapName, payload.mode, payload.teamIndex, payload.teams, payload.teamSize) }
                }
            },
        )

        registrar.playToClient(
            MatchHudPayload.TYPE,
            MatchHudPayload.STREAM_CODEC,
            object : IPayloadHandler<MatchHudPayload> {
                override fun handle(payload: MatchHudPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.ClientState.matchHud = payload }
                }
            },
        )

        registrar.playToClient(
            KillFeedPayload.TYPE,
            KillFeedPayload.STREAM_CODEC,
            object : IPayloadHandler<KillFeedPayload> {
                override fun handle(payload: KillFeedPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork {
                        com.hhfps.client.ClientState.pushKill(payload.killer, payload.victim)
                    }
                }
            },
        )

        registrar.playToServer(
            SetLoadoutPayload.TYPE,
            SetLoadoutPayload.STREAM_CODEC,
            object : IPayloadHandler<SetLoadoutPayload> {
                override fun handle(payload: SetLoadoutPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    val player = context.player() as? net.minecraft.server.level.ServerPlayer ?: return
                    context.enqueueWork {
                        com.hhfps.common.loadout.LoadoutService.handleSetCode(player, payload.code)
                    }
                }
            },
        )

        registrar.playToServer(
            GunAttachQueryPayload.TYPE,
            GunAttachQueryPayload.STREAM_CODEC,
            object : IPayloadHandler<GunAttachQueryPayload> {
                override fun handle(payload: GunAttachQueryPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    val player = context.player() as? net.minecraft.server.level.ServerPlayer ?: return
                    context.enqueueWork {
                        val entries = com.hhfps.common.loadout.TaczBridge.allowedAttachments(payload.gunId)
                            .joinToString("\n") { (id, type) -> "$id|$type" }
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                            player,
                            GunAttachmentsPayload(payload.gunId, entries),
                        )
                    }
                }
            },
        )

        registrar.playToClient(
            ProgressionPayload.TYPE,
            ProgressionPayload.STREAM_CODEC,
            object : IPayloadHandler<ProgressionPayload> {
                override fun handle(payload: ProgressionPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork {
                        com.hhfps.client.ClientState.progression = payload.entries
                        com.hhfps.client.loadout.GunListCache.saveProgression(payload.entries)
                    }
                }
            },
        )

        registrar.playToClient(
            RadarPayload.TYPE,
            RadarPayload.STREAM_CODEC,
            object : IPayloadHandler<RadarPayload> {
                override fun handle(payload: RadarPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.ClientState.radar = payload.markers }
                }
            },
        )

        registrar.playToClient(
            GunCatalogPayload.TYPE,
            GunCatalogPayload.STREAM_CODEC,
            object : IPayloadHandler<GunCatalogPayload> {
                override fun handle(payload: GunCatalogPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork {
                        com.hhfps.client.ClientState.onCatalog(payload.entries)
                        val counts = payload.entries.split('\n').filter { it.contains('|') }
                            .groupingBy { it.substringBefore('|') }.eachCount()
                        LOGGER.info("gun catalog received: {} ({} primary, {} secondary, {} tactical, {} special)",
                            counts.values.sum(), counts["primary"] ?: 0, counts["secondary"] ?: 0,
                            counts["tactical"] ?: 0, counts["special"] ?: 0)
                        com.hhfps.client.loadout.GunListCache.saveCatalog(payload.entries)
                    }
                }
            },
        )

        registrar.playToClient(
            GunAttachmentsPayload.TYPE,
            GunAttachmentsPayload.STREAM_CODEC,
            object : IPayloadHandler<GunAttachmentsPayload> {
                override fun handle(payload: GunAttachmentsPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork { com.hhfps.client.ClientState.onGunAttachments(payload.gunId, payload.entries) }
                }
            },
        )

        registrar.playToClient(
            LoadoutSyncPayload.TYPE,
            LoadoutSyncPayload.STREAM_CODEC,
            object : IPayloadHandler<LoadoutSyncPayload> {
                override fun handle(payload: LoadoutSyncPayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    context.enqueueWork {
                        com.hhfps.client.ClientState.onLoadoutSync(payload.code, payload.message)
                        com.hhfps.client.ClientState.knownGuns = payload.guns
                        com.hhfps.client.loadout.GunListCache.save(payload.guns)
                        com.hhfps.client.HhfpsClient.syncPendingLoadout(payload.code)
                        com.hhfps.client.HhfpsClient.maybeAutoLoadout()
                        LOGGER.info(
                            "loadout sync: ok={} guns={} code={} msg={}",
                            payload.ok, payload.guns.lines().count { it.isNotBlank() },
                            payload.code.take(24), payload.message,
                        )
                    }
                }
            },
        )

        registrar.playToServer(
            QueueActionPayload.TYPE,
            QueueActionPayload.STREAM_CODEC,
            object : IPayloadHandler<QueueActionPayload> {
                override fun handle(
                    payload: QueueActionPayload,
                    context: net.neoforged.neoforge.network.handling.IPayloadContext,
                ) {
                    val player = context.player() as? net.minecraft.server.level.ServerPlayer ?: return
                    context.enqueueWork {
                        com.hhfps.common.match.MatchManager.onQueueAction(payload.action, payload.preferredMap, player)
                    }
                }
            },
        )
    }

    /** S2C: coarse match lifecycle state broadcast (P1 expands this into a full snapshot). */
    /**
     * S2C: whether the player is standing in the practice range.
     *
     * The lobby world hosts the range too, so the client cannot tell the two areas apart from its own
     * position (both are the same dimension a few hundred blocks apart). The server knows, and the
     * client uses this to decide whether the menu overlay belongs on screen.
     */
    /**
     * S2C: 特殊装备的实时状态（目前是外骨骼电量）。
     *
     * 电量原本只存在服务端的 `persistentData` 里，客户端拿不到，所以界面上完全看不出"电力系统"，
     * 而大厅里又没有任何一秒级的 upkeep 在跑（只在靶场/对局里才有），因此表现为"电力系统没实装"。
     */
    class SpecialStatePayload(val battery: Int, val cap: Int, val active: Boolean) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<SpecialStatePayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<SpecialStatePayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("special_state"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SpecialStatePayload> =
                StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, SpecialStatePayload::battery,
                    ByteBufCodecs.VAR_INT, SpecialStatePayload::cap,
                    ByteBufCodecs.BOOL, SpecialStatePayload::active,
                    ::SpecialStatePayload,
                )
        }
    }

    class RangeStatePayload(val inRange: Boolean) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<RangeStatePayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<RangeStatePayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("range_state"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, RangeStatePayload> =
                StreamCodec.composite(
                    ByteBufCodecs.BOOL, RangeStatePayload::inRange, ::RangeStatePayload,
                )
        }
    }

    class MatchStatePayload(val state: Int) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<MatchStatePayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<MatchStatePayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("match_state"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, MatchStatePayload> =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, MatchStatePayload::state, ::MatchStatePayload)
        }
    }

    /**
     * S2C: authoritative scoreboard snapshot for the in-match HUD (~1/s plus every score change).
     * All numbers are server-side truth; the client only renders them.
     */
    class MatchHudPayload(
        val running: Boolean,
        val timeLeftSeconds: Int,
        val scoreLimit: Int,
        val scores: IntArray,
        val myTeam: Int,
        val myKills: Int,
        val myDeaths: Int,
        val alivePlayers: Int,
    ) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<MatchHudPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<MatchHudPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("match_hud"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, MatchHudPayload> = StreamCodec.of(
                { buf: RegistryFriendlyByteBuf, p: MatchHudPayload ->
                    buf.writeBoolean(p.running)
                    buf.writeVarInt(p.timeLeftSeconds)
                    buf.writeVarInt(p.scoreLimit)
                    buf.writeByte(p.scores.size)
                    p.scores.forEach { buf.writeVarInt(it) }
                    buf.writeByte(p.myTeam + 2)
                    buf.writeVarInt(p.myKills)
                    buf.writeVarInt(p.myDeaths)
                    buf.writeVarInt(p.alivePlayers)
                },
                { buf: RegistryFriendlyByteBuf ->
                    val running = buf.readBoolean()
                    val timeLeft = buf.readVarInt()
                    val limit = buf.readVarInt()
                    val n = buf.readByte().toInt()
                    val scores = IntArray(n) { buf.readVarInt() }
                    val myTeam = buf.readByte().toInt() - 2
                    val kills = buf.readVarInt()
                    val deaths = buf.readVarInt()
                    val alive = buf.readVarInt()
                    MatchHudPayload(running, timeLeft, limit, scores, myTeam, kills, deaths, alive)
                },
            )

            /** Payload that tells the client to hide the HUD (match finished / left). */
            fun idle(): MatchHudPayload = MatchHudPayload(false, 0, 0, IntArray(0), -1, 0, 0, 0)
        }
    }

    /** S2C: "you are in a match" banner data (map / mode / your team), pushed when joining. */
    class MatchAssignedPayload(
        val mapName: String,
        val mode: String,
        val teamIndex: Int,
        val teams: Int,
        val teamSize: Int,
    ) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<MatchAssignedPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<MatchAssignedPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("match_assigned"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, MatchAssignedPayload> = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, MatchAssignedPayload::mapName,
                ByteBufCodecs.STRING_UTF8, MatchAssignedPayload::mode,
                ByteBufCodecs.VAR_INT, MatchAssignedPayload::teamIndex,
                ByteBufCodecs.VAR_INT, MatchAssignedPayload::teams,
                ByteBufCodecs.VAR_INT, MatchAssignedPayload::teamSize,
                ::MatchAssignedPayload,
            )
        }
    }

    /** C2S: the player's chosen loadout, as a `HHL1.` share code (server re-validates everything). */
    class SetLoadoutPayload(val code: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<SetLoadoutPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<SetLoadoutPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("set_loadout"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SetLoadoutPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, SetLoadoutPayload::code, ::SetLoadoutPayload)
        }
    }

    /**
     * S2C: the server's classified item catalog, one entry per line:
     * `slot|itemId|display` where display is either `K:<langKey>` (translate it) or a literal string.
     */
    class GunCatalogPayload(val entries: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<GunCatalogPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<GunCatalogPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("gun_catalog"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, GunCatalogPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, GunCatalogPayload::entries, ::GunCatalogPayload)
        }
    }

    /** S2C: player ranking table (`name|points|rankText|kills|deaths|matches|wins` lines). */
    class ProgressionPayload(val entries: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<ProgressionPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<ProgressionPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("progression"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, ProgressionPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, ProgressionPayload::entries, ::ProgressionPayload)
        }
    }

    /** S2C: visible enemy markers, one per line: `x|y|z|kind` (kind = seen / heard). */
    class RadarPayload(val markers: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<RadarPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<RadarPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("radar"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, RadarPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, RadarPayload::markers, ::RadarPayload)
        }
    }

    /** C2S: "which attachments does this gun accept?" (asked when opening the gun-mod screen). */
    class GunAttachQueryPayload(val gunId: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<GunAttachQueryPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<GunAttachQueryPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("gun_attach_query"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, GunAttachQueryPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, GunAttachQueryPayload::gunId, ::GunAttachQueryPayload)
        }
    }

    /** S2C: allowed attachments for one gun, "attachmentId|typeName" per line. */
    class GunAttachmentsPayload(val gunId: String, val entries: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<GunAttachmentsPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<GunAttachmentsPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("gun_attachments"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, GunAttachmentsPayload> = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, GunAttachmentsPayload::gunId,
                ByteBufCodecs.STRING_UTF8, GunAttachmentsPayload::entries,
                ::GunAttachmentsPayload,
            )
        }
    }

    /** S2C: canonical loadout (code), a human readable status and the gun list the client may pick. */
    class LoadoutSyncPayload(
        val code: String,
        val ok: Boolean,
        val message: String,
        val guns: String,
    ) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<LoadoutSyncPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<LoadoutSyncPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("loadout_sync"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, LoadoutSyncPayload> = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, LoadoutSyncPayload::code,
                ByteBufCodecs.BOOL, LoadoutSyncPayload::ok,
                ByteBufCodecs.STRING_UTF8, LoadoutSyncPayload::message,
                ByteBufCodecs.STRING_UTF8, LoadoutSyncPayload::guns,
                ::LoadoutSyncPayload,
            )
        }
    }

    /** S2C: one kill-feed line. */
    class KillFeedPayload(val killer: String, val victim: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<KillFeedPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<KillFeedPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("kill_feed"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, KillFeedPayload> =
                StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, KillFeedPayload::killer,
                    ByteBufCodecs.STRING_UTF8, KillFeedPayload::victim,
                    ::KillFeedPayload,
                )
        }
    }

    /** S2C: loading overlay (black screen + text) during match preparation (decision 2.2.6). */
    class LoadingOverlayPayload(val show: Boolean, val text: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<LoadingOverlayPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<LoadingOverlayPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("loading_overlay"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, LoadingOverlayPayload> =
                StreamCodec.composite(
                    ByteBufCodecs.BOOL, LoadingOverlayPayload::show,
                    ByteBufCodecs.STRING_UTF8, LoadingOverlayPayload::text,
                    ::LoadingOverlayPayload,
                )
        }
    }

    /** S2C: queue/match status snapshot; also used to open the match menu (open=true). */
    class QueueStatusPayload(
        val open: Boolean,
        val queueSize: Int,
        val inQueue: Boolean,
        val inMatch: Boolean,
        val maps: String,
    ) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<QueueStatusPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<QueueStatusPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("queue_status"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, QueueStatusPayload> =
                StreamCodec.composite(
                    ByteBufCodecs.BOOL, QueueStatusPayload::open,
                    ByteBufCodecs.VAR_INT, QueueStatusPayload::queueSize,
                    ByteBufCodecs.BOOL, QueueStatusPayload::inQueue,
                    ByteBufCodecs.BOOL, QueueStatusPayload::inMatch,
                    ByteBufCodecs.STRING_UTF8, QueueStatusPayload::maps,
                    ::QueueStatusPayload,
                )
        }
    }

    /** C2S: queue intent. action = join | leave | status. */
    class QueueActionPayload(val action: String, val preferredMap: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<QueueActionPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<QueueActionPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("queue_action"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, QueueActionPayload> =
                StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, QueueActionPayload::action,
                    ByteBufCodecs.STRING_UTF8, QueueActionPayload::preferredMap,
                    ::QueueActionPayload,
                )
        }
    }

    /** C2S dev probe: client acknowledgement of the sync-test overlay. */
    class SyncTestPayload(val message: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<SyncTestPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<SyncTestPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("sync_test"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SyncTestPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, SyncTestPayload::message, ::SyncTestPayload)
        }
    }

    /** C2S: player asks to enter the matchmaking queue for a preferred map. */
    /** C2S: the player pressed the jet pack key. Airborne/equipped/cooldown all validated server-side. */
    object JetBoostPayload : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<JetBoostPayload> = TYPE

        val TYPE: CustomPacketPayload.Type<JetBoostPayload> =
            CustomPacketPayload.Type(HhfpsConstants.id("jet_boost"))

        /**
         * 标记型包（没有字段）。`StreamCodec.unit` 会拿实例做 equals 比对，
         * 所以这里必须是单例 object —— 普通 class 的 equals 是引用比较，编码时会直接抛
         * "Can't encode ... expected ..."。
         */
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, JetBoostPayload> =
            StreamCodec.unit(JetBoostPayload)
    }

    class QueueJoinPayload(val preferredMap: String) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<QueueJoinPayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<QueueJoinPayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("queue_join"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, QueueJoinPayload> =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, QueueJoinPayload::preferredMap, ::QueueJoinPayload)
        }
    }
}
