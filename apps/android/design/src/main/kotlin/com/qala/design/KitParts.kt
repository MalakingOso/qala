package com.qala.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Real Kit's parts, one for one with the mock's classes (mockups/gym-punk/screens.css, the k-kit skin). A CSS px is a dp. The class
 * each part copies is named on it, so a difference from the mock is a difference from a line of that file.
 */

/** The mock's three faces: `--title`/`--num` (Qala Test bold), `--read` (DM Mono) and `--ui` (Recursive). */
object KitType {
    fun title(size: Int, line: Float = 1.05f): TextStyle = QalaType.figure.copy(fontSize = size.sp, lineHeight = (size * line).sp)

    fun mono(size: Float, weight: FontWeight = FontWeight.Normal, line: Float = 1.4f): TextStyle =
        QalaType.log.copy(fontSize = size.sp, lineHeight = (size * line).sp, fontWeight = weight)

    fun ui(size: Float, weight: FontWeight = FontWeight.Normal, italic: Boolean = false, line: Float = 1.35f): TextStyle =
        QalaType.body.copy(fontSize = size.sp, lineHeight = (size * line).sp, fontWeight = weight, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)
}

/** The mock's `--rule`: dark brown on the paper, cream on a card. */
val QalaPalette.rule: Color get() = if (fg == Kit.Cream) Kit.Cream else Color(0xFF3D342C)

/** The letterpress under a heading: light below it on paper, dark above it on a card. */
@Composable
@ReadOnlyComposable
fun TextStyle.pressed(): TextStyle = copy(
    shadow = if (Qala.colors.fg == Kit.Cream) Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, -2f)) else Shadow(Color.White.copy(alpha = 0.35f), Offset(0f, 2f)),
)

/** `.q-sq`: a ringed round button, 42 dp on a head and 36 dp in a tool row. [filled] is the one that is on. */
@Composable
fun CircleButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val c = Qala.colors
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(if (filled) c.fg else Color.Transparent)
            .border(2.dp, c.rule, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        QalaIcon(icon, null, size = 22.dp, tint = if (filled) c.bg else c.fg)
    }
}

/**
 * `.q-head`: the head of a pushed screen or a session. A ringed Back, a mono line over a 24 sp capital title, ringed buttons at the
 * end and a 3 dp rule under it all. It clears the status bar itself.
 */
@Composable
fun KitHeader(
    title: String,
    small: String? = null,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    dot: Boolean = false,
    /** The dot when what it stands for is at rest: a paused run. */
    quietDot: Boolean = false,
    /** How many lines the title may take; the bar grows to hold them. */
    titleLines: Int = 1,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Qala.colors
    val rule = c.rule
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = 60.dp)
            .drawBehind { drawRect(rule, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) }
            .padding(start = 12.dp, end = 12.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) CircleButton(QalaIcons.ChevronLeft, "Back", onBack)
        Column(Modifier.weight(1f).padding(vertical = if (titleLines > 1) 6.dp else 0.dp)) {
            if (small != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dot || quietDot) Box(Modifier.padding(end = 6.dp).size(8.dp).background(if (quietDot) c.fgMuted else Kit.Red, CircleShape))
                    QalaText(small, style = KitType.mono(11f, line = 1.3f), color = c.fgMuted, maxLines = 1)
                }
            }
            CapsText(title, style = KitType.title(24).pressed(), color = c.fg, maxLines = titleLines, isHeading = true)
        }
        actions()
    }
}

/** `.q-phead`: a tab screen's head, a small mono line in capitals over a 56 sp title, with a pill at the end. Clears the status bar itself. */
@Composable
fun KitTitle(title: String, eyebrow: String? = null, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    val c = Qala.colors
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) QalaText(eyebrow.uppercase(), style = KitType.mono(10.5f), color = c.fgMuted)
            CapsText(title, style = KitType.title(56, 0.95f).pressed(), color = c.fg, maxLines = 1, isHeading = true)
        }
        trailing()
    }
}

