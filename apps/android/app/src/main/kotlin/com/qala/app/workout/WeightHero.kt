package com.qala.app.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.exercise.dumbbellsOf
import com.qala.app.exercise.rackShare
import com.qala.app.formatWeight
import com.qala.app.plates.LoadedSleeve
import com.qala.app.plates.PlateHint
import com.qala.app.plates.plateLoadsNote
import com.qala.app.unitName
import com.qala.data.core.PlateEntry
import com.qala.data.model.BarKind
import com.qala.data.model.BarLoad
import com.qala.data.model.WeightUnit
import com.qala.design.CircleButton
import com.qala.design.GearImage
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaGear
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.Wash

/** The plates under a weight: the answer for [weight] when there is one, else the last answer for it, so the sleeve never blanks as the weight moves. Null when plates are off or the lift has no bar. [empty] is a warm-up on the bar alone. */
@Composable
internal fun rememberSleeve(show: Boolean, bar: BarKind?, weight: Double?, empty: Boolean, plates: Map<BarLoad, PlateHint>, inventory: List<PlateEntry>): SleeveView? {
    val hint = if (show && bar != null && weight != null && !empty) plates[BarLoad(bar, weight)] else null
    var last by remember { mutableStateOf<PlateHint?>(null) }
    LaunchedEffect(hint) { if (hint != null) last = hint }
    if (!show || bar == null) return null
    return if (empty) SleeveView(bar, null, null, inventory) else SleeveView(bar, hint, last, inventory)
}

/**
 * The open set's weight on the wash: a glass minus and plus either side of the 76 sp figure, the loaded sleeve under it and the numbers of
 * its plates under that. The sleeve has a fixed height and the numbers a fixed line, reserved even before the plate math has answered, so
 * stepping the weight moves the plates and nothing else (S46). [interactive] is off for a page that is not the open one, so a neighbour
 * seen mid-swipe cannot change the open exercise's weight. With no [sleeve] the picture of what the lift is done with ([gear]) stands in its place.
 */
