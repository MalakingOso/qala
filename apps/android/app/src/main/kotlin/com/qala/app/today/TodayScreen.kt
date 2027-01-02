package com.qala.app.today

import androidx.compose.ui.layout.layoutId
import com.qala.design.LocalHaze
import dev.chrisbanes.haze.hazeSource
import com.qala.design.KitLink
import com.qala.app.workout.GrainOverlay
import com.qala.data.engine.EngineSnapshot
import com.qala.data.stats.Stats
import com.qala.app.stats.MusclesCard
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import com.qala.app.plan.TodayDayCards
import androidx.compose.foundation.layout.heightIn
import com.qala.design.KitType
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import com.qala.design.OnCard
import com.qala.design.Kit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.plates.PlateFaces
import com.qala.app.plates.rememberPlateHint
import com.qala.app.rememberFromRun
import com.qala.app.run.RunState
import com.qala.app.skip.SkipSheetState
import com.qala.data.model.GymSettings
import com.qala.data.today.StageId
import com.qala.design.Card
import com.qala.design.DayTimelineRow
import com.qala.design.DayTimelineRowHeight
import com.qala.design.DayTimelineVertical
import com.qala.design.GroupLabel
import com.qala.design.IconButton
import com.qala.design.PreviewBar
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import com.qala.design.SheetCard
import com.qala.design.TabBarHeight
import com.qala.design.nextStage
import com.qala.design.sheetColor
import com.qala.design.SheetRise
import com.qala.design.SheetSolid
import com.qala.design.sheetSurface

/**
 * Today's own state: which stage is being previewed. It lives in the shell, above the route, because the skip sheet is
 * composed over the whole window (the tab bar included) while the timeline and the cards live in the content.
 * Previewing is by stage id, with null meaning "follow now", so the screen stays on now when Mark done moves it. It
 * is reset whenever Today is left.
 */
@Stable
class TodayUiState {
    var previewing by mutableStateOf<String?>(null)

    /** The session a tapped dot wants to see on Plan, which clears it once it is there. Leaving Today does not. */
    var planFocus by mutableStateOf<StageId?>(null)

    /** The skip sheet, composed by the shell over the whole window. */
    val skip = SkipSheetState()

    fun reset() {
        previewing = null
        skip.close()
    }

    /** Moves the preview to the stage at [index] (the now stage clears it). */
    fun show(model: TodayModel, index: Int) {
        previewing = previewFor(model.stages, model.nowIndex, index)
    }

    /** A tap on the dot at [index]: a lift or the run opens on Plan, any other stage is shown here. */
    fun tap(model: TodayModel, index: Int, onGo: (Destination) -> Unit) {
        val stage = model.stages[index]
        if (!stage.opensPlan) return show(model, index)
        planFocus = StageId.entries.first { it.railId == stage.id }
        onGo(Destination.Plan)
    }
}

/**
 * Today (DECISIONS S48, DESIGN 7.1): the day's film behind the whole screen, the head and the day timeline over it, the hero for the
 * stage being looked at, and a three-stop drawer under it holding everything else. [TodayLayout] places the layers and the
 * [DrawerState] moves them; this composes what goes in each.
 *
 * Nothing here reads the drawer while composing except the boolean that decides which version of the timeline is the one on show,
 * so a drag recomposes nothing but the two timelines as it crosses over. [scroll] is the list's, which the shell owns.
 */
