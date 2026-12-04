package com.hhpps.config

import net.neoforged.neoforge.common.ModConfigSpec

/**
 * Server/common configuration.
 *
 * NOTE: these are bootstrap defaults for P0; most of them are placeholders that will be
 * expanded as each gameplay module is implemented (see docs/schemas.md and docs/roadmap.md).
 */
object HhppsConfig {
    private val builder: ModConfigSpec.Builder = ModConfigSpec.Builder()

    /** Comma separated map ids, highest priority first. */
    val matchPriority: ModConfigSpec.ConfigValue<String> = builder
        .comment("Comma separated map ids, highest priority first.")
        .define("match.map_priority", "crossroads,warehouse")

    /** Maximum number of concurrent match instances on this server. */
    val maxConcurrentMatches: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Maximum number of match instances on this server.")
        .defineInRange("match.max_concurrent", 8, 1, 64)

    /** TDM respawn delay in ticks. */
    val respawnDelayTicks: ModConfigSpec.ConfigValue<Int> = builder
        .comment("TDM respawn delay in ticks.")
        .defineInRange("match.respawn_delay_ticks", 100, 0, 1200)

    /** Ticks without a combat event before the supply pack refills the owner. */
    val outOfCombatTicks: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Ticks without combat event before the supply pack refills.")
        .defineInRange("equipment.out_of_combat_ticks", 400, 20, 12000)

    /** Exoskeleton battery drain while buffs are active, in % of max per second. */
    val exoskeletonDrainPerSecond: ModConfigSpec.ConfigValue<Double> = builder
        .comment("Exoskeleton battery drain while buffs are active, % of max per second.")
        .defineInRange("equipment.exoskeleton_drain_per_second", 1.0, 0.0, 100.0)

    /** JDBC URL for the progression database. Empty = local SQLite under config/hhpps/. */
    val progressionDbUrl: ModConfigSpec.ConfigValue<String> = builder
        .comment("JDBC URL for the progression DB (empty = local SQLite file under config/hhpps/).")
        .define("progression.db_url", "")

    val progressionDbUser: ModConfigSpec.ConfigValue<String> = builder
        .define("progression.db_user", "")

    val progressionDbPassword: ModConfigSpec.ConfigValue<String> = builder
        .define("progression.db_password", "")

    val SPEC: ModConfigSpec = builder.build()
}
