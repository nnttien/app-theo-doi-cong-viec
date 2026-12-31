@file:OptIn(ExperimentalMaterial3Api::class)

package vn.deadline.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.deadline.app.core.Category
import vn.deadline.app.core.Fmt
import vn.deadline.app.core.Snapshot
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** Bộ icon nét tròn 24 dp, cùng nét vẽ với mockup. */
object Icons {
    private fun make(d: String, w: Float = 1.8f) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    private const val TODAY = "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7v5l3 2"
    private const val CAL = "M7 5h10a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-10a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3zM4 10h16M9 3v4M15 3v4"
    private const val PLANT = "M12 21v-9M12 12c0-4 3-6 7-6 0 4-3 6-7 6zM12 15c0-3-2.5-5-6-5 0 3 2.5 5 6 5z"
    private const val FLAG = "M6 21V4h11l-2.5 4L17 12H6"
    private const val BARS = "M6 20v-7M12 20V5M18 20v-10"
    val nav = listOf(TODAY, CAL, PLANT, FLAG, BARS).map { make(it) to make(it, 2.4f) }
    val plus = make("M12 5v14M5 12h14", 2.4f)
    val check = make("M5 12.5l4.5 4.5L19 7.5", 2.4f)
    val back = make("M15 5l-7 7 7 7")
    val next = make("M9 5l7 7-7 7")
    val close = make("M6 6l12 12M18 6L6 18")
    val play = make("M8 5.500v13l10.500-6.500z")
    val stop = make("M7 7h10v10H7z")
    val trash = make("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13")
    val gear = make("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0")
    val bell = make("M6 17V11a6 6 0 0 1 12 0v6l1.500 1.500h-15zM10 21h4")
}

@Composable
fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L + 20); now = LocalDateTime.now() } }
    return now
}

fun Snapshot.catKey(id: Long) = category(id)?.colorKey
@Composable fun Snapshot.catColors(id: Long) = colors.cat(catKey(id))
fun Snapshot.catName(id: Long) = category(id)?.name ?: "Chưa phân loại"

@Composable
fun Tx(text: String, style: TextStyle = T.body, color: Color = Color.Unspecified, modifier: Modifier = Modifier, max: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(text, modifier, color, style = style, maxLines = max, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable fun Heading(text: String, modifier: Modifier = Modifier, style: TextStyle = T.title) = Tx(text, style, colors.ink, modifier.semantics { heading() })
@Composable fun Muted(text: String, modifier: Modifier = Modifier, style: TextStyle = T.label, max: Int = Int.MAX_VALUE) = Tx(text, style, colors.muted, modifier, max)

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, danger: Boolean = false, bg: Color? = null, onClick: () -> Unit) {
    val k = colors
    val back = bg ?: if (primary) k.ink else k.surface
    Box(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) back else k.line)
        .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), Alignment.Center) {
        Tx(text, T.strong, if (!enabled) k.muted else if (danger) k.danger else if (primary) k.onInk else k.ink, align = TextAlign.Center)
    }
}

/** Nút chữ, vùng chạm vẫn đủ 48 dp. */
@Composable
fun TextBtn(text: String, modifier: Modifier = Modifier, color: Color = colors.ink, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(Shape.block).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp), Alignment.Center) { Tx(text, T.strong, color) }

@Composable
fun IconBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = colors.ink, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) { Icon(icon, label, Modifier.size(24.dp), tint) }

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, bg: Color = colors.surface, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(Shape.card).background(bg).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(16.dp, 14.dp), content = content)

@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val k = colors
    Row(modifier.fillMaxWidth().clip(Shape.block).background(k.surface).padding(4.dp)) {
        options.forEachIndexed { i, s ->
            val on = i == selected
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(9.dp)).background(if (on) k.ink else Color.Transparent)
                .selectable(on, role = Role.Tab) { onSelect(i) }.padding(2.dp, 8.dp), Alignment.Center) {
                Tx(s, T.body.copy(fontWeight = T.label.fontWeight), if (on) k.onInk else k.ink, max = 1)
            }
        }
    }
}