@Composable
fun TodayScreen(
    load: TodayLoad,
    ui: TodayUiState,
    scroll: ScrollState,
    onGo: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = (load as? TodayLoad.Ready)?.model
    val drawer = rememberDrawerState()
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    DrawerBack(drawer, enabled = model != null)

    Box(modifier.fillMaxSize().then(if (model != null) Modifier.drawerGestures(drawer) else Modifier)) {
        TodayFilm(
            parallaxPx = { drawer.anchors?.let { -0.08f * (it.closed - drawer.t) } ?: 0f },
            extraScrim = { 0.26f * drawer.q1 + 0.2f * drawer.q2 },
        )
        if (model == null) {
            Box(Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = TabBarHeight + 24.dp).navigationBarsPadding()) { PlainNote(load) }
            TodayIcons(onGo, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 8.dp))
        } else {
            val viewing = viewingIndex(model.stages, model.nowIndex, ui.previewing)
            // A run that is recording (or waiting on its Summary) keeps the app's GPS and a notification going, so Today leads back to it
            // instead of hiding it behind the tab bar.
            val hasRun = rememberFromRun { it !is RunState.Idle }
            // Remembered so the hero stays the same object, and its layers are skipped, until something it says changes.
            val hero = remember(model, viewing, hasRun) {
                val planned = model.hero(viewing)
                if (hasRun && viewing == model.nowIndex) planned.copy(cta = Cta("Back to run", Destination.Run, CtaIcon.SportShoe), ctaEnabled = true) else planned
            }
            // A window too short for a hero over a sheet (a phone on its side) gets the day as one scrolling column over the film.
            if (LocalConfiguration.current.screenHeightDp < 480) {
                TodayCompact(model, hero, viewing, ui, scroll, onGo)
            } else {
                TodayLayout(drawer, statusTop, navBottom, Modifier.fillMaxSize()) {
                    TodayContent(model, hero, viewing, ui, drawer, scroll, onGo)
                }
            }
        }
    }
}

/** Back closes the drawer, one press from half or full, before it leaves Today. On its own, so a new stop recomposes this and not the screen. */
@Composable
private fun DrawerBack(drawer: DrawerState, enabled: Boolean) {
    BackHandler(enabled = enabled && drawer.stop != DrawerStop.Closed) { drawer.settle(DrawerStop.Closed) }
}

private val OverFilm = Color.White.copy(alpha = 0.88f)
private val EmberOnFilm = Color(0xFFFB923C)
private val FilmShadow = Shadow(Color(0x66000000), Offset(0f, 2f), 10f)
private fun titleColor(hero: Hero): Color = if (hero.dayDone) Kit.Done else Color.White

private val HeroKicker = QalaType.groupLabel.copy(shadow = FilmShadow)
private val HeroTitle = QalaType.stageTitle.copy(fontSize = 30.sp, lineHeight = 34.sp, shadow = FilmShadow)
private val HeroMeta = QalaType.body.copy(fontSize = 13.sp, lineHeight = 17.sp, shadow = FilmShadow)
private val HeroNumber = QalaType.figure.copy(fontSize = 96.sp, lineHeight = 96.sp, letterSpacing = (-0.02).em, shadow = FilmShadow)
private val HeroUnit = QalaType.figureUnit.copy(fontSize = 14.sp, lineHeight = 18.sp, shadow = FilmShadow)
private val HeroCaption = QalaType.log.copy(fontSize = 10.sp, lineHeight = 12.sp, shadow = FilmShadow)
private val PlateHeight = 34f

@Composable
private fun TodayIcons(onGo: (Destination) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier) {
        IconButton(QalaIcons.History, "History", { onGo(Destination.History) }, tint = Color.White)
        IconButton(QalaIcons.Settings, "Settings", { onGo(Destination.Settings) }, tint = Color.White)
    }
}

