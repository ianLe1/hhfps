package com.hhfps.common.map

import com.google.gson.annotations.SerializedName
import net.minecraft.core.Vec3i
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation

/** One structure piece of a map (see docs/schemas.md §1). */
data class MapPiece(
    val template: String,
    val origin: Vec3i,
    val rotation: Rotation = Rotation.NONE,
    val mirror: Mirror = Mirror.NONE,
)

/**
 * Immutable description of a match map. `pieces` is empty for the builtin demo arena;
 * otherwise the templates are placed deterministically at their declared origins.
 */
data class MapMetadata(
    val id: String,
    val displayName: String,
    val priority: Int,
    val boundsMin: Vec3i,
    val boundsMax: Vec3i,
    val teamSpawns: List<Vec3i>,
    val pieces: List<MapPiece> = emptyList(),
    val builtin: Boolean = false,
) {
    fun boundsContains(x: Double, y: Double, z: Double, margin: Int = 0): Boolean =
        x >= boundsMin.x - margin && x <= boundsMax.x + 1 + margin &&
            y >= boundsMin.y - margin && y <= boundsMax.y + 1 + margin &&
            z >= boundsMin.z - margin && z <= boundsMax.z + 1 + margin

    fun spawnFor(teamIndex: Int): Vec3i = teamSpawns[teamIndex.mod(teamSpawns.size)]
}

/** Gson DTO for the on-disk JSON file format. */
internal class MapFileDto {
    @SerializedName("id")
    var id: String? = null

    @SerializedName("display_name")
    var displayName: String? = null

    @SerializedName("priority")
    var priority: Int = 0

    @SerializedName("bounds_min")
    var boundsMin: IntArray? = null

    @SerializedName("bounds_max")
    var boundsMax: IntArray? = null

    @SerializedName("team_spawns")
    var teamSpawns: Array<IntArray>? = null

    @SerializedName("pieces")
    var pieces: Array<PieceDto>? = null
}

internal class PieceDto {
    @SerializedName("template")
    var template: String? = null

    @SerializedName("origin")
    var origin: IntArray? = null

    @SerializedName("rotation")
    var rotation: String? = null

    @SerializedName("mirror")
    var mirror: String? = null
}

internal fun parseRotation(value: String?): Rotation = when (value?.trim()?.lowercase()) {
    null, "", "none" -> Rotation.NONE
    "90", "clockwise_90", "cw90" -> Rotation.CLOCKWISE_90
    "180", "clockwise_180", "cw180" -> Rotation.CLOCKWISE_180
    "270", "counterclockwise_90", "ccw90" -> Rotation.COUNTERCLOCKWISE_90
    else -> throw IllegalArgumentException("unknown rotation: $value")
}

internal fun parseMirror(value: String?): Mirror = when (value?.trim()?.lowercase()) {
    null, "", "none" -> Mirror.NONE
    "left_right", "left-right", "lr" -> Mirror.LEFT_RIGHT
    "front_back", "front-back", "fb" -> Mirror.FRONT_BACK
    else -> throw IllegalArgumentException("unknown mirror: $value")
}

internal fun MapFileDto.toMetadata(fileId: String): MapMetadata {
    val min = boundsMin ?: throw IllegalArgumentException("bounds_min missing")
    val max = boundsMax ?: throw IllegalArgumentException("bounds_max missing")
    require(min.size == 3 && max.size == 3) { "bounds must be [x,y,z]" }
    val spawns = (teamSpawns ?: emptyArray())
        .mapNotNull { arr -> if (arr.size == 3) Vec3i(arr[0], arr[1], arr[2]) else null }
    require(spawns.isNotEmpty()) { "team_spawns required (list of [x,y,z])" }
    val parsedPieces = (pieces ?: emptyArray()).mapNotNull { dto ->
        val tpl = dto.template ?: return@mapNotNull null
        val org = dto.origin ?: return@mapNotNull null
        if (org.size != 3) return@mapNotNull null
        MapPiece(tpl, Vec3i(org[0], org[1], org[2]), parseRotation(dto.rotation), parseMirror(dto.mirror))
    }
    return MapMetadata(
        id = id ?: fileId,
        displayName = displayName ?: (id ?: fileId),
        priority = priority,
        boundsMin = Vec3i(min[0], min[1], min[2]),
        boundsMax = Vec3i(max[0], max[1], max[2]),
        teamSpawns = spawns,
        pieces = parsedPieces,
    )
}
