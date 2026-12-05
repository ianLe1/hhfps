package com.hhfps.client

import com.hhfps.client.hud.LoadingOverlayLayer
import com.hhfps.client.hud.MatchHudLayer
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
    private var clientTick = 0
    private var connectingToMatch = false
    private var menuCaptureTicks = 0
    private var menuCaptured = false
    private var menuAutoMatchTicks = 0
    private var matchCaptureTicks = 0
    private var matchCaptured = false
    private var hubCaptureTicks = 0
    private var hubCaptured = false

    private fun onClientTick() {
        clientTick++
        val mc = Minecraft.getInstance()
        val screen = mc.screen
        if (screen is com.hhfps.client.screen.HhfpsMainMenuScreen) {
            val name = mc.user.name
            // keep polling while the menu is open: the status response also feeds the map pool
            if (MatchmakerClient.phase == MatchmakerClient.Phase.QUEUED && clientTick % 20 == 0) {
                MatchmakerClient.poll(name)
            } else if (MatchmakerClient.phase == MatchmakerClient.Phase.IDLE && clientTick % 40 == 0) {
                MatchmakerClient.poll(name)
            }
            if (MatchmakerClient.phase == MatchmakerClient.Phase.ASSIGNED && !connectingToMatch) {
                connectingToMatch = true
                val addr = com.hhfps.config.HhfpsClientConfig.serverAddress.get().ifBlank { "localhost" }
                com.hhfps.HhfpsMod.LOGGER.info("match found, connecting to {}", addr)
                val data = net.minecraft.client.multiplayer.ServerData(
                    "HHFPS", addr, net.minecraft.client.multiplayer.ServerData.Type.OTHER,
                )
                net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                    screen, mc, net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(addr), data, false, null,
                )
                MatchmakerClient.resetLocal()
            }
            if (System.getenv("HHFPS_AUTOMATCH") == "1" && MatchmakerClient.phase == MatchmakerClient.Phase.IDLE) {
                menuAutoMatchTicks++
                if (menuAutoMatchTicks == 60) {
                    com.hhfps.HhfpsMod.LOGGER.info("auto-match: queueing as {}", name)
                    MatchmakerClient.join(name, "")
                }
            }
            if (System.getenv("HHFPS_CAPTURE") == "1" && !menuCaptured) captureMenu(mc)
            if (System.getenv("HHFPS_CAPTURE") == "1" && !hubCaptured && com.hhfps.client.ClientState.lastNotice != null) captureHub(mc)
            return
        }
        connectingToMatch = false
        if (System.getenv("HHFPS_CAPTURE") == "1" && ClientState.inMatch && !matchCaptured) captureMatch(mc)
        val pending = ClientState.pendingJoinMap ?: return
        if (mc.player == null || mc.screen != null || mc.connection == null) return
        ClientState.pendingJoinMap = null
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            com.hhfps.net.HhfpsPackets.QueueActionPayload("join", pending),
        )
    }

    /** Debug aid: after the menu has settled, grab a screenshot so the render can be inspected (env HHFPS_CAPTURE=1). */
    private fun captureMenu(mc: Minecraft) {
        menuCaptureTicks++
        if (menuCaptureTicks != 120) return
        menuCaptured = true
        net.minecraft.client.Screenshot.grab(
            mc.gameDirectory,
            "hhfps-menu-capture",
            mc.mainRenderTarget,
        ) { comp ->
            com.hhfps.HhfpsMod.LOGGER.info("menu screenshot saved: {}", comp?.string)
        }
    }

    /** Debug aid: grab a screenshot of a running match (env HHFPS_CAPTURE=1). */
    private fun captureMatch(mc: Minecraft) {
        matchCaptureTicks++
        if (matchCaptureTicks != 80) return
        matchCaptured = true
        net.minecraft.client.Screenshot.grab(
            mc.gameDirectory,
            "hhfps-match-capture",
            mc.mainRenderTarget,
        ) { comp ->
            com.hhfps.HhfpsMod.LOGGER.info("match screenshot saved: {}", comp?.string)
        }
    }

    /** Debug aid: capture the hub screen after a disconnect (env HHFPS_CAPTURE=1). */
    private fun captureHub(mc: Minecraft) {
        hubCaptureTicks++
        if (hubCaptureTicks != 40) return
        hubCaptured = true
        net.minecraft.client.Screenshot.grab(
            mc.gameDirectory,
            "hhfps-after-disconnect",
            mc.mainRenderTarget,
        ) { comp ->
            com.hhfps.HhfpsMod.LOGGER.info("after-disconnect screenshot saved: {}", comp?.string)
        }
    }

    fun register(modEventBus: IEventBus) {
        modEventBus.addListener<RegisterKeyMappingsEvent> { MatchMenuKey.register(it) }
        modEventBus.addListener<RegisterGuiLayersEvent> { event ->
            LoadingOverlayLayer.register(event)
            MatchHudLayer.register(event)
        }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> {
            MatchMenuKey.onClientTick()
            onClientTick()
        }
        // Any disconnect drops in-match HUD state (it is only valid while connected to the match).
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut> {
            com.hhfps.client.ClientState.clearMatchState()
            com.hhfps.client.ClientState.inMatch = false
            if (com.hhfps.client.ClientState.lastNotice == null) {
                com.hhfps.client.ClientState.lastNotice = "已离开对局服务器"
            }
        }
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn> {
            com.hhfps.client.ClientState.clearMatchState()
        }

        // Replace the vanilla title screen with the CS-like main menu.
        NeoForge.EVENT_BUS.addListener<ScreenEvent.Opening> { event ->
            val opening = event.newScreen
            val replace = when (opening) {
                is net.minecraft.client.gui.screens.TitleScreen -> true
                // vanilla "back to hub" paths: server list and the disconnect screen
                is net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen -> true
                is net.minecraft.client.gui.screens.DisconnectedScreen -> true
                else -> false
            }
            if (replace) {
                com.hhfps.HhfpsMod.LOGGER.info("hub screen replaced with HHFPS main menu (from {})", opening?.javaClass?.simpleName)
                event.newScreen = HhfpsMainMenuScreen()
            }
        }
    }
}
