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
            MatchStatePayload.TYPE,
            MatchStatePayload.STREAM_CODEC,
            object : IPayloadHandler<MatchStatePayload> {
                override fun handle(payload: MatchStatePayload, context: net.neoforged.neoforge.network.handling.IPayloadContext) {
                    // P0 stub: client-side match HUD state will be applied in P1.
                    LOGGER.debug("received match state: {}", payload.state)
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
    }

    /** S2C: coarse match lifecycle state broadcast (P1 expands this into a full snapshot). */
    class MatchStatePayload(val state: Int) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<MatchStatePayload> = TYPE

        companion object {
            val TYPE: CustomPacketPayload.Type<MatchStatePayload> =
                CustomPacketPayload.Type(HhfpsConstants.id("match_state"))

            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, MatchStatePayload> =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, MatchStatePayload::state, ::MatchStatePayload)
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
