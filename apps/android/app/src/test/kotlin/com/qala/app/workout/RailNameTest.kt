package com.qala.app.workout

import org.junit.Assert.assertEquals
import org.junit.Test

class RailNameTest {
    @Test
    fun onlyATrailingEquipmentNameIsDropped() {
        assertEquals("Chest Press", railName("Chest Press, Leverage Machine"))
        assertEquals("Standing Row Rear Delt, Horizontal, With Rope", railName("Standing Row Rear Delt, Horizontal, With Rope"))
        assertEquals("Standing Row Rear Delt, Horizontal, With Rope", railName("Standing Row Rear Delt, Horizontal, With Rope, Cable"))
        assertEquals("Lat Pulldown", railName("Lat Pulldown"))
    }
}