/** Every layer of Today, each in its own slot for [TodayLayout] to place. */
@Composable
private fun TodayContent(
    model: TodayModel,
    hero: Hero,
    viewing: Int,
    ui: TodayUiState,
    drawer: DrawerState,
    scroll: ScrollState,
    onGo: (Destination) -> Unit,
) {
    val container = LocalAppContainer.current
    val gym by container.settings.gym.collectAsState(initial = GymSettings())
    val saveError by container.workout.saveError.collectAsState()
    val bottomInset = TabBarHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // What the tab bar's glass blurs on Today: the sheet and what is on it. The film cannot be.
    val frosted = LocalHaze.current?.let { Modifier.hazeSource(it) } ?: Modifier

    // Which timeline is the one on show: the vertical list while the sheet is mostly down, the row once it is mostly up. Read inside the two
    // timelines' own layers, so crossing over in the middle of a drag recomposes those and nothing else.
    val rowActive = remember(drawer) { derivedStateOf { drawer.anchors?.rowOnly == true || drawer.q1 >= 0.47f } }

    // The head: the weekday and the kind of day, the title, and the preview bar while another stage is being previewed.
    Layer(Slot.Head, Modifier.semantics { isTraversalGroup = true; traversalIndex = -3f }) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Column(Modifier.padding(start = 20.dp, end = 104.dp, top = 6.dp)) {
                QalaText(model.eyebrow.uppercase(), Modifier.padding(bottom = 2.dp), KitType.title(11, 1.4f).copy(shadow = FilmShadow), OverFilm, maxLines = 1)
                QalaText("TODAY", Modifier.semantics { heading(); contentDescription = "Today" }, QalaType.pageTitle.copy(fontSize = 36.sp, lineHeight = 42.sp, shadow = FilmShadow), Color.White)
            }
            PreviewBar(
                visible = viewing != model.nowIndex,
                label = model.stages.getOrNull(viewing)?.label.orEmpty(),
                onBackToNow = { ui.previewing = null },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
    Layer(Slot.Icons) { TodayIcons(onGo) }

    Layer(Slot.TimelineV, Modifier.semantics { isTraversalGroup = true; traversalIndex = -2f }) {
        DayTimelineVertical(model.stages, viewing, active = !rowActive.value, onSelect = { ui.tap(model, it, onGo) }, onStep = { ui.show(model, nextStage(model.stages, viewing, it)) })
    }
    Layer(Slot.TimelineRow, Modifier.semantics { isTraversalGroup = true; traversalIndex = -2f }) {
        OnCard {
            DayTimelineRow(
                model.stages, viewing, active = rowActive.value, onSelect = { ui.tap(model, it, onGo) }, onStep = { ui.show(model, nextStage(model.stages, viewing, it)) },
                dock = { drawer.docked }, ink = { smooth((drawer.q2 - 0.02f) / 0.4f) },
                gather = { if (drawer.anchors?.rowOnly == true) 1f else smooth(drawer.q1) },
            )
        }
    }

    // The hero, a part at a time, so the layout can scale and move each one.
    Layer(Slot.Kicker) { QalaText(hero.kicker.uppercase(), style = HeroKicker, color = if (hero.now) EmberOnFilm else OverFilm, maxLines = 1) }
    Layer(Slot.Title) { QalaText(hero.title.uppercase(), Modifier.semantics { heading(); contentDescription = hero.title }, HeroTitle, titleColor(hero), maxLines = 2) }
    if (hero.meta.isNotEmpty()) Layer(Slot.Meta) { QalaText(hero.meta, style = HeroMeta, color = OverFilm, maxLines = 3) }
    hero.figure?.let { figure ->
        Layer(Slot.Number) { QalaText(figure.value, style = HeroNumber, color = Color.White, maxLines = 1) }
        if (figure.unitText.isNotEmpty()) Layer(Slot.Unit) { QalaText(figure.unitText, style = HeroUnit, color = OverFilm, maxLines = 1) }
        // The plates of one side of the top set follow "Show plates" in Settings.
        val plateHint = rememberPlateHint(figure.plateLoad, gym.plates, enabled = gym.rest.showPlates)
        if (plateHint != null && plateHint.perSide.isNotEmpty()) {
            Layer(Slot.Plates) { PlateFaces(plateHint.perSide, gym.plates.plates, height = PlateHeight) }
            Layer(Slot.Caption) { QalaText(plateHint.shorthand, style = HeroCaption, color = OverFilm, maxLines = 1) }
        }
    }

    // Past half folded the bar is on show and the block under it is not, so only one of the two answers to Start.
    val folded by remember(drawer) { derivedStateOf { drawer.shutShare > 0.5f } }

    // The action block: what the stage says and its buttons. White over the film, ink once it is over the cream sheet.
    Layer(Slot.Action, if (folded) Modifier.clearAndSetSemantics { } else Modifier.semantics { isTraversalGroup = true; traversalIndex = 0f }) {
        ActionBlock(hero, saveError, { drawer.q1 }, onGo)
    }

    // The sheet. Its peek is decoration (the list has the same cards for TalkBack), and the list is always in the semantics tree.
    Layer(Slot.Sheet, frosted.clearAndSetSemantics { }) {
        Box(Modifier.fillMaxSize().sheetSurface(sheetColor()) { 0.3f * drawer.q1 + 0.2f * drawer.q2 })
    }
    Layer(Slot.Peek, frosted.clearAndSetSemantics { }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A closed drawer's cards open it.
            val open = Modifier.clickable(interactionSource = null, indication = null) { drawer.settle(DrawerStop.Half) }
            // On a two-a-day the afternoon is what rides above the tab bar with the run; otherwise the run and readiness do.
            // Once the morning is lifted it takes that place, so that it is plain from the closed drawer.
            val lifted = model.amDone ?: model.pmLift
            PeekTile(lifted ?: model.nextRun, Modifier.weight(1f).then(open))
            PeekTile(if (lifted != null) model.nextRun else model.readiness, Modifier.weight(1f).then(open))
        }
    }
    Layer(Slot.List, frosted.semantics { isTraversalGroup = true; traversalIndex = 1f }) {
        Column(
            Modifier
                .fillMaxSize()
                .nestedScroll(drawer.nestedScroll)
                .verticalScroll(scroll)
                .padding(bottom = bottomInset + 16.dp),
        ) {
            PileColumn(scroll, bottomInset) {
                model.status?.let { card -> SheetCard { StatusContent(card, model, ui, onGo) } }
                TodayDayCards(model.snapshot)
                TodayMuscles(model.snapshot)
                // The river in rows of two (S82), so that a row piles like a single card. SheetCard carries its own 12 dp of air below, which the readiness tile has to as well.
                PairRow(Modifier.layoutId(RiverRow)) {
                    ReadinessTile(model.readiness, onGo, Modifier.padding(bottom = 12.dp).opens("Open Progress") { onGo(Destination.Progress) })
                    SheetCard(Modifier.opens("Open Body") { onGo(Destination.Body) }) { InfoContent(model.weight, onGo) }
                }
                PairRow(Modifier.layoutId(RiverRow)) {
                    SheetCard(Modifier.opens("Open the run") { onGo(model.nextRun.action?.to ?: Destination.Plan) }) { InfoContent(model.nextRun, onGo) }
                    SheetCard(Modifier.opens("Open Progress") { onGo(Destination.Progress) }) { WeekContent(model.week, onGo) }
                }
            }
        }
    }
    // The head folded into one bar (S82).
    drawer.scrolled = { scroll.value }
    val scope = rememberCoroutineScope()
    Layer(Slot.Fold) {
        if (folded) FoldBar(model, viewing, hero, onShow = { scope.launch { scroll.animateScrollTo(0); drawer.foldTo(0f) } }, onGo)
    }
    Layer(Slot.DayLabel) { OnCard { GroupLabel("The day") } }
    Layer(Slot.Handle) { Handle(drawer) }
    Layer(Slot.Grain) { GrainOverlay(rise = SheetRise + SheetSolid) }
}

