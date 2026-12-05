package com.hhpps.common.map

import com.google.gson.annotations.SerializedName
import net.minecraft.core.Vec3i

/**
 * Immutable description of a match map (see docs/schemas.md §1).
 * For P1a only id/displayName/priority/bounds/teamSpawns are consumed; the structure
 * piece list arrives with the NBT loader in P1a-batch-2.
 */
data class MapMetadata(
    val id: String,
    val displayName: String,
    val priority: Int,
    val boundsMin: Vec3i,
    val boundsMax: Vec3i,
    val teamSpawns: List<Vec3i>,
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
}

internal fun MapFileDto.toMetadata(fileId: String): MapMetadata {
    val min = boundsMin ?: throw IllegalArgumentException("bounds_min missing")
    val max = boundsMax ?: throw IllegalArgumentException("bounds_max missing")
    require(min.size == 3 && max.size == 3) { "bounds must be [x,y,z]" }
    val spawns = (teamSpawns ?: emptyArray())
        .mapNotNull { arr -> if (arr.size == 3) Vec3i(arr[0], arr[1], arr[2]) else null }
    require(spawns.isNotEmpty()) { "team_spawns required (list of [x,y,z])" }
    return MapMetadata(
        id = id ?: fileId,
        displayName = displayName ?: (id ?: fileId),
        priority = priority,
        boundsMin = Vec3i(min[0], min[1], min[2]),
        boundsMax = Vec3i(max[0], max[1], max[2]),
        teamSpawns = spawns,
    )
}
