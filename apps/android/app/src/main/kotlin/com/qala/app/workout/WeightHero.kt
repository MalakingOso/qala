package com.qala.app.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.plates.LoadedSleeve
import com.qala.data.core.PlateEntry
import com.qala.data.model.WeightUnit
import com.qala.design.GlassButton
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash

/** The plates under a weight: the answer for [weight] when there is one, else the last answer for it, so the sleeve never blanks as the weight moves. Null when plates are off or the lift has no bar. */
@Composable
internal fun rememberSleeve(show: Boolean, barbell: Boolean, weight: Double?, bar: Boolean, plates: Map<Double, PlateHint>, inventory: List<PlateEntry>): SleeveView? {
    val hint = if (show && barbell && weight != null && !bar) plates[weight] else null
    var last by remember { mutableStateOf<PlateHint?>(null) }
    LaunchedEffect(hint) { if (hint != null) last = hint }
    return if (show && barbell) (if (bar) SleeveView(null, null, inventory) else SleeveView(hint, last, inventory)) else null
}

/**
 * The open set's weight on the wash: a glass minus and plus either side of the 76 sp figure, the loaded sleeve under it and the numbers of
 * its plates under that. The sleeve has a fixed height and the numbers a fixed line, reserved even before the plate math has answered, so
 * stepping the weight moves the plates and nothing else (S46). [interactive] is off for a page that is not the open one, so a neighbour
 * seen mid-swipe cannot change the open exercise's weight.
 */
@Composable
internal fun WeightHero(weight: Double, unit: WeightUnit, onStep: (Int) -> Unit, onSet: (Double) -> Unit, interactive: Boolean, sleeve: SleeveView?, compact: Boolean = false, fixed: Boolean = false, note: String? = null, figureSp: Int? = null, sleeveDp: Float? = null) {
    val figure = figureSp ?: if (compact) 60 else 76
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // The empty bar of a warm-up has no weight to move: no steppers, and the figure cannot be typed into.
            if (fixed) Spacer(Modifier.size(48.dp)) else GlassButton({ onStep(-1) }, icon = QalaIcons.Minus, description = "Less weight", size = 48.dp, iconSize = 26.dp, enabled = interactive && weight > 0)
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weight, ${formatWeight(weight)} ${unitLabel(unit)}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                WeightFigure(
                    weight,
                    QalaType.figure.copy(fontSize = figure.sp, lineHeight = (figure - 6).sp, letterSpacing = (-0.02).em, fontFeatureSettings = "tnum, lnum", shadow = Wash.TextShadow),
                    enabled = interactive && !fixed,
                    onSet = onSet,
                )
                QalaText(unitLabel(unit), Modifier.padding(bottom = 8.dp), Wash.Small.copy(fontSize = 15.sp), Wash.Text2, maxLines = 1)
            }
            if (fixed) Spacer(Modifier.size(48.dp)) else GlassButton({ onStep(1) }, icon = QalaIcons.Plus, description = "More weight", size = 48.dp, iconSize = 26.dp, enabled = interactive)
        }
        if (sleeve != null) {
            val shown = sleeve.now ?: sleeve.last
            // A short stub of bar: the plates are the point here, not the bar they sit on.
            LoadedSleeve(shown?.perSide.orEmpty(), sleeve.inventory, Modifier.fillMaxWidth().padding(top = 2.dp), (sleeveDp ?: if (compact) CompactSleeveHeightDp else SleeveHeightDp).dp, barLength = 56.dp, floorColor = Color(0, 0, 0, 56))
            // The numbers of the plates on the sleeve: this weight's when they are known, the last ones until they are.
            QalaText(
                when {
                    note != null -> note
                    sleeve.now != null -> plateLine(weight, sleeve.now)
                    shown != null -> shown.shorthand
                    else -> ""
                },
                Modifier.fillMaxWidth().heightIn(min = 22.dp),
                Wash.Small,
                Wash.Text2,
                TextAlign.Center,
                maxLines = 1,
            )
        }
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
    val rule = if (editing) Wash.Ember else Wash.Text2.copy(alpha = 0.45f)
    val underline = Modifier.drawBehind {
        val y = size.height - 1.dp.toPx()
        drawLine(rule, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
    }
    if (!editing) {
        QalaText(
            formatWeight(weight),
            Modifier.then(underline).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Type the weight") { editing = true },
            style,
            Wash.Text,
            maxLines = 1,
        )
        return
    }
    val shown = formatWeight(weight)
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
        textStyle = style.copy(fontSize = if (text.text.length >= 5) style.fontSize * 0.85f else style.fontSize, color = Wash.Text, textAlign = TextAlign.Center),
        singleLine = true,
        cursorBrush = SolidColor(Wash.Ember),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
    )
}

/** The plates under the weight figure: the answer for this weight when there is one, else the last answer, and the inventory the colours come from. */
internal class SleeveView(val now: PlateHint?, val last: PlateHint?, val inventory: List<PlateEntry>)

/** The sleeve under the weight figure: tall enough for a full 45 lb plate to read, the same height whatever is on it. */
private const val SleeveHeightDp = 96f

/** The same, on a short page, where the weight still has to share the screen with the card. */
private const val CompactSleeveHeightDp = 48f
