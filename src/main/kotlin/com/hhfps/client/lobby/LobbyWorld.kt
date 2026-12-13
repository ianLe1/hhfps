package com.hhfps.client.lobby

import com.hhfps.HhfpsMod
import com.hhfps.client.screen.HhfpsMainMenuScreen
import net.minecraft.client.Minecraft
import net.minecraft.world.Difficulty
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.GameType
import net.minecraft.world.level.LevelSettings
import net.minecraft.world.level.WorldDataConfiguration
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import java.nio.file.Files

/**
 * Local lobby world used as the live 3D background of the main menu.
 *
 * Instead of painting a static screenshot behind the menu we spin up a small single-player world
 * (`hhfps_lobby`, created on first launch and reused afterwards) and keep the HHFPS menu layered on
 * top of it. That gives real depth, ticking foliage/weather and a scene that already looks like the
 * game the player is about to join. Disable with the env switch `HHFPS_LOBBY=0`.
 */
object LobbyWorld {
    const val LEVEL_ID = "hhfps_lobby"
    private const val SEED = 20260101L

    /** True while the client is inside the local lobby world (menu is an overlay there). */
    @Volatile
    var inLobby = false

    /**
     * True when the local hall was torn down to go queueing. Cancelling the queue must then bring the
     * hall back instead of leaving the player in the flat menu of the matchmaking server.
     */
    @Volatile
    var leftForQueue = false

    /** True while the menu is up in the lobby: the player model is flipped to face the camera. */
    @Volatile
    var faceCamera = false
        private set

