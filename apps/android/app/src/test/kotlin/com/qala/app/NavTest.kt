package com.qala.app

import com.qala.app.exercise.ExerciseRef
import com.qala.app.today.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The back stack's rules: tabs, push (a screen already on the stack is returned to), Back, and which screens drop the bar. */
class NavTest {
    private val root = RootStack
    private val lift = Route.Exercise(ExerciseRef("squat"))

    @Test
    fun tabsAndFocusFlags() {
        val detail = Route.RunDetail("r1")
        val all = Route.tabs + Route.History + Route.Settings + Route.Plates + Route.CheckIn + Route.WarmUp + Route.Workout + Route.Rest + Route.Run + Route.AllExercises + detail
        assertEquals(listOf(Route.WarmUp, Route.Workout, Route.Rest, Route.AllExercises), all.filter { it.isFocus })
        assertEquals(root, selectTab(Route.Today))
        assertEquals(listOf(Route.Today, Route.Body), selectTab(Route.Body))
        // Tab back -> Today -> null.
        assertEquals(root, selectTab(Route.Body).back())
        assertNull(root.back())
        // The bar keeps the tab a screen was opened from.
        assertEquals(Route.Today, root.push(Route.Settings).tab)
        assertEquals(Route.Plan, selectTab(Route.Plan).push(Route.History).push(Route.LiftDetail("l1")).tab)
        // A run detail is pushed over History; Back returns to History.
        assertTrue(detail.isPushed)
        assertEquals(root + Route.History + detail, root.push(Route.History).push(detail))
        assertEquals(root + Route.History, root.push(Route.History).push(detail).back())
    }

    @Test
    fun pushedScreensGoBackOneAtATime() {
        assertEquals(selectTab(Route.Plan), selectTab(Route.Plan).go(Destination.History).back())
        // History, then Settings, then Back lands on History, not on the tab under both.
        assertEquals(selectTab(Route.Plan) + Route.History, selectTab(Route.Plan).push(Route.History).push(Route.Settings).back())
        // Settings, then Plates, then Back lands on Settings.
        assertEquals(root + Route.Settings, root.push(Route.Settings).push(Route.Plates).back())
        // Settings, calculator, Edit plates: Back returns to the calculator, and the page's Calculator button returns to it too.
        val edit = root.push(Route.Settings).push(Route.Plates).push(Route.SettingsPage("Plates"))
        assertEquals(root + Route.Settings + Route.Plates, edit.back())
        assertEquals(root + Route.Settings + Route.Plates, edit.push(Route.Plates))
    }

    @Test
    fun theSecondBackKeepsTheParent() {
        // Workout, then All exercises, then an exercise, then Back twice lands on the workout.
        val deep = root.push(Route.Workout).push(Route.AllExercises).push(lift)
        assertEquals(root + Route.Workout + Route.AllExercises, deep.back())
        assertEquals(root + Route.Workout, deep.back()!!.back())
        assertEquals(root, deep.back()!!.back()!!.back())

        // Plan -> Workout -> Rest -> All exercises unwinds one screen at a time.
        val grid = selectTab(Route.Plan).push(Route.Workout).push(Route.Rest).push(Route.AllExercises)
        assertEquals(selectTab(Route.Plan) + Route.Workout + Route.Rest, grid.back())
        assertEquals(selectTab(Route.Plan) + Route.Workout, grid.back()!!.back())
        assertEquals(selectTab(Route.Plan), grid.back()!!.back()!!.back())
    }

    @Test
    fun aScreenAlreadyOnTheStackIsReturnedTo() {
        // Jumping to the workout from All exercises or Rest drops what was opened over it.
        assertEquals(root + Route.Workout, root.push(Route.Workout).push(Route.Rest).push(Route.AllExercises).push(Route.Workout))
        // The Warm-up the workout linked to goes back to it on Start.
        assertEquals(root + Route.Workout, root.push(Route.Workout).push(Route.WarmUp).push(Route.Workout))
        // A Warm-up opened from Today is replaced by the workout, so Back goes home.
        assertEquals(root + Route.Workout, root.push(Route.WarmUp).push(Route.Workout))
        assertEquals(root + Route.Workout, root.push(Route.WarmUp).push(Route.AllExercises).push(Route.Workout))
        // The same lift twice does not stack.
        assertEquals(root + Route.Workout + lift, root.push(Route.Workout).push(lift).push(lift))
        // A different lift does.
        val other = Route.Exercise(ExerciseRef("bench"))
        assertEquals(root + Route.Workout + lift + other, root.push(Route.Workout).push(lift).push(other))
    }

    @Test
    fun finishingReplacesTheFlowWithTheSummary() {
        assertEquals(root + Route.SessionComplete, root.push(Route.Workout).push(Route.Rest).finish())
        assertEquals(selectTab(Route.Plan) + Route.SessionComplete, selectTab(Route.Plan).push(Route.Workout).push(lift).finish())
        assertEquals(root, root.push(Route.Workout).finish().back())
    }

    @Test
    fun theBarIsDroppedInTheFlowAndOnAnExerciseOpenedFromIt() {
        assertTrue(root.push(Route.Workout).hidesBar)
        assertTrue((root + Route.Workout + lift).hidesBar)
        assertTrue((selectTab(Route.Progress) + lift).hidesBar)
        assertTrue(root.push(Route.Settings).hidesBar)
        assertFalse(selectTab(Route.Progress).hidesBar)
        // An entry is judged by the one under it, so one that is leaving does not change with the stack.
        assertFalse((root + Route.Workout + lift).hidesBarAt(0))
    }
}
