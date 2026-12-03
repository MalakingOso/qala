package com.qala.app

import androidx.compose.runtime.saveable.SaverScope
import com.qala.app.today.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Nav stack transitions, focus routes, AllExercises/Rest parent tracking, and Saver round-trip. */
class NavTest {
    @Test
    fun routeIdsFocusFlagsAndBackStack() {
        val all = Route.tabs + Route.History + Route.Settings + Route.Plates + Route.CheckIn + Route.WarmUp + Route.Workout + Route.Rest + Route.Run + Route.AllExercises
        for (r in all) assertEquals(r, Route.fromId(r.id))
        assertEquals(Route.Today, Route.fromId("nope"))
        assertEquals(listOf(Route.WarmUp, Route.Workout, Route.Rest, Route.AllExercises), all.filter { it.isFocus })

        // Tabs back -> Today -> null; pushed screens return to originating tab.
        assertEquals(Nav(), Nav().selectTab(Route.Body).back())
        assertNull(Nav().back())
        assertEquals(Nav(Route.Plan), Nav().selectTab(Route.Plan).go(Destination.History).back())
        assertEquals(Nav(Route.Plan), Nav().selectTab(Route.Plan).push(Route.History).push(Route.Settings).back())
        assertEquals(Nav(), Nav().push(Route.Settings).push(Route.Plates).back())
    }

    @Test
    fun workoutRestAllExercisesNestingAndSaver() {
        // Plan -> Workout -> Rest -> AllExercises unwinds cleanly, and jumping to Workout clears Rest+AllExercises.
        val grid = Nav().selectTab(Route.Plan).push(Route.Workout).push(Route.Rest).push(Route.AllExercises)
        assertEquals(Nav(Route.Rest, Route.Plan), grid.back())
        assertEquals(Nav(Route.Workout, Route.Plan), grid.back()!!.back())
        assertEquals(Nav(Route.Plan), grid.back()!!.back()!!.back())

        val jumped = Nav().push(Route.Workout).push(Route.Rest).push(Route.AllExercises).push(Route.Workout)
        assertEquals(Nav(Route.Workout, Route.Today), jumped)
        assertEquals(Nav(), jumped.back())

        val saved = with(Nav.Saver) { SaverScope { true }.save(grid)!! }
        assertEquals(grid, Nav.Saver.restore(saved))
        assertEquals(Nav(Route.Workout), Nav.Saver.restore(listOf("workout", "today")))
    }
}