@Composable
fun Bar(ratio: Float, color: Color, modifier: Modifier = Modifier, track: Color = colors.background, mark: Float? = null, markColor: Color = colors.ink) {
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val w = size.width * ratio.coerceIn(0f, 1f)
        if (w > 0) drawRoundRect(color, size = Size(maxOf(w, size.height), size.height), cornerRadius = r)
        if (mark != null) drawRect(markColor, Offset((size.width * mark.coerceIn(0f, 1f) - 1.dp.toPx()).coerceIn(0f, size.width - 2.dp.toPx()), -3.dp.toPx()), Size(2.dp.toPx(), size.height + 6.dp.toPx()))
    }
}

/** Viền đứt cho phiên do app xếp. */
fun Modifier.dashed(color: Color, radius: Dp) = drawBehind {
    val w = 1.5.dp.toPx()
    drawRoundRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(radius.toPx()),
        Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
}

@Composable
fun CheckCircle(done: Boolean, label: String, tint: Color = colors.ink, onClick: () -> Unit) {
    val k = colors
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Checkbox, onClick = onClick).semantics { contentDescription = if (done) "Bỏ đánh dấu xong: $label" else "Đánh dấu xong: $label" }, Alignment.Center) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(if (done) tint else Color.Transparent).border(2.dp, tint, CircleShape), Alignment.Center) {
            if (done) Icon(Icons.check, null, Modifier.size(16.dp), if (k.dark) k.onInk else Color.White)
        }
    }
}

/** Vuốt sang phải để đánh dấu xong; luôn kèm nút tròn tương đương. */
@Composable
fun SwipeDone(onDone: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone)
    Box(modifier.offset { IntOffset(x.value.roundToInt(), 0) }.pointerInput(Unit) {
        val limit = 96.dp.toPx()
        detectHorizontalDragGestures(
            onDragEnd = { if (x.value >= limit) done(); scope.launch { x.animateTo(0f) } },
            onDragCancel = { scope.launch { x.animateTo(0f) } },
        ) { change, dx -> change.consume(); scope.launch { x.snapTo((x.value + dx).coerceIn(0f, limit * 1.3f)) } }
    }) { content() }
}

@Composable
fun Sheet(onClose: () -> Unit, footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = Shape.sheet, containerColor = colors.surface,
        contentColor = colors.ink, scrimColor = Color(0x990A0E1A),
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 14.dp).size(36.dp, 4.dp).clip(CircleShape).background(colors.line)) }) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.weight(1f, false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = if (footer == null) 24.dp else 8.dp), content = content)
            // Đáy cố định: nút Lưu luôn thấy kể cả khi bàn phím đang mở.
            footer?.let { Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), content = it) }
        }
    }
}

@Composable
fun FieldRow(label: String, value: String, danger: Boolean = false, last: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.heightIn(min = 48.dp).padding(vertical = 10.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Tx(label, T.body, colors.muted, Modifier.padding(end = 12.dp))
        Tx(value, T.strong, if (danger) colors.danger else colors.ink, Modifier.weight(1f), align = TextAlign.End)
    }
    if (!last) HorizontalDivider(color = colors.line)
}

@Composable
fun SwitchRow(label: String, on: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Switch) { onChange(!on) }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) { Tx(label, T.body, colors.ink); hint?.let { Muted(it) } }
        Switch(on, null, Modifier.padding(start = 12.dp), colors = SwitchDefaults.colors(checkedThumbColor = colors.onInk, checkedTrackColor = colors.ink,
            uncheckedThumbColor = colors.muted, uncheckedTrackColor = colors.background, uncheckedBorderColor = colors.muted))
    }
}

@Composable
fun Input(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, single: Boolean = true, keyboard: KeyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) {
    val k = colors
    BasicTextField(value, onChange, modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = T.body.copy(color = k.ink), singleLine = single, keyboardOptions = keyboard, cursorBrush = SolidColor(k.ink),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().border(1.5.dp, k.muted, RoundedCornerShape(14.dp)).padding(14.dp, 14.dp)) {
                if (value.isEmpty()) Tx(hint, T.body, k.muted)
                inner()
            }
        })
}

