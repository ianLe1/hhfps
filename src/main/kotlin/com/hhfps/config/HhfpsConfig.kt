package com.hhfps.config

import net.neoforged.neoforge.common.ModConfigSpec

/**
 * Server/common configuration.
 *
 * NOTE: these are bootstrap defaults for P0; most of them are placeholders that will be
 * expanded as each gameplay module is implemented (see docs/schemas.md and docs/roadmap.md).
 */
object HhfpsConfig {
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

    /** JDBC URL for the progression database. Empty = local SQLite under config/hhfps/. */
    val progressionDbUrl: ModConfigSpec.ConfigValue<String> = builder
        .comment("JDBC URL for the progression DB (empty = local SQLite file under config/hhfps/).")
        .define("progression.db_url", "")

    val progressionDbUser: ModConfigSpec.ConfigValue<String> = builder
        .define("progression.db_user", "")

    val progressionDbPassword: ModConfigSpec.ConfigValue<String> = builder
        .define("progression.db_password", "")

    /** Comma separated match dimension ids (registered by the datapack). */
    val matchDimensionIds: ModConfigSpec.ConfigValue<String> = builder
        .comment("Comma separated match dimension ids (registered by the datapack).")
        .define(
            "match.dimension_ids",
            "hhfps:match_1,hhfps:match_2,hhfps:match_3,hhfps:match_4,hhfps:match_5,hhfps:match_6,hhfps:match_7,hhfps:match_8",
        )

    /** TDM team score limit. */
    val matchScoreLimit: ModConfigSpec.ConfigValue<Int> = builder
        .comment("TDM team score limit.")
        .defineInRange("match.score_limit", 75, 1, 10000)

    /** TDM time limit in minutes. */
    val matchTimeLimitMinutes: ModConfigSpec.ConfigValue<Int> = builder
        .comment("TDM time limit in minutes.")
        .defineInRange("match.time_limit_minutes", 10, 1, 120)

    /** Players required before the queue starts a match (1 for dev). */
    val matchMinPlayers: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Players required before the queue starts a match (1 for dev).")
        .defineInRange("match.min_players", 1, 1, 15)

    /** Max concurrent match instances per map. */
    val instancesPerMap: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Max concurrent match instances per map.")
        .defineInRange("match.instances_per_map", 1, 1, 8)

    /** Enable the pre-connection HTTP matchmaking service. */
    val matchmakerEnabled: ModConfigSpec.ConfigValue<Boolean> = builder
        .comment("Enable the HTTP matchmaking service (queue before joining the server).")
        .define("matchmaker.enabled", true)

    val matchmakerHost: ModConfigSpec.ConfigValue<String> = builder
        .comment("Bind host for the matchmaking HTTP service.")
        .define("matchmaker.host", "127.0.0.1")

    val matchmakerPort: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Bind port for the matchmaking HTTP service.")
        .defineInRange("matchmaker.port", 8081, 1024, 65535)

    val matchmakerAssignmentTimeoutTicks: ModConfigSpec.ConfigValue<Int> = builder
        .comment("How long a pending assignment waits for players to connect before expiring.")
        .defineInRange("matchmaker.assignment_timeout_ticks", 6000, 100, 6000)

    /**
     * Use TaCZ virtual ammunition ("虚拟子弹", the gun's DummyAmmo pool) instead of handing out
     * physical ammo items. COD-style: the magazine always has reserve, no ammo pickups.
     */
    val loadoutVirtualAmmo: ModConfigSpec.ConfigValue<Boolean> = builder
        .comment("Use TaCZ virtual ammo (DummyAmmo) instead of physical ammo items.")
        .define("loadout.virtual_ammo", true)

    /** Virtual reserve kept topped up on every equipped gun (0 = unlimited refill). */
    val loadoutVirtualAmmoAmount: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Virtual ammo reserve kept on each gun (e.g. 999).")
        .defineInRange("loadout.virtual_ammo_amount", 999, 1, 100000)

    val SPEC: ModConfigSpec = builder.build()
}

/** Client-only settings for the CS-like main menu. */
object HhfpsClientConfig {
    private val builder: ModConfigSpec.Builder = ModConfigSpec.Builder()

    /** Server address the "进入对局" button connects to. */
    val serverAddress: ModConfigSpec.ConfigValue<String> = builder
        .comment("Server address the main menu connects to (host[:port]).")
        .define("server.address", "localhost:25565")

    /**
     * 默认翻滚距离（格）。外骨骼按移速倍率放大：100% 移速时是这个值，+100% 移速时翻倍。
     * 改完重新进一次世界生效（翻滚在客户端起手时读取）。
     */
    val dodgeBlocks: ModConfigSpec.ConfigValue<Double> = builder
        .comment("Default dodge distance in blocks (exoskeleton doubles it).")
        .defineInRange("movement.dodge_blocks", com.hhfps.core.EquipmentRules.DODGE_BLOCKS_DEFAULT, 0.5, 12.0)

    /** Comma separated map ids offered by the main menu picker. */
    val mapOptions: ModConfigSpec.ConfigValue<String> = builder
        .comment("Comma separated map ids offered by the main menu picker.")
        .define("match.map_options", "hhfps:selftest_arena,hhfps:demo")

    /** Matchmaking HTTP service URL used by the main menu. */
    val matchmakerUrl: ModConfigSpec.ConfigValue<String> = builder
        .comment("Matchmaking service URL for the main menu (http://host:port).")
        .define("matchmaker.url", "http://localhost:8081")

    /** Last selected preferred map id. */
    val preferredMap: ModConfigSpec.ConfigValue<String> = builder
        .comment("Preferred map id sent with the auto-queue on join.")
        .define("match.preferred_map", "")

    /** Enable the pre-connection HTTP matchmaking service. */
    val matchmakerEnabled: ModConfigSpec.ConfigValue<Boolean> = builder
        .comment("Enable the HTTP matchmaking service (queue before joining the server).")
        .define("matchmaker.enabled", true)

    val matchmakerHost: ModConfigSpec.ConfigValue<String> = builder
        .comment("Bind host for the matchmaking HTTP service.")
        .define("matchmaker.host", "127.0.0.1")

    val matchmakerPort: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Bind port for the matchmaking HTTP service.")
        .defineInRange("matchmaker.port", 8081, 1024, 65535)

    val matchmakerAssignmentTimeoutTicks: ModConfigSpec.ConfigValue<Int> = builder
        .comment("How long a pending assignment waits for players to connect before expiring.")
        .defineInRange("matchmaker.assignment_timeout_ticks", 6000, 100, 6000)

    /**
     * Use TaCZ virtual ammunition ("虚拟子弹", the gun's DummyAmmo pool) instead of handing out
     * physical ammo items. COD-style: the magazine always has reserve, no ammo pickups.
     */
    val loadoutVirtualAmmo: ModConfigSpec.ConfigValue<Boolean> = builder
        .comment("Use TaCZ virtual ammo (DummyAmmo) instead of physical ammo items.")
        .define("loadout.virtual_ammo", true)

    /** Virtual reserve kept topped up on every equipped gun (0 = unlimited refill). */
    val loadoutVirtualAmmoAmount: ModConfigSpec.ConfigValue<Int> = builder
        .comment("Virtual ammo reserve kept on each gun (e.g. 999).")
        .defineInRange("loadout.virtual_ammo_amount", 999, 1, 100000)

    val SPEC: ModConfigSpec = builder.build()
}