/** The day, what is up and its button, once the head has folded. A tap on the bar brings the head back. */
@Composable
private fun FoldBar(model: TodayModel, viewing: Int, hero: Hero, onShow: () -> Unit, onGo: (Destination) -> Unit) {
    Row(
        Modifier
            .fillMaxSize()
            .background(Kit.Card, RoundedCornerShape(Kit.CardRadius))
            .clip(RoundedCornerShape(Kit.CardRadius))
            .clickable(onClickLabel = "Show the day", role = Role.Button, onClick = onShow)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            model.stages.indices.forEach { i ->
                val color = when {
                    i == viewing -> Qala.colors.accent
                    i < model.nowIndex -> Kit.Done
                    else -> Kit.Cream.copy(alpha = 0.28f)
                }
                Box(Modifier.size(10.dp).background(color, CircleShape))
            }
        }
        QalaText(hero.title.uppercase(), Modifier.weight(1f), KitType.title(17, 1.2f), Kit.Cream, maxLines = 1)
        // The button fills what it is given, so it is given its words' width.
        hero.cta?.let { PrimaryButton(it.label, onClick = { onGo(it.to) }, modifier = Modifier.width(IntrinsicSize.Max), enabled = hero.ctaEnabled, compact = true) }
    }
}

/** The day on a window too short for the drawer: the head, the row, the hero and its buttons, and the cards, in one column that scrolls. */
@Composable
private fun TodayCompact(model: TodayModel, hero: Hero, viewing: Int, ui: TodayUiState, scroll: ScrollState, onGo: (Destination) -> Unit) {
    val container = LocalAppContainer.current
    val saveError by container.workout.saveError.collectAsState()
    val bottomInset = TabBarHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(Color(0x80140A04))) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = bottomInset + 16.dp)) {
            QalaText(model.eyebrow.uppercase(), Modifier.padding(top = 6.dp, end = 96.dp), HeroKicker, OverFilm, maxLines = 1)
            QalaText("TODAY", Modifier.semantics { heading(); contentDescription = "Today" }, QalaType.pageTitle.copy(shadow = FilmShadow), Color.White)
            PreviewBar(visible = viewing != model.nowIndex, label = model.stages.getOrNull(viewing)?.label.orEmpty(), onBackToNow = { ui.previewing = null })
            Box(Modifier.padding(top = 8.dp).height(DayTimelineRowHeight)) {
                DayTimelineRow(model.stages, viewing, active = true, onSelect = { ui.tap(model, it, onGo) }, onStep = { ui.show(model, nextStage(model.stages, viewing, it)) }, dock = { 0f }, ink = { 0f }, modifier = Modifier.fillMaxWidth())
            }
            QalaText(hero.kicker.uppercase(), Modifier.padding(top = 12.dp), HeroKicker, if (hero.now) EmberOnFilm else OverFilm, maxLines = 1)
            QalaText(hero.title.uppercase(), Modifier.semantics { heading(); contentDescription = hero.title }, HeroTitle, titleColor(hero), maxLines = 2)
            if (hero.meta.isNotEmpty()) QalaText(hero.meta, style = HeroMeta, color = OverFilm)
            hero.figure?.let { QalaText(it.text, style = HeroNumber.copy(fontSize = 44.sp, lineHeight = 48.sp), color = Color.White) }
            Spacer(Modifier.height(10.dp))
            ActionBlock(hero, saveError, { 0f }, onGo)
            Spacer(Modifier.height(16.dp))
            model.status?.let { card -> SheetCard { StatusContent(card, model, ui, onGo) } }
            SheetCard(Modifier.opens("Open Progress") { onGo(Destination.Progress) }) { InfoContent(model.readiness, onGo) }
            SheetCard(Modifier.opens("Open the run") { onGo(model.nextRun.action?.to ?: Destination.Plan) }) { InfoContent(model.nextRun, onGo) }
            SheetCard(Modifier.opens("Open Progress") { onGo(Destination.Progress) }) { WeekContent(model.week, onGo) }
            SheetCard(Modifier.opens("Open Body") { onGo(Destination.Body) }) { InfoContent(model.weight, onGo) }
            TodayMuscles(model.snapshot)
        }
        TodayIcons(onGo, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 8.dp))
    }
}

