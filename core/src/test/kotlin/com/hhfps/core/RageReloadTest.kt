package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 狂暴针剂 +50% 换弹：起表时间要往前挪 1/3 的整段换弹时长。 */
class RageReloadTest {

    @Test
    fun `saving is one third of a full reload`() {
        assertEquals(1000L, EquipmentRules.rageReloadSavingMillis(3000))
        assertEquals(0L, EquipmentRules.rageReloadSavingMillis(0))
        assertEquals(0L, EquipmentRules.rageReloadSavingMillis(-5))
    }

    @Test
    fun `a raging reload finishes in two thirds of the time`() {
        val total = 2400L
        val left = total - EquipmentRules.rageReloadSavingMillis(total)
        assertTrue(left <= total * 2 / 3 + 1, "expected 2/3 of $total, got $left")
    }
}