    /** True when the player stands in the range end of the lobby world (X offset from the deck). */
    fun inRangeArea(): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        return mc.hasSingleplayerServer() && com.hhfps.client.ClientState.inRange
    }

    private var launching = false
    private var launchTicks = 0
    private var failures = 0
    private var previousCamera: net.minecraft.client.CameraType? = null

    /** Set while a matchmaking server connection is starting: never rebuild the lobby underneath it. */
    @Volatile
    private var suppressed = false
    private var suppressedAt = 0L

    fun suppress() {
        suppressed = true
        suppressedAt = System.currentTimeMillis()
    }

    fun resume() {
        suppressed = false
    }

    /** Grace period after an explicit match attempt: the 2D menu owns the screen that long. */
    private const val IDLE_REBUILD_DELAY_MS = 8_000L

    /**
     * Bring the 3D menu back only when the player is genuinely idle: rebuilding the world on the
     * tick right after a teardown threw them out of the queue and into a half-built world.
     */
    fun resumeIfIdle(): Boolean {
        if (!suppressed) return true
        if (System.currentTimeMillis() - suppressedAt < IDLE_REBUILD_DELAY_MS) return false
        if (com.hhfps.client.MatchmakerClient.phase != com.hhfps.client.MatchmakerClient.Phase.IDLE) return false
        suppressed = false
        return true
    }

    /**
     * Leave the local lobby world *before* a match connection starts.
     *
     * `Minecraft#disconnect()` spin-waits (running ticks) until the integrated server is down, with
     * a dark ProgressScreen on screen. Doing that at match time looked like a black screen right
     * after matching, so it is done here instead - while the player is already waiting in the queue.
     */
    /**
     * Leave the local world before queueing **without** blocking the render thread.
     *
     * Vanilla `Minecraft#disconnect()` spins on `integratedServer.isShutdown()` while calling
     * `runTick(false)`, i.e. it renders nothing — with a lobby world that has to be saved, that is the
     * black screen players see after pressing 匹配. So the server is stopped on a worker thread first
     * (with [LocalTeardownScreen] drawing frames), and vanilla teardown then runs with nothing left to
     * wait for: the spin exits immediately and [onDone] continues to matchmaking.
     */
    fun leaveForMatch(onDone: () -> Unit) {
        if (inLobby) leftForQueue = true
        val mc = Minecraft.getInstance()
        if (!enabled() || mc.level == null || !mc.hasSingleplayerServer()) {
            onDone()
            return
        }
        val server = mc.singleplayerServer ?: run { onDone(); return }
        suppress()
        HhfpsMod.LOGGER.info("lobby: leaving the local world before matchmaking")
        val screen = LocalTeardownScreen()
        mc.setScreen(screen)
        // TaCZ unloads its common config the moment the integrated server starts stopping, and any
        // gun draw after that throws "Cannot get config value before config is loaded" (crash report
        // crash-2026-12-11_23.39.07). So the client is detached from the world *first* - vanilla
        // bookkeeping with the server reference hidden, because with it visible Minecraft#disconnect
        // spin-waits (runTick(false) => black screen) for a server we are only about to stop.
        val hidden = hideIntegratedServer(mc, server)
        HhfpsMod.LOGGER.info("lobby: integrated server hidden from teardown = {}", hidden)
        runCatching { mc.disconnect(screen) }
            .onFailure { HhfpsMod.LOGGER.warn("lobby: teardown failed: {}", it.toString()) }
        HhfpsMod.LOGGER.info("lobby: local world detached, stopping the integrated server off-thread")
        java.util.concurrent.CompletableFuture.runAsync {
            runCatching { server.halt(true) }
                .onFailure { HhfpsMod.LOGGER.warn("lobby: server halt failed: {}", it.toString()) }
            mc.execute {
                if (!hidden) {
                    // reflection failed: the teardown above spun on the server, finish the bookkeeping
                    runCatching { mc.disconnect(screen) }
                        .onFailure { HhfpsMod.LOGGER.warn("lobby: fallback teardown failed: {}", it.toString()) }
                }
                HhfpsMod.LOGGER.info("lobby: local world torn down, continuing to matchmaking")
                runCatching { onDone() }
            }
        }
    }

    /**
     * Clear `Minecraft#singleplayerServer` so `disconnect()` does not spin-wait for it.
     *
     * Returns false when the field could not be cleared (obfuscation/reflection change); callers then
     * fall back to the old blocking order, which still works but can show a dark screen while saving.
     */
    private fun hideIntegratedServer(mc: Minecraft, server: net.minecraft.client.server.IntegratedServer): Boolean =
        runCatching {
            val field = Minecraft::class.java.getDeclaredField("singleplayerServer")
            field.isAccessible = true
            field.set(mc, null)
            mc.singleplayerServer == null
        }.getOrElse {
            HhfpsMod.LOGGER.warn("lobby: could not detach the integrated server: {}", it.toString())
            // put it back so the fallback path can still wait on it
            runCatching {
                val field = Minecraft::class.java.getDeclaredField("singleplayerServer")
                field.isAccessible = true
                field.set(mc, server)
            }
            false
        }

    /**
     * Opt-in for now: shutting an integrated world down on the way into a match can wedge the
     * client (Minecraft#disconnect spin-waits for the integrated server), which showed up as a
     * The 3D lobby is the default main screen now that the match launch path releases the local
     * server before connecting. `HHFPS_LOBBY=0` falls back to the flat menu; the watchdog in
     * [launch] drops to it automatically after two consecutive failures.
     */
    fun enabled(): Boolean = System.getenv("HHFPS_LOBBY") != "0"

    /** Called every client tick from [com.hhfps.client.HhfpsClient]. */
    fun tick(mc: Minecraft) {
        if (!enabled()) {
            inLobby = false
            restoreCamera(mc)
            return
        }
        if (mc.level == null) {
            inLobby = false
            restoreCamera(mc)
            // Queued / assigned / connecting: a fresh lobby world here would drag the player back
            // into the 3D menu and swallow the match connection, so stay away until the queue is over.
            if (suppressed) {
                val idle = com.hhfps.client.MatchmakerClient.phase == com.hhfps.client.MatchmakerClient.Phase.IDLE
                if (idle && System.currentTimeMillis() - suppressedAt > IDLE_REBUILD_DELAY_MS) {
                    suppressed = false   // the queue never took off (service down): lobby may come back
                } else {
                    return
                }
            }
            if (launching) {
                // watchdog: a stuck world load must never leave the player on a blank screen
                if (++launchTicks > 600) {
                    launching = false
                    failures = 2
                    HhfpsMod.LOGGER.warn("lobby world: load did not finish, falling back to the flat menu")
                    if (mc.screen == null) mc.setScreen(HhfpsMainMenuScreen())
                }
                return
            }
            if (failures >= 2) return
            // only from our own menu (title screen replacement), never from a connect screen
            if (mc.screen !is HhfpsMainMenuScreen) return
            launch(mc)
            return
        }
        if (!mc.hasSingleplayerServer()) {
            // a match server, a plain server or a broken load: nothing of the lobby pose may survive
            inLobby = false
            faceCamera = false
            if (mc.options.cameraType != net.minecraft.client.CameraType.FIRST_PERSON && previousCamera != null) {
                restoreCamera(mc)
            }
            previousCamera = null
            launching = false
            return
        }
        if (com.hhfps.client.ClientState.inMatch) {
            // never carry the menu stance into a live match (that is the "walks backwards" report)
            faceCamera = false
            restoreCamera(mc)
            return
        }
        launching = false
        inLobby = true
        // the menu lives on top of the live world; vanilla would drop us into the paused game.
        // ...but the lobby world also hosts the range, where the player must be left alone.
        val inRangeArea = com.hhfps.client.ClientState.inRange
        faceCamera = false
        if (inRangeArea) {
            // the player is practising in the range end of the same world: get the menu out of the way
            if (mc.screen is HhfpsMainMenuScreen || mc.screen is com.hhfps.client.screen.LoadoutScreen) {
                HhfpsMod.LOGGER.info("lobby: range area reached, closing the menu overlay")
                mc.setScreen(null)
            }
            restoreCamera(mc)
            return
        }
        if (mc.screen == null) mc.setScreen(HhfpsMainMenuScreen())
        faceCamera = mc.screen is HhfpsMainMenuScreen || mc.screen is com.hhfps.client.screen.LoadoutScreen
        // ...and the player is shown standing in the map: the avatar sits in the middle of the view
        val menuOpen = mc.screen is HhfpsMainMenuScreen ||
            mc.screen is com.hhfps.client.screen.LoadoutScreen ||
            mc.screen is com.hhfps.client.screen.MatchMenuScreen
        if (menuOpen) {
            // only take over the camera once per menu visit: pressing F5 must still work in the lobby
            if (previousCamera == null) {
                previousCamera = mc.options.cameraType
                // camera sits behind the player so it looks at the arena; the *model* is turned
                // around (see LobbyPlayerFacingMixin) so the operator faces the camera
                mc.options.cameraType = net.minecraft.client.CameraType.THIRD_PERSON_BACK
            }
        } else {
            restoreCamera(mc)
        }
    }

    /** Give the player's own camera back once they leave the menu (range / match). */
    private fun restoreCamera(mc: Minecraft) {
        val previous = previousCamera ?: return
        previousCamera = null
        mc.options.cameraType = previous
    }

    private fun launch(mc: Minecraft) {
        launching = true
        launchTicks = 0
        val parent = mc.screen
        try {
            val flows = mc.createWorldOpenFlows()
            val saveDir = mc.gameDirectory.toPath().resolve("saves").resolve(LEVEL_ID)
            // A half-written save (level.dat missing) makes vanilla show the "recover world data" screen
            // instead of loading; the preset hall is regenerable, so drop such a save and build it again.
            val healthy = Files.isDirectory(saveDir) && Files.exists(saveDir.resolve("level.dat"))
            if (Files.isDirectory(saveDir) && !healthy) {
                HhfpsMod.LOGGER.warn("lobby world: incomplete save (no level.dat), recreating it")
                runCatching { deleteRecursively(saveDir) }
                    .onFailure { HhfpsMod.LOGGER.warn("lobby world: could not reset save: {}", it.toString()) }
            }
            if (healthy) {
                // The main hall is kept between sessions: whatever the player built there has to survive.
                // (It used to be wiped every launch to keep the preset scene pristine.)
                HhfpsMod.LOGGER.info("lobby world: opening the saved main hall (kept between sessions)")
                flows.openWorld(LEVEL_ID) {
                    HhfpsMod.LOGGER.warn("lobby world: could not open the saved main hall, recreating it")
                    runCatching { deleteRecursively(saveDir) }
                        .onFailure { HhfpsMod.LOGGER.warn("lobby world: could not reset save: {}", it.toString()) }
                    runCatching { createFresh(flows, parent) }
                        .onFailure { HhfpsMod.LOGGER.warn("lobby world: recreating failed: {}", it.toString()) }
                }
                HhfpsMod.LOGGER.info("lobby world: open handed to the client (screen={})", mc.screen?.javaClass?.simpleName)
                return
            }
            createFresh(flows, parent)
            HhfpsMod.LOGGER.info("lobby world: creation handed to the client (screen={})", mc.screen?.javaClass?.simpleName)
        } catch (t: Throwable) {
            failures++
            launching = false
            HhfpsMod.LOGGER.warn("lobby world: launch failed ({}): {}", failures, t.toString())
            if (mc.screen == null) mc.setScreen(HhfpsMainMenuScreen())
        faceCamera = mc.screen is HhfpsMainMenuScreen || mc.screen is com.hhfps.client.screen.LoadoutScreen
        }
    }

    private fun createFresh(flows: net.minecraft.client.gui.screens.worldselection.WorldOpenFlows, parent: net.minecraft.client.gui.screens.Screen?) {
        val settings = LevelSettings(
            com.hhfps.common.lobby.LobbyService.LEVEL_MARKER,
            GameType.CREATIVE,
            false,
            Difficulty.PEACEFUL,
            true,
            GameRules(),
            WorldDataConfiguration.DEFAULT,
        )
        HhfpsMod.LOGGER.info("lobby world: creating {} (creative, peaceful preset)", LEVEL_ID)
        flows.createFreshLevel(
            LEVEL_ID,
            settings,
            WorldOptions(SEED, false, false),
            { access -> WorldPresets.createNormalWorldDimensions(access) },
            parent,
        )
    }

    private fun deleteRecursively(dir: java.nio.file.Path) {
        if (!Files.exists(dir)) return
        Files.walk(dir).use { walk ->
            walk.sorted(Comparator.reverseOrder()).forEach { path -> runCatching { Files.delete(path) } }
        }
    }
}
