package com.qala.app.workout

import org.junit.Assert.assertEquals
import org.junit.Test

class RailNameTest {
    @Test
    fun onlyALongTitleLosesItsEquipment() {
        assertEquals("Dumbbell Bench Press", railName("Dumbbell Bench Press"))
        assertEquals("Barbell Bent Over Row", railName("Barbell Bent Over Row"))
        assertEquals("Bulgarian Split Squat", railName("Dumbbell Bulgarian Split Squat"))
        assertEquals("Chest-Supported Row", railName("Machine Chest-Supported Row"))
        assertEquals("Trap Bar Deadlift", railName("Trap Bar Deadlift"))
    }
}
