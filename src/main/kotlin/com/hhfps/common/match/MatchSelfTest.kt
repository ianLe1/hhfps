package com.hhfps.common.match

import net.minecraft.server.MinecraftServer
import org.slf4j.LoggerFactory

/**
 * Headless dev self-test driver, enabled with -Dhhfps.devtools.selftest=true
 * (or env HHFPS_SELFTEST=true wired in build.gradle.kts).
 *
 * Boots a short debug match, waits for it to finish, logs the lifecycle and stops the server.
 * Used by CI / smoke runs where no console input can be sent.
 */
object MatchSelfTest {
    private val LOGGER = LoggerFactory.getLogger("hhfps/selftest")
    private var enabled = false
    private var ticks = 0
    private var matchStarted = false
    private var matchDurationSeconds = 12

    fun init() {
        enabled = System.getProperty("hhfps.devtools.selftest")?.toBoolean() ?: false
        if (enabled) LOGGER.info("self-test enabled: booting debug match in 5s, starting server stop when it ends")
    }

    fun onTick(server: MinecraftServer) {
        if (!enabled) return
        ticks++
        if (!matchStarted && ticks >= 100) {
            matchStarted = true
            val ok = MatchManager.debugStart(server, null, matchDurationSeconds, null)
            LOGGER.info("self-test: debug match start request = {}", ok)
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