/**
 * `.q-box`: a dark card. With a [title] it has the header of the mock: 12 sp capitals, [trailing] (a figure or a link) at the end and a
 * 2 dp cream rule under both. Cards are 10 dp apart: space them in the column that holds them.
 */
@Composable
fun KitBox(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OnCard {
        Column(modifier.fillMaxWidth().kitCard().padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (title != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .drawBehind { drawRect(Kit.Cream, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CapsText(title, Modifier.weight(1f), KitType.title(12, 1.35f), Kit.Cream, isHeading = true)
                    trailing?.invoke(this)
                }
            }
            content()
        }
    }
}

/** `.q-box header b`: the big figure at the end of a card's header. */
@Composable
fun KitFigure(text: String, modifier: Modifier = Modifier, size: Int = 26) =
    QalaText(text, modifier, KitType.title(size, 1f), Qala.colors.fg, maxLines = 1)

/**
 * A small outlined pill, for the lesser things a screen offers. [go] ends it in an arrow, for the ones that open another screen;
 * [dark] fills it and makes it taller, for giving something up.
 */
@Composable
fun KitLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Color.Unspecified, go: Boolean = false, dark: Boolean = false) {
    val ink = if (dark) Kit.Cream else if (color == Color.Unspecified) Qala.colors.fg else color
    val shape = RoundedCornerShape(Kit.PillRadius)
    Row(
        modifier
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (dark) Modifier.background(Kit.Card).heightIn(min = 46.dp) else Modifier.border(1.5.dp, ink, shape).heightIn(min = 30.dp))
            .padding(horizontal = if (dark) 18.dp else 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaText(text, style = KitType.title(if (dark) 14 else 12, 1.3f), color = ink, maxLines = 2)
        if (go) QalaIcon(QalaIcons.ChevronRight, null, size = 14.dp, tint = ink)
    }
}

/** A small two-way switch: the [first] view or the [other] one. It is one button, so a tap anywhere on it flips. */
@Composable
fun KitSwitch(first: String, other: String, second: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, color: Color = Qala.colors.fg) {
    val behind = Qala.colors.bg
    Row(modifier.clickable(role = Role.Button, onClick = onToggle).border(2.dp, color)) {
        listOf(first to !second, other to second).forEach { (label, on) ->
            QalaText(
                label,
                Modifier.background(if (on) color else Color.Transparent).padding(horizontal = 9.dp, vertical = 5.dp),
                KitType.title(11, 1.3f),
                if (on) behind else color,
                maxLines = 1,
            )
        }
    }
}

/**
 * `.q-row`: a list row. A 14 sp title over a mono [sub], an optional [leading] picture, [trailing] at the end (a chevron when the row
 * can be tapped and nothing else is given) and a hairline under every row but the [last].
 */
@Composable
fun KitRow(
    title: String,
    sub: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    last: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Qala.colors
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind { if (!last) drawRect(c.fg.copy(alpha = 0.16f), Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {} else Modifier)
            .heightIn(min = 56.dp)
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            QalaText(title, style = KitType.ui(14f, FontWeight.SemiBold, line = 1.3f), color = c.fg)
            if (sub != null) QalaText(sub, style = KitType.mono(11.5f), color = c.fgMuted)
        }
        if (trailing != null) trailing() else if (onClick != null) QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fg)
    }
}

/** `.q-seg`: a small segmented pill at the end of a row (lb | kg). */
@Composable
fun <T> KitSegmented(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Qala.colors
    val shape = RoundedCornerShape(18.dp)
    Row(modifier.clip(shape).border(2.dp, c.fg, shape).padding(2.dp)) {
        options.forEachIndexed { i, (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .drawBehind { if (i > 0) drawRect(c.fg.copy(alpha = 0.3f), Offset.Zero, Size(1.dp.toPx(), size.height)) }
                    .background(if (on) c.fg else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(value) }
                    .heightIn(min = 34.dp)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                QalaText(label, style = KitType.title(12, 1.3f), color = if (on) c.bg else c.fg, maxLines = 1)
            }
        }
    }
}

