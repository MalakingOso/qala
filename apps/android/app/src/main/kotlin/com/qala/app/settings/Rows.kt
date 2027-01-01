package com.qala.app.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.qala.design.KitHeader
import com.qala.design.KitRow
import com.qala.design.KitSegmented
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaToggle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* The mock's Settings classes (mockups/gym-punk/screens.css) that the shared Kit parts do not cover, also used by check-in and coach. */

/** A pushed page: the head, then `.q-full`, its cards 10 dp apart and scrolling under the head. */
@Composable
internal fun KitPage(scroll: ScrollState, title: String, small: String?, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        KitHeader(title, small, onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 30.dp + LocalBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** `.q-row` that opens something: the chevron, spoken as [description], the tap announced as [label]. */
@Composable
internal fun NavRow(title: String, sub: String, description: String, last: Boolean = false, label: String? = null, onClick: () -> Unit) {
    KitRow(
        title,
        sub,
        Modifier.semantics { contentDescription = description }.clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        last = last,
        trailing = { QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = Qala.colors.fg) },
    )
}

/** A `.q-set-row` with a `.q-switch`; the whole row is the switch. */
@Composable
internal fun SwitchRow(
    title: String,
    on: Boolean,
    onToggle: (Boolean) -> Unit,
    sub: String? = null,
    enabled: Boolean = true,
    last: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    KitRow(
        title,
        sub,
        Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(on, remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onToggle),
        last = last,
        leading = leading,
        trailing = { QalaToggle(on) },
    )
}

/** A `.q-set-row` with a `.q-seg` at its end. */
@Composable
internal fun SegRow(title: String, labels: List<String>, selected: Int?, groupLabel: String, onPick: (Int) -> Unit) {
    KitRow(title, trailing = {
        KitSegmented(labels.indices.map { it to labels[it] }, selected, onPick, Modifier.selectableGroup().semantics { contentDescription = groupLabel })
    })
}

/** `.q-row em`: the quiet value at the end of a row. */
@Composable
internal fun Em(text: String) = QalaText(text, style = KitType.mono(12f), color = Qala.colors.fgMuted)

/** `.q-meta`: a quiet mono line. */
@Composable
internal fun Meta(text: String, modifier: Modifier = Modifier) =
    QalaText(text, modifier.padding(top = 2.dp, bottom = 6.dp), KitType.mono(11.5f), Qala.colors.fgMuted)

/** `.q-scale`: equal cells in a 2 dp frame, the picked one filled, each a radio button spoken as [describe]. */
@Composable
internal fun KitScale(
    labels: List<String>,
    selected: Int?,
    onPick: (Int) -> Unit,
    groupLabel: String,
    describe: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val c = Qala.colors
    Row(modifier.fillMaxWidth().border(2.dp, c.fg).padding(2.dp).selectableGroup().semantics { contentDescription = groupLabel }) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .drawBehind { if (i > 0) drawRect(c.fg.copy(alpha = 0.3f), Offset.Zero, Size(1.dp.toPx(), size.height)) }
                    .background(if (on) c.fg else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(i) }
                    .semantics { contentDescription = describe(i) }
                    .heightIn(min = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                QalaText(label, style = KitType.mono(12f, FontWeight.Medium), color = if (on) c.bg else c.fg, maxLines = 1)
            }
        }
    }
}

/** `.q-search`: an outlined one-line field. [label] is what TalkBack calls it; the keyboard's Done calls [onDone]. */
@Composable
internal fun KitField(value: String, onValueChange: (String) -> Unit, placeholder: String, label: String, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val c = Qala.colors
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val style = KitType.ui(14f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView)
            // The keyboard slides in after focus lands and shrinks the scroll area; once it has, show the whole field.
            .onFocusChanged { if (it.isFocused) scope.launch { delay(350); bringIntoView.bringIntoView() } }
            .border(2.dp, c.fg, RoundedCornerShape(22.dp))
            .semantics { contentDescription = label }
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        textStyle = style.copy(color = c.fg),
        singleLine = true,
        cursorBrush = SolidColor(c.fg),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) QalaText(placeholder, style = style, color = c.fgMuted, maxLines = 1)
                inner()
            }
        },
    )
}
