package com.hhpps

import com.hhpps.config.HhppsConfig
import com.hhpps.net.HhppsPackets
import com.hhpps.registry.HhppsAttributes
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import org.slf4j.LoggerFactory

/**
 * HHPPs core mod entry point (Minecraft 1.21.1 / NeoForge 21.1.x, Kotlin).
 *
 * Architecture summary (details: docs/architecture.md):
 *  - P0: bootstrap (config, attributes, networking)
 *  - P1: matchmaking + match lifecycle + structure/dimension management
 *  - P2: loadouts + TaCZ gun codes; P3: respawn + radar; P4: progression + voice;
 *  - P5: special-equipment pool; P6: bots + polish.
 */
@Mod(HhppsConstants.MOD_ID)
class HhppsMod(modEventBus: IEventBus, modContainer: ModContainer) {

    init {
        LOGGER.info("HHPPs core bootstrapping (Kotlin runtime via kotlinforforge)")

        modContainer.registerConfig(ModConfig.Type.COMMON, HhppsConfig.SPEC)

        HhppsAttributes.register(modEventBus)

        modEventBus.addListener<RegisterPayloadHandlersEvent> { event ->
            HhppsPackets.register(event)
        }

        NeoForge.EVENT_BUS.addListener<ServerStartingEvent> { event ->
            LOGGER.info("HHPPs ready: server starting (dimensions are loaded via datapack)")
        }
    }

    companion object {
        val LOGGER: org.slf4j.Logger = LoggerFactory.getLogger("hhpps")
    }
}
