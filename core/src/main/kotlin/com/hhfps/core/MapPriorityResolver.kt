package com.hhfps.core

/**
 * Pure map-selection logic for the matchmaking queue (decision 2.1.4: players choose a
 * preferred map; the configured global priority list breaks ties; full maps are skipped and
 * the next candidate is used automatically).
 *
 * Semantics:
 *  1. viable = maps with enough free slots (and overall server capacity);
 *  2. among viable, maps that queued parties chose as their first choice win first,
 *     ordered by preference count desc, then configured priority order;
 *  3. if nothing preferred is viable, fall back to configured priority order.
 *
 * No Minecraft imports: unit-testable offline.
 */
object MapPriorityResolver {

    data class MapEntry(val id: String, val priority: Int)

    data class Selection(val map: MapEntry, val downgraded: Boolean)

    /**
     * @param candidates       configured maps in server priority order (highest first)
     * @param preferred        mapId -> number of queued parties that put it first
     * @param freeSlots        mapId -> free match slots
     * @param neededSlots      slots the pending match needs
     * @param serverCapacityOk whether the server can start another instance at all
     */
    fun select(
        candidates: List<MapEntry>,
        preferred: Map<String, Int>,
        freeSlots: Map<String, Int>,
        neededSlots: Int,
        serverCapacityOk: Boolean,
    ): Selection? {
        if (!serverCapacityOk) return null
        val viable = candidates.withIndex().filter { (_, m) -> (freeSlots[m.id] ?: 0) >= neededSlots }
        if (viable.isEmpty()) return null

        val preferredViable = viable.filter { (_, m) -> (preferred[m.id] ?: 0) > 0 }
        val pool = preferredViable.ifEmpty { viable }

        val chosen = pool.minWithOrNull(
            compareBy(
                { (preferred[it.value.id] ?: 0) * -1 }, // more votes first
                { it.index },                          // then configured priority
            ),
        )!!.value

        val downgraded = (preferred[chosen.id] ?: 0) == 0
        return Selection(chosen, downgraded)
    }
}
