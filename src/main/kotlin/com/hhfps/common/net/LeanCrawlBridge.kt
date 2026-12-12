package com.hhfps.common.net

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.neoforged.fml.ModList
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadContext

/**
 * Server-side stand-in for the channels of "TACZ: Lean & Crawl" (`tacz_lean_crawl`).
 *
 * That mod is client-only in practice — its mod class touches `net.minecraft.client.gui.screens.Screen`,
 * so a dedicated server fails to load it with
 * `Attempted to load class net/minecraft/client/gui/screens/Screen for invalid dist DEDICATED_SERVER` —
 * yet it registers its six channels as *required*. Without them NeoForge kicks every client with
 * `客户端不兼容！请使用NeoForge ...` / `服务端缺少此客户端需要的网络通道`, which is exactly what made
 * the dev server unjoinable when leaning support was installed on the client only.
 *
 * Registering the same channel ids here makes the negotiation pass. The payloads are relayed by hand so
 * the feature keeps working: the mod sends `lean_payload` / `prone` / `slide` to the server and expects it
 * to mirror them back as `lean_sync` / `prone_sync` / `slide_sync` for the other players. Only the wire
 * format matters, so the bodies are passed through untouched.
 */
object LeanCrawlBridge {
    private const val NAMESPACE = "tacz_lean_crawl"
    private const val MOD_ID = "tacz_lean_crawl"

    /** Opaque payload: [body] already holds the bytes the real mod would have written. */
    class Payload internal constructor(
        private val type: CustomPacketPayload.Type<Payload>,
        private val body: ByteArray,
    ) : CustomPacketPayload {
        override fun type(): CustomPacketPayload.Type<Payload> = type
        fun body(): ByteArray = body
    }

    private fun type(name: String) =
        CustomPacketPayload.Type<Payload>(ResourceLocation.fromNamespaceAndPath(NAMESPACE, name))

    private val LEAN = type("lean_payload")
    private val LEAN_SYNC = type("lean_sync")
    private val PRONE = type("prone")
    private val PRONE_SYNC = type("prone_sync")
    private val SLIDE = type("slide")
    private val SLIDE_SYNC = type("slide_sync")

    private fun codec(type: CustomPacketPayload.Type<Payload>): StreamCodec<ByteBuf, Payload> =
        StreamCodec.of(
            { buf, payload -> buf.writeBytes(payload.body()) },
            { buf ->
                val bytes = ByteArray(buf.readableBytes())
                buf.readBytes(bytes)
                Payload(type, bytes)
            },
        )

    fun register(event: RegisterPayloadHandlersEvent) {
        // with the real mod installed it owns these channels; registering them twice is a hard error
        if (ModList.get()?.isLoaded(MOD_ID) == true) return
        // the mod registers its channels with its own id as the channel *version*; the negotiation
        // compares that string, so the bridge has to use the same one
        val registrar = event.registrar(MOD_ID)

        registrar.playToServer(LEAN, codec(LEAN)) { payload, context ->
            relay(context, payload) { body, player ->
                FriendlyByteBuf(Unpooled.wrappedBuffer(body)).readFloat().let { angle ->
                    val out = FriendlyByteBuf(Unpooled.buffer())
                    out.writeVarInt(player.id)
                    out.writeFloat(angle)
                    drain(out)
                }
            }.let { bytes -> if (bytes != null) broadcast(context, Payload(LEAN_SYNC, bytes)) }
        }
        registrar.playToServer(PRONE, codec(PRONE)) { payload, context ->
            relay(context, payload) { body, player ->
                FriendlyByteBuf(Unpooled.wrappedBuffer(body)).readBoolean().let { prone ->
                    val out = FriendlyByteBuf(Unpooled.buffer())
                    out.writeVarInt(player.id)
                    out.writeBoolean(prone)
                    drain(out)
                }
            }.let { bytes -> if (bytes != null) broadcast(context, Payload(PRONE_SYNC, bytes)) }
        }
        registrar.playToServer(SLIDE, codec(SLIDE)) { payload, context ->
            relay(context, payload) { body, player ->
                FriendlyByteBuf(Unpooled.wrappedBuffer(body)).readBoolean().let { sliding ->
                    val out = FriendlyByteBuf(Unpooled.buffer())
                    out.writeVarInt(player.id)
                    out.writeBoolean(sliding)
                    drain(out)
                }
            }.let { bytes -> if (bytes != null) broadcast(context, Payload(SLIDE_SYNC, bytes)) }
        }

        // no-op receivers: this side only mirrors, a client that runs the real mod handles them itself
        registrar.playToClient(LEAN_SYNC, codec(LEAN_SYNC)) { _, _ -> }
        registrar.playToClient(PRONE_SYNC, codec(PRONE_SYNC)) { _, _ -> }
        registrar.playToClient(SLIDE_SYNC, codec(SLIDE_SYNC)) { _, _ -> }
    }

    private inline fun relay(
        context: IPayloadContext,
        payload: Payload,
        transform: (ByteArray, ServerPlayer) -> ByteArray,
    ): ByteArray? {
        val player = context.player() as? ServerPlayer ?: return null
        return runCatching { transform(payload.body(), player) }.getOrNull()
    }

    private fun drain(buf: FriendlyByteBuf): ByteArray {
        val bytes = ByteArray(buf.readableBytes())
        buf.readBytes(bytes)
        buf.release()
        return bytes
    }

    private fun broadcast(context: IPayloadContext, payload: Payload) {
        val sender = context.player() as? ServerPlayer ?: return
        for (target in sender.server.playerList.players) {
            if (target !== sender) runCatching { PacketDistributor.sendToPlayer(target, payload) }
        }
    }
}