@Composable
internal fun WeightHero(weight: Double, unit: WeightUnit, onStep: (Int) -> Unit, onSet: (Double) -> Unit, interactive: Boolean, sleeve: SleeveView?, gear: QalaGear? = null, compact: Boolean = false, fixed: Boolean = false, note: String? = null, figureSp: Int? = null, sleeveDp: Float? = null) {
    val figure = figureSp ?: if (compact) 60 else 80
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // The empty bar of a warm-up has no weight to move: no steppers, and the figure cannot be typed into.
            if (fixed) Spacer(Modifier.size(46.dp)) else CircleButton(QalaIcons.Minus, "Less weight", { onStep(-1) }, size = 46.dp, enabled = interactive && weight > 0)
            // A long weight (227.5) is set smaller, so it and its unit always fit; its line keeps the full height, so nothing under it moves.
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                val measurer = rememberTextMeasurer()
                val style = KitType.title(figure, 0.95f).copy(fontFeatureSettings = "tnum, lnum")
                val unitStyle = KitType.mono(14f, FontWeight.Medium)
                val full = measurer.measure(formatWeight(weight), style, maxLines = 1).size.width
                val room = constraints.maxWidth - measurer.measure(unitName(unit), unitStyle, maxLines = 1).size.width - with(LocalDensity.current) { 8.dp.toPx() }
                Row(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = "Weight, ${formatWeight(weight)} ${unitName(unit)}" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    WeightFigure(weight, style.copy(fontSize = style.fontSize * (room / full).coerceAtMost(1f)), enabled = interactive && !fixed, onSet = onSet)
                    QalaText(unitName(unit), Modifier.padding(bottom = 8.dp), unitStyle, Qala.colors.fgMuted, maxLines = 1)
                }
            }
            if (fixed) Spacer(Modifier.size(46.dp)) else CircleButton(QalaIcons.Plus, "More weight", { onStep(1) }, size = 46.dp, enabled = interactive)
        }
        val drawn = (sleeveDp ?: if (compact) CompactSleeveHeightDp else SleeveHeightDp).dp
        if (sleeve == null && gear != null) {
            GearAtWeight(gear, weight, unit, drawn + 30.dp, Modifier.padding(top = 6.dp))
        }
        if (sleeve != null) {
            val shown = sleeve.now ?: sleeve.last
            LoadedSleeve(shown?.perSide.orEmpty(), sleeve.inventory, Modifier.fillMaxWidth(), drawn, sleeve.bar, floorColor = Color(0, 0, 0, 56))
            // The numbers of the plates on the sleeve: this weight's when they are known, the last ones until they are.
            QalaText(
                when {
                    note != null -> note
                    sleeve.now != null -> perSideLine(sleeve.now.perSide) + (plateLoadsNote(weight, sleeve.now.total)?.let { " · $it" } ?: "")
                    shown != null -> perSideLine(shown.perSide)
                    else -> ""
                },
                Modifier.fillMaxWidth().heightIn(min = 17.dp),
                KitType.mono(11.5f, FontWeight.Medium, 1.5f),
                Qala.colors.fgMuted,
                TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/** The picture of what a lift is done with, in a space [height] tall whatever the weight: dumbbells grow with it, standing on one floor. */
@Composable
internal fun GearAtWeight(gear: QalaGear, weight: Double?, unit: WeightUnit, height: Dp, modifier: Modifier = Modifier) {
    val pair = if (gear == QalaGear.Dumbbells && weight != null) dumbbellsOf(weight, unit) else null
    Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
        GearImage(pair ?: gear, width = 230.dp, height = height * (pair?.rackShare ?: 1f))
    }
}

/**
 * The weight figure, which is also the box to type it into: a tap turns it into a text field with the number selected, so typing replaces it,
 * and Done (or a tap elsewhere) keeps what was typed. Anything that is not a number leaves the weight as it was. A faint rule under the
 * figure says it can be tapped, and turns ember while it is being typed in. The minus and plus beside it stay for a nudge.
 */
@Composable
private fun RowScope.WeightFigure(weight: Double, style: TextStyle, enabled: Boolean, onSet: (Double) -> Unit) {
    var editing by remember(enabled) { mutableStateOf(false) }          // a page that stops being the open one stops being typed in
    val underline = Modifier.drawBehind {
        val y = size.height - 1.5.dp.toPx()
        drawLine(Kit.Red, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx())
    }
    if (!editing) {
        QalaText(
            formatWeight(weight),
            Modifier.then(underline).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Type the weight") { editing = true },
            style,
            Qala.colors.fg,
            maxLines = 1,
        )
        return
    }
    val shown = formatWeight(weight)
    val ink = Qala.colors.fg
    var text by remember { mutableStateOf(TextFieldValue(shown, TextRange(0, shown.length))) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun commit() {
        editing = false
        text.text.replace(',', '.').toDoubleOrNull()?.let(onSet)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = text,
        onValueChange = { v -> if (v.text.length <= 6 && v.text.all { it.isDigit() || it == '.' || it == ',' }) text = v },
        modifier = Modifier
            .weight(1f)          // the room between the minus and the unit, so a typed "227.5" is never cut off at the left
            .then(underline)
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) focused = true
                else if (focused && editing) commit()
            }
            .semantics { contentDescription = "Weight, type a number" },
        textStyle = style.copy(fontSize = if (text.text.length >= 5) style.fontSize * 0.85f else style.fontSize, color = ink, textAlign = TextAlign.Center),
        singleLine = true,
        cursorBrush = SolidColor(Wash.Ember),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
    )
}

/** "per side 45 · 45 · 10", or that there is nothing on the bar. */
internal fun perSideLine(perSide: List<Double>): String = if (perSide.isEmpty()) "bar only" else "per side " + perSide.joinToString(" · ") { formatWeight(it) }

/** The plates under the weight figure: the answer for this weight when there is one, else the last answer, and the inventory the colours come from. */
internal class SleeveView(val bar: BarKind, val now: PlateHint?, val last: PlateHint?, val inventory: List<PlateEntry>)

/** The sleeve under the weight figure: tall enough for a full 45 lb plate to read, the same height whatever is on it. */
private const val SleeveHeightDp = 96f

/** The same, on a short page, where the weight still has to share the screen with the card. */
private const val CompactSleeveHeightDp = 48f