@Composable
fun CatTag(name: String, key: String?, onClick: (() -> Unit)? = null) {
    val c = colors.cat(key)
    Box(Modifier.heightIn(min = if (onClick != null) 48.dp else 0.dp).let { if (onClick != null) it.clip(Shape.block).clickable(role = Role.Button, onClick = onClick) else it }, Alignment.Center) {
        Tx(name, T.label.copy(fontWeight = T.strong.fontWeight), c.on, Modifier.clip(RoundedCornerShape(8.dp)).background(c.container).padding(10.dp, 6.dp))
    }
}

@Composable
fun Choices(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val k = colors
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, s ->
            val on = i == selected
            Box(Modifier.heightIn(min = 48.dp).selectable(on, role = Role.RadioButton) { onSelect(i) }, Alignment.Center) {
                Tx(s, T.label.copy(fontWeight = T.strong.fontWeight), if (on) k.onInk else k.ink,
                    Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) k.ink else k.background).padding(12.dp, 9.dp))
            }
        }
    }
}

// ---- hộp chọn ----

@Composable
fun PickList(title: String, options: List<String>, onClose: () -> Unit, onPick: (Int) -> Unit) = AlertDialog(onClose, {}, title = { Heading(title) }, text = {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        options.forEachIndexed { i, s ->
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Shape.block).clickable { onPick(i); onClose() }.padding(8.dp), Alignment.CenterStart) { Tx(s, T.body, colors.ink) }
        }
    }
}, dismissButton = { TextBtn("Đóng", onClick = onClose) })

@Composable
fun Confirm(title: String, text: String, yes: String, onClose: () -> Unit, danger: Boolean = false, onYes: () -> Unit) = AlertDialog(onClose,
    { TextBtn(yes, color = if (danger) colors.danger else colors.ink) { onYes(); onClose() } }, title = { Heading(title) }, text = { Tx(text, T.body, colors.ink) },
    dismissButton = { TextBtn("Hủy", onClick = onClose) })

@Composable
fun DateDialog(initial: LocalDate, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val st = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(onClose, {
        TextBtn("Chọn") { st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; onClose() }
    }, dismissButton = { TextBtn("Hủy", onClick = onClose) }) { DatePicker(st, title = null, showModeToggle = false) }
}

@Composable
fun TimeDialog(initial: Int, title: String, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val st = rememberTimePickerState(initial / 60 % 24, initial % 60, true)
    AlertDialog(onClose, { TextBtn("Chọn") { onPick(st.hour * 60 + st.minute); onClose() } }, title = { Heading(title) },
        text = { Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.Center) { TimePicker(st) } }, dismissButton = { TextBtn("Hủy", onClick = onClose) })
}

val durations = listOf(15, 25, 30, 45, 50, 60, 75, 90, 120, 150, 180, 240, 300, 360, 480)

@Composable
fun DurationDialog(title: String, onClose: () -> Unit, options: List<Int> = durations, onPick: (Int) -> Unit) = PickList(title, options.map(Fmt::dur), onClose) { onPick(options[it]) }

@Composable
fun CategoryDialog(cats: List<Category>, onClose: () -> Unit, onPick: (Category) -> Unit) {
    val live = cats.filter { !it.archived }
    PickList("Hạng mục", live.map { it.name }, onClose) { onPick(live[it]) }
}

val eventRemind = listOf(emptyList(), listOf(0), listOf(5), listOf(15), listOf(30), listOf(60), listOf(1440, 60))
val taskRemind = listOf(emptyList(), listOf(60), listOf(180), listOf(1440), listOf(1440, 180), listOf(4320, 1440, 180), listOf(10080, 4320, 1440, 180))

@Composable
fun RemindDialog(options: List<List<Int>>, onClose: () -> Unit, onPick: (List<Int>) -> Unit) = PickList("Nhắc", options.map(Fmt::remind), onClose) { onPick(options[it]) }

@Composable
fun Empty(title: String, hint: String, button: String? = null, onClick: () -> Unit = {}) =
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Tx(title, T.strong, colors.ink, align = TextAlign.Center)
        Tx(hint, T.body, colors.muted, Modifier.padding(top = 4.dp), align = TextAlign.Center)
        button?.let { Btn(it, Modifier.padding(top = 14.dp), onClick = onClick) }
    }
