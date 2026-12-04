package com.hhpps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapPriorityResolverTest {
    private val maps = listOf(
        MapPriorityResolver.MapEntry("crossroads", 10),
        MapPriorityResolver.MapEntry("warehouse", 8),
        MapPriorityResolver.MapEntry("harbor", 5),
    )
    private val needed = 15
    private val freeAll = mapOf("crossroads" to 30, "warehouse" to 30, "harbor" to 30)

    @Test
    fun configOrderWithoutPreferences() {
        val sel = MapPriorityResolver.select(maps, emptyMap(), freeAll, needed, true)!!
        assertEquals("crossroads", sel.map.id)
        assertTrue(sel.downgraded)
    }

    @Test
    fun preferenceBeatsConfigOrder() {
        val sel = MapPriorityResolver.select(maps, mapOf("harbor" to 1), freeAll, needed, true)!!
        assertEquals("harbor", sel.map.id)
        assertFalse(sel.downgraded)
    }

    @Test
    fun moreVotesWinAmongPreferred() {
        val sel = MapPriorityResolver.select(maps, mapOf("crossroads" to 1, "harbor" to 3), freeAll, needed, true)!!
        assertEquals("harbor", sel.map.id)
        assertFalse(sel.downgraded)
    }

    @Test
    fun fullPreferredFallsBackToConfigOrder() {
        val free = freeAll + ("harbor" to 5) // too full for the pending match
        val sel = MapPriorityResolver.select(maps, mapOf("harbor" to 5), free, needed, true)!!
        assertEquals("crossroads", sel.map.id)
        assertTrue(sel.downgraded)
    }

    @Test
    fun noCapacityMeansNoSelection() {
        assertNull(MapPriorityResolver.select(maps, emptyMap(), freeAll, needed, false))
        assertNull(MapPriorityResolver.select(maps, emptyMap(), mapOf("crossroads" to 0, "warehouse" to 0, "harbor" to 0), needed, true))
    }
}