/** `.q-chips` (no [gap]) and `.q-eq` (6 dp): square-cornered choices sharing the width, the chosen one filled. */
@Composable
fun <T> KitChips(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier, gap: Dp = 0.dp) {
    val c = Qala.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (gap == 0.dp) (-2).dp else gap)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .background(if (on) c.fg else Color.Transparent)
                    .border(2.dp, c.rule)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(value) }
                    .heightIn(min = 38.dp)
                    .padding(horizontal = 4.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                QalaText(label, style = KitType.title(13, 1.2f), color = if (on) c.bg else c.fg, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

/** `.q-grid2/3/4` and `.q-week`: rounded outlined chips in [columns] equal columns, filled when [isOn]. */
@Composable
fun <T> KitGrid(
    options: List<Pair<T, String>>,
    columns: Int,
    isOn: (T) -> Boolean,
    onTap: (T) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 6.dp,
    role: Role = Role.RadioButton,
) {
    val c = Qala.colors
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        options.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { (value, label) ->
                    val on = isOn(value)
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(if (on) c.fg else Color.Transparent)
                            .border(2.dp, if (on) c.fg else c.fg.copy(alpha = 0.32f), shape)
                            .selectable(selected = on, role = role) { onTap(value) }
                            .heightIn(min = 38.dp)
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        QalaText(label, style = KitType.title(12, 1.3f), color = if (on) c.bg else c.fg, textAlign = TextAlign.Center)
                    }
                }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** `.q-mini-step`: a ringed minus, the value in mono and a ringed plus. [big] is the 40 sp one that stands alone. */
@Composable
fun KitMiniStepper(
    value: String,
    onLess: () -> Unit,
    onMore: () -> Unit,
    lessLabel: String,
    moreLabel: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    canLess: Boolean = true,
    canMore: Boolean = true,
) {
    val c = Qala.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(QalaIcons.Minus, lessLabel, onLess, size = 36.dp, enabled = canLess)
        QalaText(
            value,
            Modifier.widthIn(min = if (big) 150.dp else 62.dp),
            if (big) KitType.title(40, 1.1f) else KitType.mono(13f, FontWeight.Medium),
            c.fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        CircleButton(QalaIcons.Plus, moreLabel, onMore, size = 36.dp, enabled = canMore)
    }
}

/** A thin cream rule inside a card, the mock's `border-top: 2px solid` separators. */
@Composable
fun KitRule(modifier: Modifier = Modifier, alpha: Float = 0.16f) =
    Box(modifier.fillMaxWidth().height(2.dp).background(Qala.colors.fg.copy(alpha = alpha)))

/** A pushed page: `.q-head` over `.q-full`, its cards 10 dp apart and scrolling under the head. */
@Composable
fun KitPage(title: String, small: String?, scroll: ScrollState, onBack: () -> Unit, titleLines: Int = 1, content: @Composable ColumnScope.() -> Unit) {
    val clear = LocalBarClearance.current
    Column(Modifier.fillMaxSize()) {
        KitHeader(title, small, onBack = onBack, titleLines = titleLines)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = clear + 30.dp)
                .then(if (clear == 0.dp) Modifier.navigationBarsPadding() else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** `.q-search`: an outlined one-line field. [label] is what TalkBack calls it; the keyboard's Done calls [onDone]. */
@Composable
fun KitField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: () -> Unit,
) {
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
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) QalaText(placeholder, style = style, color = c.fgMuted, maxLines = 1)
                inner()
            }
        },
    )
}

/** `.ledger` row: a name at one end and its figure in mono at the other. */
@Composable
fun KitLedgerRow(label: String, value: AnnotatedString, color: Color = Qala.colors.fg, weight: FontWeight = FontWeight.Normal) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        QalaText(label, Modifier.weight(1f), KitType.ui(13f, weight), color)
        QalaText(value, style = KitType.mono(13f, FontWeight.Medium), color = color, maxLines = 1)
    }
}

@Composable
fun KitLedgerRow(label: String, value: String, color: Color = Qala.colors.fg, weight: FontWeight = FontWeight.Normal) =
    KitLedgerRow(label, AnnotatedString(value), color, weight)
