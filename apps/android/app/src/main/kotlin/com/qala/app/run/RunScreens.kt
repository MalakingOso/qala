package com.qala.app.run

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.qala.app.LocalAppContainer
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.GymSettings

/*
 * Run (DESIGN 7.14): Start, Live and Summary over the run state in [RunRecording], on the wash (DECISIONS S51) but for an outdoor
 * Live, which is a full-screen map ([LiveMapRun]). Start shows the
 * planned run, the GPS, the cues switch and asks for what the run needs, with Start run in a bar at the bottom; the treadmill Live draws the
 * time largest, a square ember pause and Finish run in the bar; Summary draws six figures and the
 * run's charts on the wash, then the splits and the effort pick on cards, then Save. No
 * rTSS, climb or "for tomorrow", and the guided run is not built (DECISIONS S40).
 */

/**
 * Which of the three screens, from the run state. [onBack] leaves the route (a saved or discarded run goes back to where it started).
 * Each screen has its own scroll state, so a Live that was scrolled does not hand the Summary an offset.
 */
@Composable
fun RunRoute(snapshot: EngineSnapshot, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val state by container.runRecording.state.collectAsState()
    val gym by container.settings.gym.collectAsState(initial = GymSettings())
    when (val s = state) {
        RunState.Idle -> StartRun(snapshot, gym, onBack)
        is RunState.Active -> if (s.run.indoor) LiveRun(s, snapshot.unit, onBack) else LiveMapRun(s, snapshot.unit)
        is RunState.Finished -> RunSummary(s, snapshot.unit, onBack)
    }
}
