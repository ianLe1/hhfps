package com.hhfps.client

import com.hhfps.client.hud.LoadingOverlayLayer
import com.hhfps.client.input.MatchMenuKey
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.common.NeoForge

/** Client-only bootstrap (called from HhfpsMod only on the physical client). */
object HhfpsClient {
    fun register(modEventBus: IEventBus) {
        modEventBus.addListener<RegisterKeyMappingsEvent> { MatchMenuKey.register(it) }
        modEventBus.addListener<RegisterGuiLayersEvent> { LoadingOverlayLayer.register(it) }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { MatchMenuKey.onClientTick() }
    }
}
