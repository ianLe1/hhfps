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
    private var autoLoadoutSent = false
    private var rangeRequested = false
    private var loadoutScreenOpened = false
    private var refitOpened = false
    private var refitProbeDone = false

    /** Screen to restore once TaCZ's refit screen closes (the loadout screen it was opened from). */
    private var pendingRefitReturn: net.minecraft.client.gui.screens.Screen? = null
    private var refitCaptureTicks = 0
    private var refitCaptured = false
    private var loadoutOpenTicks = 0
    private var loadoutAutoClosed = false
    private var autoLoadoutPendingAt = -1
    private var autoLoadoutSpec: String? = null
    private var hubCaptureTicks = 0
    private var hubCaptured = false

    private fun onClientTick() {
        clientTick++
        com.hhfps.client.loadout.LoadoutController.tick()
        if (autoLoadoutPendingAt > 0 && clientTick >= autoLoadoutPendingAt) {
            autoLoadoutPendingAt = -1
            autoLoadoutSpec?.let { sendAutoLoadout(it) }
        }
        if (clientTick == 20 && com.hhfps.client.ClientState.knownGuns.isBlank()) {
            // offline start: fall back to the cached gun index so the LOADOUT tab is usable
            val cached = com.hhfps.client.loadout.GunListCache.load()
            if (cached.isNotBlank()) {
                com.hhfps.client.ClientState.knownGuns = cached
                com.hhfps.HhfpsMod.LOGGER.info("loaded {} cached gun ids from disk", cached.lines().count { it.isNotBlank() })
            }
        }
        val mc = Minecraft.getInstance()
        // exiting the refit screen goes back to the loadout screen, not to the main menu
        pendingRefitReturn?.let { target ->
            if (mc.screen == null) {
                pendingRefitReturn = null
                mc.setScreen(target)
            } else if (mc.screen !== target) {
                pendingRefitReturn = null
            }
        }
        // live 3D background: keep (or enter) the local lobby world under our menu
        com.hhfps.client.lobby.LobbyWorld.tick(mc)
        tickParkourProbe(mc)
        // 存档版本不符时 vanilla 会先弹「备份/继续」确认框，把玩家卡在大厅外：自动选「备份并继续」
        autoConfirmWorldBackup(mc)
        // the match-lobby popup must not survive the teleport into the practice range
        if (mc.level?.dimension()?.location()?.toString() == "hhfps:range" &&
            mc.screen is com.hhfps.client.screen.MatchMenuScreen
        ) {
            com.hhfps.HhfpsMod.LOGGER.info("range: closing leftover match lobby screen")
            mc.setScreen(null)
        }
        // practice range: works on a server and inside the local lobby world (which hosts the range)
        if (System.getenv("HHFPS_RANGE") == "1" && !rangeRequested) {
            rangeRequested = true
            com.hhfps.client.ClientState.pendingRangeEntry = true
        }
        // matchmaking progress screen: hand over to the menu when the queue dies, never leave it stuck
        (mc.screen as? com.hhfps.client.lobby.LocalTeardownScreen)?.let { progress ->
            if (progress.matchmaking) {
                val phase = com.hhfps.client.MatchmakerClient.phase
                val stuck = progress.matchmakingTicks > 40 && phase == com.hhfps.client.MatchmakerClient.Phase.IDLE &&
                    !connectingToMatch && mc.connection == null
                if (stuck) mc.setScreen(com.hhfps.client.screen.HhfpsMainMenuScreen())
            }
        }
        // back on the menu with no pending connection: the lobby world may come back
        if (mc.screen is com.hhfps.client.screen.HhfpsMainMenuScreen && mc.connection == null &&
            com.hhfps.client.MatchmakerClient.phase != com.hhfps.client.MatchmakerClient.Phase.ASSIGNED
        ) {
            com.hhfps.client.lobby.LobbyWorld.resumeIfIdle()
        }
        if (ClientState.pendingRangeEntry && mc.player != null && mc.connection != null) {
            ClientState.pendingRangeEntry = false
            com.hhfps.HhfpsMod.LOGGER.info("requesting practice range")
            mc.player!!.connection.sendCommand("hhfps range")
            if (mc.screen != null) mc.setScreen(null)
        }
        val screen = mc.screen
        // Matchmaking keeps running on whichever screen is up. The queue has to be polled and an
        // assigned match connected to *while the teardown progress screen is showing*, otherwise the
        // client sits on "向匹配服务排队" forever: LocalTeardownScreen used to swallow ASSIGNED.
        if (mc.connection == null) {
            val mmName = mc.user.name
            if (screen !is com.hhfps.client.screen.HhfpsMainMenuScreen &&
                MatchmakerClient.phase == MatchmakerClient.Phase.QUEUED && clientTick % 20 == 0
            ) {
                MatchmakerClient.poll(mmName)
            }
            if (MatchmakerClient.phase == MatchmakerClient.Phase.ASSIGNED && MatchmakerClient.queueIntent &&
                !connectingToMatch
            ) {
                connectToAssignedMatch(mc, screen ?: com.hhfps.client.screen.HhfpsMainMenuScreen())
            }
        }
        if (screen != null && screen.javaClass.name == "com.tacz.guns.client.gui.GunRefitScreen") {
            if (System.getenv("HHFPS_CAPTURE") == "1" && !refitCaptured) {
                refitCaptureTicks++
                if (refitCaptureTicks == 60) {
                    refitCaptured = true
                    net.minecraft.client.Screenshot.grab(mc.gameDirectory, "hhfps-refit-capture", mc.mainRenderTarget) { comp ->
                        com.hhfps.HhfpsMod.LOGGER.info("refit screenshot saved: {}", comp?.string)
                    }
                }
            }
            return
        }
        if (screen is com.hhfps.client.screen.LoadoutScreen) {
            if (System.getenv("HHFPS_CAPTURE") == "1" && !menuCaptured) captureMenu(mc)
            val closeAfter = System.getenv("HHFPS_LOADOUT_CLOSE_AFTER")?.toIntOrNull()
            if (closeAfter != null && !loadoutAutoClosed) {
                loadoutOpenTicks++
                if (loadoutOpenTicks > closeAfter * 20) {
                    loadoutAutoClosed = true
                    com.hhfps.HhfpsMod.LOGGER.info("dev: auto-closing loadout screen (simulating 返回)")
                    mc.setScreen(com.hhfps.client.screen.HhfpsMainMenuScreen())
                    com.hhfps.HhfpsMod.LOGGER.info("dev: screen is now {}", Minecraft.getInstance().screen?.javaClass?.simpleName)
                }
            }
            return
        }
        // dev flow probe: queue from anywhere in a lobby (the dedicated-server path has no menu screen)
        if (System.getenv("HHFPS_AUTOMATCH") == "1" && screen == null && !com.hhfps.client.ClientState.inMatch &&
            MatchmakerClient.phase == MatchmakerClient.Phase.IDLE
        ) {
            if (++devAutoMatchTicks == 300) {
                com.hhfps.HhfpsMod.LOGGER.info("auto-match(dev): queueing as {}", mc.user.name)
                MatchmakerClient.join(mc.user.name, "")
            }
        }
        if (screen is com.hhfps.client.screen.HhfpsMainMenuScreen) {
            val name = mc.user.name
            // keep polling while the menu is open: the status response also feeds the map pool
            if (MatchmakerClient.phase == MatchmakerClient.Phase.QUEUED && clientTick % 20 == 0) {
                MatchmakerClient.poll(name)
            } else if (MatchmakerClient.phase == MatchmakerClient.Phase.IDLE && clientTick % 40 == 0) {
                MatchmakerClient.poll(name)
            }
            if (System.getenv("HHFPS_AUTOMATCH") == "1" && MatchmakerClient.phase == MatchmakerClient.Phase.IDLE) {
                menuAutoMatchTicks++
                if (menuAutoMatchTicks == 300) {
                    com.hhfps.HhfpsMod.LOGGER.info("auto-match: queueing as {}", name)
                    // go through the real path: the local lobby world must be torn down first
                    com.hhfps.client.lobby.LobbyWorld.leaveForMatch {
                        val progress = Minecraft.getInstance().screen as? com.hhfps.client.lobby.LocalTeardownScreen
                        if (progress != null) {
                            progress.matchmaking = true
                            progress.phaseText = "正在进入匹配…"
                            progress.subText = "向匹配服务排队"
                        }
                        MatchmakerClient.join(name, "")
                    }
                }
            }
            // probe: can TaCZ's GunRefitScreen even run without a player/connection?
            if (System.getenv("HHFPS_REFIT_PROBE") == "1" && !refitProbeDone) {
                refitProbeDone = true
                runCatching {
                    com.hhfps.client.input.TaczRefitBridge.openRaw()
                }.onSuccess { ok ->
                    com.hhfps.HhfpsMod.LOGGER.info("refit probe: opened={} screen={}", ok, mc.screen?.javaClass?.simpleName)
                }.onFailure { t ->
                    com.hhfps.HhfpsMod.LOGGER.warn("refit probe failed: {}: {}", t.javaClass.simpleName, t.message)
                }
                mc.setScreen(screen)   // restore the menu right away (probe only)
            }
            if (System.getenv("HHFPS_LOADOUT_SCREEN") == "1" && !loadoutScreenOpened) {
                loadoutScreenOpened = true
                mc.setScreen(com.hhfps.client.screen.LoadoutScreen(screen))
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

    /**
     * The matchmaker assigned a match: connect to the local server.
     *
     * Runs from whichever screen is up (menu or the teardown progress screen), with the given screen
     * as the parent so the vanilla "Connecting…" screen has somewhere to go back to on failure.
     */
    private fun connectToAssignedMatch(mc: Minecraft, parent: net.minecraft.client.gui.screens.Screen) {
        connectingToMatch = true
        com.hhfps.client.lobby.LobbyWorld.suppress()
        val addr = com.hhfps.config.HhfpsClientConfig.serverAddress.get().ifBlank { "localhost" }
        com.hhfps.HhfpsMod.LOGGER.info("match found, connecting to {}", addr)
        val data = net.minecraft.client.multiplayer.ServerData(
            "HHFPS", addr, net.minecraft.client.multiplayer.ServerData.Type.OTHER,
        )
        runCatching {
            net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                parent, mc, net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(addr), data, false, null,
            )
        }.onFailure {
            com.hhfps.HhfpsMod.LOGGER.error("match connect: startConnecting threw: {}", it.toString(), it)
        }
        com.hhfps.HhfpsMod.LOGGER.info(
            "match connect: screen after startConnecting = {}, level = {}, connection = {}",
            mc.screen?.javaClass?.simpleName, mc.level != null, mc.connection != null,
        )
        // the teardown / progress screens replace ours: make sure the connect screen survives
        if (mc.screen !is net.minecraft.client.gui.screens.ConnectScreen && mc.connection == null) {
            com.hhfps.HhfpsMod.LOGGER.warn("match connect: connect screen was lost, re-opening it")
            runCatching {
                net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                    com.hhfps.client.screen.HhfpsMainMenuScreen(), mc,
                    net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(addr), data, false, null,
                )
            }.onFailure { com.hhfps.HhfpsMod.LOGGER.error("match connect: retry failed: {}", it.toString()) }
        }
        MatchmakerClient.resetLocal()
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

    /**
     * Dev helper (env `HHFPS_AUTOLOADOUT`): after the server syncs the gun list on login, push a
     * loadout without clicking the UI. Used by the automated end-to-end test.
     */
    private var loginLoadoutPushed = false
    private var devAutoMatchTicks = 0

    /** After login: if the local (pre-connection) loadout differs from the server copy, push it. */
    fun syncPendingLoadout(serverCode: String) {
        // Offline edits first, then the client's own record: both beat a server copy this player never
        // chose (a dedicated server that never saw an edit keeps answering with the starter kit).
        var local = com.hhfps.client.loadout.PendingLoadout.load()
        if (local.isNotBlank()) {
            // always consume the file: a stale offline edit must never overwrite the server copy twice in a row
            com.hhfps.client.loadout.PendingLoadout.clear()
        }
        if (local.isBlank()) local = com.hhfps.client.loadout.LocalLoadout.load()
        if (local.isBlank()) local = com.hhfps.client.loadout.LocalLoadout.mirrorOfOwn()
        if (local.isBlank()) return
        com.hhfps.client.loadout.LocalLoadout.save(local)
        // once per connection: the pushed copy comes back through the same sync handler (possibly
        // sanitized), and answering every snapshot would loop forever
        if (loginLoadoutPushed) return
        loginLoadoutPushed = true
        if (local == serverCode) return
        com.hhfps.HhfpsMod.LOGGER.info("pushing the player's own loadout after login")
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            com.hhfps.net.HhfpsPackets.SetLoadoutPayload(local),
        )
    }

    fun maybeAutoLoadout() {
        if (autoLoadoutSent) return
        val spec = System.getenv("HHFPS_AUTOLOADOUT")
        if (spec.isNullOrBlank()) return
        if (com.hhfps.client.ClientState.knownGunIds().isEmpty()) return
        autoLoadoutSent = true
        val delay = System.getenv("HHFPS_AUTOLOADOUT_DELAY_SECONDS")?.toIntOrNull() ?: 0
        if (delay > 0) {
            autoLoadoutPendingAt = clientTick + delay * 20
            autoLoadoutSpec = spec
        } else {
            sendAutoLoadout(spec)
        }
    }

    /** Dev helper: build a loadout from `gun,gun,gun` (+ optional attachments) and send it. */
    private fun sendAutoLoadout(spec: String) {
        val ids = spec.split(',').map { it.trim() }.filter { it.isNotBlank() }
        fun gunAt(i: Int) = ids.getOrNull(i)?.let { com.hhfps.core.GunSpec(it) }
        var loadout = com.hhfps.core.Loadout(
            primary = gunAt(0),
            secondary = gunAt(1),
            tactical = gunAt(2),
        )
        val attSpec = System.getenv("HHFPS_AUTOLOADOUT_ATT")
        if (!attSpec.isNullOrBlank()) {
            val atts = attSpec.split(';').mapNotNull { entry ->
                val parts = entry.split('=', limit = 2)
                if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
            }.toMap()
            loadout = loadout.copy(primary = loadout.primary?.copy(attachments = atts))
        }
        val code = com.hhfps.core.LoadoutCodec.encode(loadout)
        com.hhfps.HhfpsMod.LOGGER.info("auto-loadout: sending {} -> {}", spec, code.take(32))
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(com.hhfps.net.HhfpsPackets.SetLoadoutPayload(code))
    }

    private var virtualRefitProbeDone = false

    /** Dev helper: HHFPS_VIRTUAL_REFIT=1 opens TaCZ's refit screen for the primary gun in the menu. */
    private fun openVirtualRefitIfRequested() {
        if (virtualRefitProbeDone || System.getenv("HHFPS_VIRTUAL_REFIT") != "1") return
        val mc = Minecraft.getInstance()
        if (mc.screen !is com.hhfps.client.screen.HhfpsMainMenuScreen) return
        val spec = com.hhfps.client.loadout.LoadoutController.loadout.gunOf("primary")
        val gunId = spec?.gunId ?: "tacz:hk416d"
        val atts = spec?.attachments ?: emptyMap()
        virtualRefitProbeDone = true
        val ok = com.hhfps.client.refit.VirtualRefit.open("primary", gunId, atts)
        com.hhfps.HhfpsMod.LOGGER.info("dev: virtual refit opened={}", ok)
    }

    /**
     * Quit the game for real.
     *
     * `Minecraft#stop()` destroys the GLFW window first and then keeps shutting a loaded world down
     * (which hangs for many seconds with a big modpack -> the "black screen instead of quitting"
     * symptom). The lobby world is disposable, so we save the options and terminate the process
     * immediately: the window closes with it.
     */
    fun quitGame() {
        com.hhfps.HhfpsMod.LOGGER.info("quit: requested")
        val mc = Minecraft.getInstance()
        runCatching { mc.options.save() }
        Thread({
            runCatching { Thread.sleep(200) }
            com.hhfps.HhfpsMod.LOGGER.info("quit: process exit")
            Runtime.getRuntime().halt(0)
        }, "hhfps-quit").apply { isDaemon = true }.start()
    }

    fun register(modEventBus: IEventBus) {
        modEventBus.addListener<RegisterKeyMappingsEvent> { event ->
            MatchMenuKey.register(event)
            com.hhfps.client.input.JetPackKey.register(event)
        }
        modEventBus.addListener<RegisterGuiLayersEvent> { event ->
            LoadingOverlayLayer.register(event)
            MatchHudLayer.register(event)
            com.hhfps.client.hud.WeaponBarLayer.register(event)
        }
        // FPS weapon bar replaces the vanilla hotbar while in a match / practice range
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre> { event ->
            com.hhfps.client.hud.WeaponBarLayer.hideVanillaHotbar(event)
            // our menus are full-screen overlays (now over a live lobby world): no hotbar/crosshair behind them
            if (!event.isCanceled && event.name.toString().startsWith("minecraft:")) {
                val screen = Minecraft.getInstance().screen
                if (screen is com.hhfps.client.screen.HhfpsMainMenuScreen ||
                    screen is com.hhfps.client.screen.LoadoutScreen ||
                    screen is com.hhfps.client.screen.MatchMenuScreen ||
                    screen is net.minecraft.client.gui.screens.PauseScreen
                ) {
                    event.isCanceled = true
                }
            }
        }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> {
            // 喷气背包：X 键只在世界里发意图，装备/空中/已用过的判断全在服务端
            val mc0 = net.minecraft.client.Minecraft.getInstance()
            val connection = mc0.connection
            if (mc0.screen == null && connection != null && com.hhfps.client.input.JetPackKey.consume()) {
                connection.send(com.hhfps.net.HhfpsPackets.JetBoostPayload)
            }
        }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> {
            MatchMenuKey.onClientTick()
            onClientTick()
            // 外骨骼有电时不消耗体力：ParCool 的体力是客户端本地模拟的，必须在这里补
            runCatching { com.hhfps.client.equipment.ExoskeletonStaminaPaid.tick(net.minecraft.client.Minecraft.getInstance()) }
        }
        // Any disconnect drops in-match HUD state (it is only valid while connected to the match).
        // 静步鞋：Presence Footsteps 自己合成脚步声（不经过 Entity#playStepSound），只能在播放阶段拦
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> { event ->
            com.hhfps.client.audio.SilentFootsteps.onPlaySound(event)
        }
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut> {
            com.hhfps.client.ClientState.clearMatchState()
            com.hhfps.client.ClientState.inMatch = false
            // leaving the server also ends the matchmaking handshake: no leftover "assigned" may
            // reconnect us into the match we just left
            com.hhfps.client.MatchmakerClient.resetLocal()
            if (com.hhfps.client.ClientState.lastNotice == null) {
                com.hhfps.client.ClientState.lastNotice = "已离开对局服务器"
            }
        }
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn> {
            com.hhfps.client.ClientState.clearMatchState()
            loginLoadoutPushed = false
        }

        // Clicks on the HHFPS strip inside TaCZ's refit screen (saving/loading presets, gun codes)
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre> { event ->
            val s = event.screen
            if (s != null && s.javaClass.name == "com.tacz.guns.client.gui.GunRefitScreen" && event.button == 0) {
                if (com.hhfps.client.refit.RefitOverlay.click(s, event.mouseX, event.mouseY)) {
                    event.isCanceled = true
                }
            }
        }

        // Typing in the HHFPS save/rename dialog inside TaCZ's refit screen
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre> { event ->
            val s = event.screen
            if (s != null && s.javaClass.name == "com.tacz.guns.client.gui.GunRefitScreen") {
                if (com.hhfps.client.refit.RefitOverlay.keyPressed(event.keyCode)) event.isCanceled = true
            }
        }
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.client.event.ScreenEvent.CharacterTyped.Pre> { event ->
            val s = event.screen
            if (s != null && s.javaClass.name == "com.tacz.guns.client.gui.GunRefitScreen") {
                if (com.hhfps.client.refit.RefitOverlay.charTyped(event.codePoint)) event.isCanceled = true
            }
        }

        // When TaCZ's refit screen closes in virtual mode, persist what was configured there.
        NeoForge.EVENT_BUS.addListener<ScreenEvent.Closing> { event ->
            val name = event.screen?.javaClass?.name
            if (name == "com.tacz.guns.client.gui.GunRefitScreen") {
                com.hhfps.client.refit.GuiScaleBoost.restore()
            }
            if (name == "com.tacz.guns.client.gui.GunRefitScreen" && com.hhfps.client.refit.RefitSession.isActive() &&
                !com.hhfps.client.refit.VirtualRefit.isActive() && !com.hhfps.client.refit.VirtualRefit.isReopening()
            ) {
                // in-game path: TACZ already applied the change server-side; just end the session
                val result = com.hhfps.client.refit.RefitSession.end()
                com.hhfps.HhfpsMod.LOGGER.info("refit session closed (in-game): {}", result?.second)
            }
            if (name == "com.tacz.guns.client.gui.GunRefitScreen" && com.hhfps.client.refit.VirtualRefit.isActive() &&
                !com.hhfps.client.refit.VirtualRefit.isReopening()
            ) {
                // remember where the player came from: exiting the refit screen must land back on 装备
                val back = com.hhfps.client.refit.RefitSession.parent
                val result = com.hhfps.client.refit.VirtualRefit.close()
                if (result != null) {
                    val (slot, attachments) = result
                    com.hhfps.client.refit.RefitOverlay.flushToLoadout(slot, attachments)
                    com.hhfps.HhfpsMod.LOGGER.info("virtual refit result for {}: {}", slot, attachments)
                }
                if (back is com.hhfps.client.screen.LoadoutScreen) pendingRefitReturn = back
            }
        }

        // dev: open the virtual refit screen straight from the main menu
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> { openVirtualRefitIfRequested() }

        // Replace the vanilla title screen with the CS-like main menu.
        NeoForge.EVENT_BUS.addListener<ScreenEvent.Opening> { event ->
            val opening = event.newScreen
            val replace = when (opening) {
                is net.minecraft.client.gui.screens.TitleScreen -> true
                // vanilla "back to hub" paths: server list and the disconnect screen
                is net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen -> true
                is net.minecraft.client.gui.screens.DisconnectedScreen -> {
                    // a match attempt that never connected must not strand the player in the flat menu:
                    // rebuild the hall straight away instead of waiting for the watchdog
                    if (com.hhfps.client.lobby.LobbyWorld.leftForQueue) {
                        com.hhfps.client.lobby.LobbyWorld.leftForQueue = false
                        com.hhfps.HhfpsMod.LOGGER.info("connect failed: restoring the local hall")
                        com.hhfps.client.lobby.LobbyWorld.resume()
                    }
                    true
                }
                // inside the local lobby world the menu replaces the pause screen;
                // in the range end of that world ESC walks back to the lobby instead
                is net.minecraft.client.gui.screens.PauseScreen -> {
                    if (com.hhfps.client.lobby.LobbyWorld.inLobby) {
                        val mc = Minecraft.getInstance()
                        val player = mc.player
                        if (player != null && com.hhfps.client.lobby.LobbyWorld.inRangeArea()) {
                            com.hhfps.HhfpsMod.LOGGER.info("range: ESC -> back to the lobby")
                            // optimistic: the range_state packet lands a few ms later, and until it does the
                            // tick below would close the very menu this ESC is opening
                            com.hhfps.client.ClientState.inRange = false
                            player.connection.sendCommand("hhfps range leave")
                        }
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
            if (replace) {
                com.hhfps.HhfpsMod.LOGGER.info("hub screen replaced with HHFPS main menu (from {})", opening?.javaClass?.simpleName)
                event.newScreen = HhfpsMainMenuScreen()
            }
        }
    }

    /**
     * 打开本地大厅时，如果存档的 DataVersion 与当前版本不一致，vanilla 会先弹
     * [net.minecraft.client.gui.screens.BackupConfirmScreen]。这个框对玩家毫无意义（大厅是预设场景），
     * 却会把「加载世界」变成必须手点一次的阻塞步骤，所以这里直接走「备份后继续」。
     */
    private fun autoConfirmWorldBackup(mc: net.minecraft.client.Minecraft) {
        val screen = mc.screen as? net.minecraft.client.gui.screens.BackupConfirmScreen ?: return
        runCatching {
            val field = net.minecraft.client.gui.screens.BackupConfirmScreen::class.java.getDeclaredField("onProceed")
            field.isAccessible = true
            val listener = field.get(screen) as net.minecraft.client.gui.screens.BackupConfirmScreen.Listener
            com.hhfps.HhfpsMod.LOGGER.info("lobby world: auto-confirming the world backup prompt")
            listener.proceed(true, false)
        }.onFailure { com.hhfps.HhfpsMod.LOGGER.warn("lobby world: could not confirm the backup prompt: {}", it.toString()) }
    }

    // ---- dev probe: what ParCool's dodge actually does to the player's velocity ----------------
    // Enabled with HHFPS_DODGE_PROBE=1. Watches ParCool's own dodge keybind and dumps the player's
    // position/velocity for 20 ticks from the moment it is pressed, so a "the roll does not move"
    // report can be told apart from "the roll never starts" and "the velocity is killed on tick 1".
    private var dodgeProbeTicks = 0
    private var dodgeKeyWasDown = false

    private fun tickParkourProbe(mc: Minecraft) {
        if (System.getenv("HHFPS_DODGE_PROBE") != "1") return
        val player = mc.player ?: return
        if (dodgeProbeTicks > 0) {
            dodgeProbeTicks--
            val d = player.deltaMovement
            com.hhfps.HhfpsMod.LOGGER.info(
                "dodge probe[{}]: dodgeDoing={} dodgeTick={} can={} all={} forward={}/{} stamina={} moveSpeed={} pos=({},{},{}) delta=({},{},{}) horizSpeed={} onGround={} sprinting={}",
                dodgeProbeTicks,
                dodgeState(player)[0], dodgeState(player)[1],
                dodgeState(player)[2], dodgeState(player)[3], dodgeState(player)[4], dodgeState(player)[5], dodgeState(player)[6],
                String.format("%.4f", player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)),
                String.format("%.3f", player.x), String.format("%.3f", player.y), String.format("%.3f", player.z),
                String.format("%.4f", d.x), String.format("%.4f", d.y), String.format("%.4f", d.z),
                String.format("%.4f", kotlin.math.sqrt(d.x * d.x + d.z * d.z)),
                player.onGround(), player.isSprinting,
            )
        }
        val down = runCatching {
            val holder = Class.forName("com.alrex.parcool.client.input.ParCoolKeyBinds").getField("DODGE").get(null)
            (holder.javaClass.getMethod("key").invoke(holder) as net.minecraft.client.KeyMapping).isDown
        }.getOrDefault(false)
        if (down && !dodgeKeyWasDown) {
            dodgeProbeTicks = 20
            runCatching {
                val attr = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                val mods = attr?.modifiers?.joinToString(", ") {
                    "${it.id} ${String.format("%.4f", it.amount)} ${it.operation}"
                } ?: "none"
                com.hhfps.HhfpsMod.LOGGER.info(
                    "dodge probe: move speed base={} total={} modifiers=[{}] held={}",
                    String.format("%.4f", attr?.baseValue ?: 0.0),
                    String.format("%.4f", player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)),
                    mods,
                    player.mainHandItem.item.toString(),
                )
            }
            com.hhfps.HhfpsMod.LOGGER.info(
                "dodge probe: dodge key pressed, pos=({},{},{}) delta=({},{},{}) onGround={}",
                String.format("%.3f", player.x), String.format("%.3f", player.y), String.format("%.3f", player.z),
                String.format("%.4f", player.deltaMovement.x),
                String.format("%.4f", player.deltaMovement.y),
                String.format("%.4f", player.deltaMovement.z),
                player.onGround(),
            )
        }
        dodgeKeyWasDown = down
    }

    /**
     * ParCool's dodge state through reflection: `[isDoing, doingTick]`. Reading it is the only way to
     * tell "the action never started" (blocked) apart from "it started but its velocity is discarded".
     */
    private fun dodgeState(player: net.minecraft.world.entity.player.Player): Array<Any> {
        return runCatching {
            val park = Class.forName("com.alrex.parcool.common.Parkourability")
                .getMethod("get", net.minecraft.world.entity.player.Player::class.java)
                .invoke(null, player) ?: return arrayOf("n/a", -1, false, false, false, false, "n/a")
            val field = park.javaClass.getDeclaredField("actions").apply { isAccessible = true }
            val dodge = (field.get(park) as Iterable<*>).filterNotNull()
                .firstOrNull { it.javaClass.simpleName == "Dodge" } ?: return arrayOf("missing", -1, false, false, false, false, "n/a")
            val entry = Class.forName("com.alrex.parcool.api.action.Action")
                .getDeclaredField("entry").apply { isAccessible = true }.get(dodge)
            val entryClass = Class.forName("com.alrex.parcool.api.action.ActionEntry")
            val can = runCatching {
                val enabled = park.javaClass.getDeclaredField("enabledActionStates").apply { isAccessible = true }.get(park)
                enabled!!.javaClass.getMethod("can", entryClass).invoke(enabled, entry) as Boolean
            }.getOrDefault(false)
            val all = runCatching {
                val caps = park.javaClass.getDeclaredField("capabilities").apply { isAccessible = true }.get(park)
                caps!!.javaClass.getMethod("can", entryClass).invoke(caps, entry) as Boolean
            }.getOrDefault(false)
            val forward = runCatching {
                val binds = Class.forName("com.alrex.parcool.client.input.ParCoolKeyBinds")
                val logical = Class.forName("com.alrex.parcool.client.input.LogicalMovement")
                val fwd = logical.getField("FORWARD").get(null)
                val state = binds.getMethod("getMovementInput", logical).invoke(null, fwd)
                state!!.javaClass.getMethod("isDown").invoke(state) as Boolean
            }.getOrDefault(false)
            val vanillaForward = net.minecraft.client.Minecraft.getInstance().options.keyUp.isDown
            val stamina = runCatching {
                val iface = Class.forName("com.alrex.parcool.api.stamina.IReadableStamina")
                val st = iface.getMethod("get", net.minecraft.world.entity.player.Player::class.java).invoke(null, player)
                val value = st!!.javaClass.getMethod("value").invoke(st) as Double
                val exhausted = st.javaClass.getMethod("isExhausted").invoke(st) as Boolean
                "${String.format("%.0f", value)}${if (exhausted) "/EXH" else ""}"
            }.getOrDefault("n/a")
            arrayOf<Any>(
                dodge.javaClass.getMethod("isDoing").invoke(dodge) as Boolean,
                dodge.javaClass.getMethod("getDoingTick").invoke(dodge) as Int,
                can, all, forward, vanillaForward, stamina,
            )
        }.getOrElse { arrayOf("err:${it.javaClass.simpleName}", -1, false, false, false, false, "n/a") }
    }

}
