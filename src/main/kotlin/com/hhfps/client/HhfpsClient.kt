package com.hhfps.client

import com.hhfps.client.hud.LoadingOverlayLayer
import com.hhfps.client.input.MatchMenuKey
import net.neoforged.bus.api.IEventBus
import com.hhfps.client.screen.HhfpsMainMenuScreen
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge

/** Client-only bootstrap (called from HhfpsMod only on the physical client). */
object HhfpsClient {
    /** After the main menu starts a connection, queue for the chosen map once in game. */
    private fun onClientTick() {
        val mc = Minecraft.getInstance()
        val pending = ClientState.pendingJoinMap ?: return
        if (mc.player == null || mc.screen != null || mc.connection == null) return
        ClientState.pendingJoinMap = null
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            com.hhfps.net.HhfpsPackets.QueueActionPayload("join", pending),
        )
    }

    fun register(modEventBus: IEventBus) {
        modEventBus.addListener<RegisterKeyMappingsEvent> { MatchMenuKey.register(it) }
        modEventBus.addListener<RegisterGuiLayersEvent> { LoadingOverlayLayer.register(it) }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> {
            MatchMenuKey.onClientTick()
            onClientTick()
        }
        // Replace the vanilla title screen with the CS-like main menu.
        NeoForge.EVENT_BUS.addListener<ScreenEvent.Opening> { event ->
            if (event.newScreen is net.minecraft.client.gui.screens.TitleScreen) {
                com.hhfps.HhfpsMod.LOGGER.info("title screen replaced with HHFPS main menu")
                event.newScreen = HhfpsMainMenuScreen()
            }
        }
    }
}
