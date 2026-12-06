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
        private set

    /** True while the menu is up in the lobby: the player model is flipped to face the camera. */
    @Volatile
    var faceCamera = false
        private set

    /** True when the player stands in the range end of the lobby world (X offset from the deck). */
    fun inRangeArea(): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        return mc.hasSingleplayerServer() &&
            kotlin.math.abs(player.x - com.hhfps.common.range.RangeArena.LOBBY_ORIGIN_X) < 160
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

    /**
     * Leave the local lobby world *before* a match connection starts.
     *
     * `Minecraft#disconnect()` spin-waits (running ticks) until the integrated server is down, with
     * a dark ProgressScreen on screen. Doing that at match time looked like a black screen right
     * after matching, so it is done here instead - while the player is already waiting in the queue.
     */
    fun leaveForMatch() {
        if (!enabled()) return
        val mc = Minecraft.getInstance()
        if (mc.level == null || !mc.hasSingleplayerServer()) return
        suppress()
        HhfpsMod.LOGGER.info("lobby: leaving the local world before matchmaking")
        runCatching { mc.disconnect() }
            .onFailure { HhfpsMod.LOGGER.warn("lobby: leaveForMatch failed: {}", it.toString()) }
    }

    /**
     * Opt-in for now: shutting an integrated world down on the way into a match can wedge the
     * client (Minecraft#disconnect spin-waits for the integrated server), which showed up as a
     * black screen after matching. Set `HHFPS_LOBBY=1` to bring the 3D lobby back while that
     * teardown path is being fixed.
     */
    fun enabled(): Boolean = System.getenv("HHFPS_LOBBY") == "1"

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
            // a connection attempt is in flight: a fresh lobby world here would swallow it
            if (suppressed) {
                if (System.currentTimeMillis() - suppressedAt > 20_000L) suppressed = false
                return
            }
            if (launching) {
                // watchdog: a stuck world load must never leave the player on a blank screen
                if (++launchTicks > 600) {
                    launching = false
                    failures = 2
                    HhfpsMod.LOGGER.warn("lobby world: load did not finish, falling back to the flat menu")
                    if (mc.screen == null) mc.setScreen(HhfpsMainMenuScreen())
        faceCamera = mc.screen is HhfpsMainMenuScreen || mc.screen is com.hhfps.client.screen.LoadoutScreen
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
            inLobby = false
            restoreCamera(mc)
            return
        }
        launching = false
        inLobby = true
        // the menu lives on top of the live world; vanilla would drop us into the paused game.
        // ...but the lobby world also hosts the range, where the player must be left alone.
        val inRangeArea = mc.player?.let {
            kotlin.math.abs(it.x - com.hhfps.common.range.RangeArena.LOBBY_ORIGIN_X) < 160
        } ?: false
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
            if (previousCamera == null) previousCamera = mc.options.cameraType
            if (mc.options.cameraType != net.minecraft.client.CameraType.THIRD_PERSON_BACK) {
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
            // the preset scene is rebuilt from scratch every session: no drift, no version prompts
            if (Files.isDirectory(saveDir)) {
                HhfpsMod.LOGGER.info("lobby world: resetting the previous preset world")
                runCatching { deleteRecursively(saveDir) }
                    .onFailure { HhfpsMod.LOGGER.warn("lobby world: could not reset save: {}", it.toString()) }
            }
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
            HhfpsMod.LOGGER.info("lobby world: creation handed to the client (screen={})", mc.screen?.javaClass?.simpleName)
        } catch (t: Throwable) {
            failures++
            launching = false
            HhfpsMod.LOGGER.warn("lobby world: launch failed ({}): {}", failures, t.toString())
            if (mc.screen == null) mc.setScreen(HhfpsMainMenuScreen())
        faceCamera = mc.screen is HhfpsMainMenuScreen || mc.screen is com.hhfps.client.screen.LoadoutScreen
        }
    }

    private fun deleteRecursively(dir: java.nio.file.Path) {
        if (!Files.exists(dir)) return
        Files.walk(dir).use { walk ->
            walk.sorted(Comparator.reverseOrder()).forEach { path -> runCatching { Files.delete(path) } }
        }
    }
}