/** This week's hard sets by muscle, once there are any. */
@Composable
private fun TodayMuscles(snapshot: EngineSnapshot) {
    val container = LocalAppContainer.current
    val sets by produceState(emptyList<Pair<String, Int>>(), snapshot) {
        value = withContext(container.env.work) { Stats.progress(snapshot, container.env.clock.nowMs(), container.env.clock.zone).setsByMuscle }
    }
    if (sets.isNotEmpty()) Box(Modifier.padding(bottom = 12.dp)) { MusclesCard(sets) }
}

/** The action block between the hero and the list: the save error, the stage's own lines, Start, and what goes with it. */
@Composable
private fun ActionBlock(hero: Hero, saveError: String?, ink: () -> Float, onGo: (Destination) -> Unit) {
    val c = Qala.colors
    // White over the film, the secondary ink over the cream sheet, turning as the sheet comes up. Read when drawn.
    val text = { lerp(OverFilm, c.fgSecondary, ink()) }
    val accent = { lerp(EmberOnFilm, c.accent, ink()) }
    Column(Modifier.fillMaxWidth()) {
        saveError?.let { message ->
            // The workout could not be saved and is kept (D34): Resume, in the hero under this, tries again.
            QalaText("NOT SAVED", accent, style = HeroKicker.copy(shadow = null), maxLines = 1)
            QalaText(message, text, Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, BodyStyle)
        }
        hero.lines.forEach { QalaText(it, text, Modifier.padding(bottom = 2.dp), BodyStyle) }
        if (hero.cta != null || hero.skip != null) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                hero.cta?.let { PrimaryButton(it.label, onClick = { onGo(it.to) }, modifier = Modifier.weight(1f), enabled = hero.ctaEnabled, compact = true) }
                // A dark pill of its own, so it reads on the film and on the paper alike.
                hero.skip?.let { SkipPill(it.label) { onGo(it.to) } }
            }
        }
        hero.note?.let { QalaText(it, text, Modifier.padding(top = 10.dp), QalaType.body.copy(fontSize = 12.sp, lineHeight = 17.sp)) }
        hero.link?.let { KitLink(it.label, onClick = { onGo(it.to) }, Modifier.padding(top = 8.dp), go = true, dark = true) }
    }
}

