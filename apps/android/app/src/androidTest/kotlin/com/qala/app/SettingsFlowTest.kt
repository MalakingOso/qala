package com.qala.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qala.data.core.PlatePairs
import com.qala.data.db.QalaDatabase
import com.qala.data.model.AppearanceSettings
import com.qala.data.model.CueEvery
import com.qala.data.model.EquipmentItem
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.data.model.RunningSettings
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.repo.DeviceClock
import com.qala.data.repo.RepoEnv
import com.qala.data.repo.StubStage
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings over the real app on the debug seed: a value changed in Settings is the value the rest of the app uses.
 * The clock is held on a Friday noon, a lift day.
 */
@RunWith(AndroidJUnit4::class)
class SettingsFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class TestClock(val noon: ZonedDateTime) : DeviceClock {
        override val zone: ZoneId = noon.zone
        override fun nowMs(): Long = noon.toInstant().toEpochMilli()
    }

    private val clock = TestClock(
        ZonedDateTime.now(ZoneId.systemDefault()).with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)).withHour(12).withMinute(0).withSecond(0).withNano(0),
    )

    @Before
    fun notifications() = allowNotifications(context)

    @After
    fun close() = scope.cancel()

    private fun container() =
        AppContainer(QalaDatabase.inMemory(context), env = RepoEnv(clock = clock), scope = scope, seedInDebug = true).also { it.start() }

    private fun showApp(container: AppContainer) = rule.setContent {
        CompositionLocalProvider(LocalAppContainer provides container) { QalaApp() }
    }

    private fun waitFor(timeoutMs: Long = 120_000, condition: () -> Boolean) = rule.waitUntil(timeoutMs, condition)

    private fun textShown(text: String, substring: Boolean = false) =
        rule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false) = waitFor { textShown(text, substring) }

    private fun railSays(text: String) = waitFor { rule.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty() }

    private val sheetPane = { title: String -> SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title) }

    private fun inSheet(title: String, text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(sheetPane(title)))

    private fun openSettings(container: AppContainer) {
        showApp(container)
        waitForText("GZCLP DAY", substring = true)
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("TRAINING STATUS")
    }

    // ---- equipment ----

    @Test
    fun withoutATheragunTheWarmupHasNoTheragunRows() = runBlocking {
        val container = container()
        showApp(container)
        waitForText("GZCLP DAY", substring = true)
        container.settings.setOwned(EquipmentItem.Percussion, false)
        waitFor { !container.workout.gym.value.equipment.percussion }
        container.checkIns.save(7.0)
        railSays("Day stages: warm-up now, 1 of 3 done")
        rule.onNodeWithText("Start warm-up").performClick()
        waitForText("Soft tissue")
        waitForText("Foam roller", substring = true)
        assertFalse("no Theragun in the soft tissue rows", textShown("Theragun", substring = true))
        container.database.close()
    }
}
