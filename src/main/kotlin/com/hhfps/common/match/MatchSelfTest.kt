package com.hhfps.common.match

import com.hhfps.common.map.DebugMapGenerator
import net.minecraft.server.MinecraftServer
import org.slf4j.LoggerFactory

/**
 * Headless dev self-test driver, enabled with -Dhhfps.devtools.selftest=true
 * (env HHFPS_SELFTEST=true wired in build.gradle.kts).
 *
 * Optional -Dhhfps.devtools.selftestmap=<mapId> (env HHFPS_SELFTEST_MAP) makes it first
 * generate a real structure-template map via DebugMapGenerator, then run the match with it —
 * exercising the whole P1a-2 pipeline (NBT save/load, piece placement, restore).
 */
object MatchSelfTest {
    private val LOGGER = LoggerFactory.getLogger("hhfps/selftest")
    private var enabled = false
    private var ticks = 0
    private var matchStarted = false
    private var matchDurationSeconds = 12
    private var mapId: String? = System.getProperty("hhfps.devtools.selftestmap")?.takeIf { it.isNotBlank() }
    private var mapGenerated = false

    fun init() {
        enabled = System.getProperty("hhfps.devtools.selftest")?.toBoolean() ?: false
        if (enabled) {
            LOGGER.info(
                "self-test enabled: booting debug match in 5s (map={}), starting server stop when it ends",
                mapId ?: "builtin-demo",
            )
        }
    }

    fun onTick(server: MinecraftServer) {
        if (!enabled) return
        ticks++
        if (mapId != null && !mapGenerated && ticks >= 5) {
            mapGenerated = true
            val target = mapId!!
            runCatching { DebugMapGenerator.generate(server.overworld(), target, "Self-test Arena") }
                .onSuccess { LOGGER.info("self-test: generated structure map {}", target) }
                .onFailure { e ->
                    LOGGER.error("self-test: map generation failed ({}); falling back to builtin demo", e.message)
                    mapId = null
                }
        }
        if (!matchStarted && ticks >= 100) {
            matchStarted = true
            val ok = MatchManager.debugStart(server, mapId, matchDurationSeconds, null)
            LOGGER.info("self-test: debug match start request = {} (map={})", ok, mapId ?: "builtin-demo")
            if (!ok) {
                LOGGER.error("self-test: could not start a match; stopping server")
                enabled = false
                server.stopServer()
            }
        }
        if (matchStarted && ticks > 100 + matchDurationSeconds * 20 + 40 && MatchManager.activeMatches().isEmpty()) {
            LOGGER.info("self-test: match lifecycle finished; stopping server")
            enabled = false
            server.stopServer()
        }
    }
}