@Composable
private fun SkipPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.background(Kit.Card, RoundedCornerShape(Kit.PillRadius)).clip(RoundedCornerShape(Kit.PillRadius)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        QalaText(label, style = KitType.title(14, 1.3f), color = Kit.Cream, maxLines = 1)
    }
}

/** The grab bar. A tap goes to the next stop (closed, half, full, closed); the same click is what TalkBack and a test use. */
@Composable
private fun Handle(drawer: DrawerState) {
    val c = Qala.colors
    val state = when (drawer.stop) {
        DrawerStop.Closed -> "Closed"
        DrawerStop.Half -> "Half open"
        DrawerStop.Full -> "Open"
    }
    val label = when (drawer.stop) {
        DrawerStop.Closed -> "Open the drawer"
        DrawerStop.Half -> "Open the drawer fully"
        DrawerStop.Full -> "Close the drawer"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics { contentDescription = "Day drawer"; stateDescription = state }
            .clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button) { drawer.cycle() }
            .drawBehind {
                val d = density
                drawRoundRect(c.fg.copy(alpha = 0.28f), Offset((size.width - 36f * d) / 2f, 8f * d), Size(36f * d, 4f * d), CornerRadius(2f * d))
            },
    )
}

@Composable
private fun PlainNote(load: TodayLoad) {
    val c = Qala.colors
    Card {
        when (load) {
            is TodayLoad.Failed -> {
                GroupLabel("Today")
                QalaText("Today could not be worked out.", Modifier.padding(top = 4.dp).semantics { heading() }, QalaType.cardTitle)
                QalaText(load.message, Modifier.padding(top = 6.dp), BodyStyle, Qala.colors.fgSecondary)
            }
            else -> {
                GroupLabel("Today")
                QalaText("Getting your day ready.", Modifier.padding(top = 4.dp), QalaType.cardTitle)
            }
        }
    }
}

/** The glyph a button's icon name stands for. */
internal fun CtaIcon.vector() = when (this) {
    CtaIcon.None -> null
    CtaIcon.CircleCheck -> QalaIcons.CircleCheck
    CtaIcon.Flame -> QalaIcons.Flame
    CtaIcon.Dumbbell -> QalaIcons.Dumbbell
    CtaIcon.SportShoe -> QalaIcons.SportShoe
}
