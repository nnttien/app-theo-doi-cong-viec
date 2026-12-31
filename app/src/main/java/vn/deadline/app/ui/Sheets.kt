package vn.deadline.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import vn.deadline.app.core.*
import vn.deadline.app.data.Defaults
import vn.deadline.app.data.Scope
import vn.deadline.app.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun Sheets(vm: AppVm, s: Snapshot, st: Settings) {
    when (val k = vm.sheet) {
        null -> {}
        is SheetKind.QuickAdd -> QuickAddSheet(vm, s, k.text)
        is SheetKind.EventEdit -> key(k) { EventSheet(vm, s, k) }
        is SheetKind.TaskEdit -> key(k) { TaskSheet(vm, s, k.task) }
        is SheetKind.ProjectEdit -> key(k) { ProjectSheet(vm, s, k.project) }
        is SheetKind.SessionEdit -> SessionSheet(vm, s, k.id)
        SheetKind.Plan -> PlanSheet(vm, s, st)
        is SheetKind.FocusSetup -> FocusSetupSheet(vm, s, st, k)
        SheetKind.Sounds -> SoundsSheet(vm, s, st)
    }
}

// ---- thêm việc bằng một câu ----

private enum class Ask { DATE, UNTIL, TIME, LENGTH, REPEAT, REMIND, CATEGORY, ESTIMATE }

private fun missing(d: Draft): Set<Field> = buildSet {
    if (d.title.isBlank()) add(Field.TITLE)
    if (d.dates.isEmpty()) add(Field.DATE)
    if (!d.isTask && d.startMin == null && !d.allDay) add(Field.TIME)
}

private fun dateText(d: Draft): String {
    val a = d.dates.firstOrNull() ?: return "Chưa có"
    return when {
        d.dates.size > 1 -> d.dates.joinToString(", ") { Fmt.dayDm(it) } + "/${d.dates.last().year}"
        d.freq != Freq.NONE && d.until != null -> "${Fmt.dayDm(a)} đến ${Fmt.dayDm(d.until)}/${d.until.year}"
        d.freq != Freq.NONE -> "Từ ${Fmt.dayDm(a)}/${a.year}"
        else -> Fmt.full(a)
    }.replaceFirstChar { it.uppercaseChar() }
}

@Composable
private fun QuickAddSheet(vm: AppVm, s: Snapshot, initial: String) {
    val k = colors
    var text by remember { mutableStateOf(initial) }
    var parsed by remember { mutableStateOf<ParseResult?>(null) }
    var parsedText by remember { mutableStateOf("") }
    var edited by remember { mutableStateOf<Draft?>(null) }
    var cat by remember { mutableStateOf<Category?>(null) }
    var remind by remember { mutableStateOf<List<Int>?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
    LaunchedEffect(text) {
        if (text == parsedText && parsed != null) return@LaunchedEffect
        delay(150)
        parsed = if (text.isBlank()) null else SentenceParser.parse(text, LocalDateTime.now())
        parsedText = text
        edited = null
    }
    val d = edited ?: parsed?.draft
    val category = cat ?: d?.let { Classifier.pick(it.title, s.categories, s.memory) }
    val catC = k.cat(category?.colorKey)
    val offsets = remind ?: if (d?.isTask == true) Defaults.deadlineOffsets else listOf(15)

    val need = if (d == null) emptySet() else if (edited == null) (parsed as? ParseResult.NeedsInput)?.missing.orEmpty() else missing(d)
    val count = d?.count
    val footer: (@Composable ColumnScope.() -> Unit)? = if (d == null) null else { {
        val label = when { d.isTask -> if (d.dates.size > 1) "Lưu ${d.dates.size} deadline" else "Lưu deadline"; count == null -> "Lưu lịch lặp"; count > 1 -> "Lưu $count buổi"; else -> "Lưu" }
        Btn(label, Modifier.fillMaxWidth().padding(top = 14.dp).testTag("luu"), enabled = need.isEmpty() && category != null && parsedText == text) {
            val c = category ?: return@Btn
            vm.run {
                failed = false
                val saved = try { vm.repo.saveDraft(d, c.id, offsets, text, cat != null) } catch (e: Exception) { failed = true; throw e }
                vm.sheet = null
                vm.notice = Notice(label.replaceFirst("Lưu", "Đã lưu").trim(), "Hoàn tác") { vm.repo.undo(saved) }
            }
        }
    } }

    Sheet({ vm.sheet = null }, footer) {
        val spans = parsed?.spans.orEmpty().takeIf { parsedText == text }.orEmpty()
        val paint = VisualTransformation { src ->
            TransformedText(buildAnnotatedString {
                append(src.text)
                for (x in spans) if (x.end <= src.text.length) {
                    val c = when (x.kind) { SpanKind.TITLE -> catC; SpanKind.TIME -> k.cat("school"); SpanKind.DATE -> k.cat("project") }
                    addStyle(SpanStyle(c.on, background = c.container), x.start, x.end)
                }
            }, OffsetMapping.Identity)
        }
        BasicTextField(text, { text = it.take(500).replace('\n', ' ') }, Modifier.fillMaxWidth().focusRequester(focus).testTag("cau").semantics { contentDescription = "Gõ một câu" },
            textStyle = T.body.copy(color = k.ink, fontWeight = T.label.fontWeight, lineHeight = 24.sp), cursorBrush = SolidColor(k.ink), visualTransformation = paint,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().border(1.5.dp, k.ink, RoundedCornerShape(14.dp)).padding(14.dp, 12.dp)) {
                    if (text.isEmpty()) Tx("Ví dụ: học tiếng Anh từ 21h-22h, từ ngày 6/1 -> 9/1", T.body, k.muted)
                    inner()
                }
            })
        if (d == null) {
            Muted("Hoặc điền từng mục:", Modifier.padding(top = 14.dp), T.body)
            Choices(listOf("Việc nhỏ hôm nay", "Việc trong tuần", "Deadline"), -1) {
                vm.sheet = SheetKind.TaskEdit(vm.newTask(listOf(Track.DAY, Track.WEEK, Track.DEADLINE)[it], today))
            }
            return@Sheet
        }
        val name = d.title.ifBlank { "Chưa có tên" }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(if (!d.isTask && count != null && count > 1) "$count buổi ${name.replaceFirstChar { it.lowercaseChar() }}" else name, Modifier.weight(1f).padding(end = 8.dp))
            category?.let { CatTag(it.name, it.colorKey) { ask = Ask.CATEGORY } }
        }
        if (need.isNotEmpty()) {
            val q = (parsed as? ParseResult.NeedsInput)?.question?.takeIf { edited == null } ?: when (need.first()) {
                Field.TITLE -> "Việc này tên là gì?"; Field.DATE -> "Bạn muốn làm việc này ngày nào?"; Field.TIME -> "Bạn muốn bắt đầu lúc mấy giờ?"
            }
            Tx(q, T.strong, k.danger, Modifier.padding(top = 6.dp))
            if (need.first() == Field.DATE) Choices(listOf("Hôm nay", "Ngày mai", "Chọn ngày"), -1) { if (it == 2) ask = Ask.DATE else edited = withDate(d, today.plusDays(it.toLong())) }
            if (need.first() == Field.TIME) {
                val slots = remember(d, s) { freeStarts(s, d, now) }
                Choices(slots.map { Fmt.range(it, d.durationMin) } + "Chọn giờ", -1) { if (it == slots.size) ask = Ask.TIME else edited = d.copy(startMin = slots[it]) }
            }
        }
        val time = when { d.track == Track.WEEK && d.isTask -> "Trong tuần"; d.allDay -> "Cả ngày"; d.startMin == null -> "Chưa có"; d.isTask -> Fmt.time(d.startMin); else -> Fmt.range(d.startMin, d.durationMin) }
        FieldRow(if (d.isTask) "Giờ hạn" else "Giờ", time) { ask = Ask.TIME }
        if (!d.isTask && !d.allDay) FieldRow("Thời lượng", Fmt.dur(d.durationMin)) { ask = Ask.LENGTH }
        FieldRow(if (d.isTask) "Hạn" else "Ngày", dateText(d)) { ask = Ask.DATE }
        if (d.isTask) FieldRow("Cần làm", d.estimateMin?.let(Fmt::dur) ?: "Chưa ước lượng") { ask = Ask.ESTIMATE }
        else FieldRow("Lặp", Fmt.repeat(d.freq, d.byDays)) { ask = Ask.REPEAT }
        val silent = d.allDay || d.kind == EventKind.ROUTINE || (d.isTask && d.track == Track.WEEK)
        FieldRow("Nhắc", if (silent) "Không nhắc" else Fmt.remind(offsets)) { if (!silent) ask = Ask.REMIND }
        if (!d.isTask) {
            val hit = remember(d, s) { conflicts(s, d) }
            FieldRow("Trùng lịch", hit.firstOrNull()?.let { "${it.title}, ${Fmt.dm(it.date)}" + if (hit.size > 1) " và ${hit.size - 1} việc khác" else "" } ?: "Không có", hit.isNotEmpty(), true)
        }
        if (edited == null) (parsed as? ParseResult.Ready)?.warnings?.forEach { Muted(it.text, Modifier.padding(top = 4.dp)) }
        if (!notificationsOn() && !silent) Tx("Thông báo đang tắt: việc sẽ được lưu nhưng không được nhắc.", T.label, k.danger, Modifier.padding(top = 6.dp))
        if (failed) Tx("Chưa lưu được. Thử lại", T.strong, k.danger, Modifier.padding(top = 6.dp))
    }
    if (d != null) when (ask) {
        Ask.DATE -> DateDialog(d.dates.firstOrNull() ?: today, { ask = null }) { edited = withDate(d, it) }
        Ask.UNTIL -> DateDialog(d.until ?: (d.dates.firstOrNull() ?: today).plusMonths(1), { ask = null }) { edited = d.copy(until = maxOf(it, d.dates.firstOrNull() ?: it)) }
        Ask.TIME -> TimeDialog(d.startMin ?: 480, if (d.isTask) "Giờ hạn" else "Bắt đầu lúc", { ask = null }) {
            edited = d.copy(startMin = it, allDay = false, durationMin = if (d.allDay) 60 else d.durationMin, track = Track.DEADLINE)
        }
        Ask.LENGTH -> DurationDialog("Thời lượng", { ask = null }) { edited = d.copy(durationMin = it) }
        Ask.ESTIMATE -> DurationDialog("Cần làm bao lâu?", { ask = null }) { edited = d.copy(estimateMin = it) }
        Ask.CATEGORY -> CategoryDialog(s.categories, { ask = null }) { cat = it }
        Ask.REMIND -> RemindDialog(if (d.isTask) taskRemind else eventRemind, { ask = null }) { remind = it }
        Ask.REPEAT -> {
            val opts = listOf("Không lặp", "Mỗi ngày", "Hằng tuần") + if (d.freq != Freq.NONE) listOf("Chọn ngày kết thúc", "Không kết thúc") else emptyList()
            PickList("Lặp", opts, { if (ask == Ask.REPEAT) ask = null }) {
                val a = d.dates.firstOrNull() ?: today
                when (it) {
                    0 -> edited = d.copy(freq = Freq.NONE, byDays = 0, until = null)
                    1 -> edited = d.copy(dates = listOf(a), freq = Freq.DAILY, byDays = 0)
                    2 -> edited = d.copy(dates = listOf(a), freq = Freq.WEEKLY, byDays = if (d.byDays != 0) d.byDays else dayBit(a.dayOfWeek))
                    3 -> ask = Ask.UNTIL
                    4 -> edited = d.copy(until = null)
                }
            }
        }
        null -> {}
    }
}

private fun withDate(d: Draft, day: LocalDate) = d.copy(
    dates = listOf(day), until = d.until?.let { maxOf(it, day) },
    byDays = if (d.freq == Freq.WEEKLY && Integer.bitCount(d.byDays) == 1) dayBit(day.dayOfWeek) else d.byDays,
    allDay = d.allDay || (!d.isTask && d.startMin == null && d.durationMin == 1440),
)

private fun conflicts(s: Snapshot, d: Draft): List<AgendaItem> {
    val st = d.startMin ?: return emptyList()
    if (d.allDay || d.dates.isEmpty()) return emptyList()
    val probe = d.dates.map { Event(title = "", categoryId = 0, startDate = it, startMin = st, durationMin = d.durationMin, freq = d.freq, byDays = d.byDays, untilDate = d.until) }
    val from = d.dates.min()
    val to = if (d.freq == Freq.NONE) d.dates.max() else minOf(d.until ?: from.plusDays(60), from.plusDays(60))
    val items = Agenda.items(s, from, to.plusDays(1))
    return probe.flatMap { OccurrenceExpander.expand(it, emptyList(), from, to) }
        .flatMap { o -> absMin(o.date, st).let { a -> Agenda.conflicts(items, a, a + d.durationMin) } }.distinctBy { it.key }
}

/** Ba khung trống gợi ý, không tự chọn thay người dùng. */
private fun freeStarts(s: Snapshot, d: Draft, now: LocalDateTime): List<Int> {
    val day = d.dates.firstOrNull() ?: now.toLocalDate()
    val base = absMin(day, 0)
    val busy = Agenda.items(s, day, day).filter { !it.allDay }.map { Iv(it.start, it.end) }
    val from = maxOf(base + 6 * 60, if (day == now.toLocalDate() && d.freq == Freq.NONE) absMin(day, now.minuteOfDay) else 0)
    val all = FreeSlotFinder.free(from, base + 23 * 60, busy, d.durationMin).flatMap { v -> generateSequence((v.start + 29) / 30 * 30) { it + 30 }.takeWhile { it + d.durationMin <= v.end }.toList() }.map { (it - base).toInt() }
    return listOf(7 * 60, 14 * 60, 20 * 60).mapNotNull { w -> all.minByOrNull { kotlin.math.abs(it - w) } }.distinct().sorted()
}

// ---- sửa event ----

@Composable
private fun EventSheet(vm: AppVm, s: Snapshot, x: SheetKind.EventEdit) {
    val shown = x.event
    val old = s.events.find { it.id == shown.id }
    var e by remember { mutableStateOf(shown) }
    var picked by remember { mutableStateOf(old != null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var scope by remember { mutableStateOf<((Scope) -> Unit)?>(null) }
    val close = { vm.sheet = null }
    val cat = if (picked) e.categoryId else Classifier.pick(e.title, s.categories, s.memory)?.id ?: e.categoryId
    val done = old != null && s.states.any { it.eventId == old.id && it.date == x.date && it.state == OccState.DONE }
    Sheet(close, {
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            if (old != null) Btn("Xóa", Modifier.width(104.dp), primary = false, danger = true, bg = colors.background) {
                val del = { sc: Scope ->
                    val ex = s.exceptions.filter { it.eventId == old.id }
                    vm.run(if (sc == Scope.THIS) "Đã xóa một buổi" else "Đã xóa ${old.title}") { vm.repo.deleteEvent(old, x.date, sc) }
                    if (old.freq == Freq.NONE && ex.isEmpty()) vm.notice = Notice("Đã xóa ${old.title}", "Hoàn tác") { vm.repo.addEvent(old) }
                    close()
                }
                if (old.freq == Freq.NONE) del(Scope.ALL) else scope = del
            }
            Btn("Lưu", Modifier.weight(1f), enabled = e.title.isNotBlank()) {
                val v = e.copy(title = e.title.trim(), categoryId = cat)
                if (old == null) { vm.run("Đã lưu ${v.title}") { vm.repo.addEvent(v) }; close() }
                else {
                    val save = { sc: Scope ->
                        // Chỉ đổi giờ, ngày của cả chuỗi khi người dùng thật sự sửa phần đó.
                        val z = if (sc == Scope.THIS || old.freq == Freq.NONE) v else v.copy(
                            startDate = if (v.startDate == shown.startDate) x.date else v.startDate,
                            startMin = if (v.startMin == shown.startMin && !v.allDay) old.startMin else v.startMin,
                            durationMin = if (v.durationMin == shown.durationMin) old.durationMin else v.durationMin)
                        vm.run("Đã lưu ${v.title}") { vm.repo.updateEvent(old, x.date, z, sc) }
                        close()
                    }
                    if (old.freq == Freq.NONE) save(Scope.ALL) else scope = save
                }
            }
        }
    }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(if (old == null) "Lịch mới" else "Lịch", Modifier.weight(1f)); CatTag(s.catName(cat), s.catKey(cat)) { ask = Ask.CATEGORY }
        }
        Input(e.title, { e = e.copy(title = it) }, "Tên việc", Modifier.padding(top = 8.dp))
        FieldRow("Ngày", Fmt.full(e.startDate)) { ask = Ask.DATE }
        SwitchRow("Cả ngày", e.allDay) { e = if (it) e.copy(allDay = true, startMin = null, durationMin = 1440) else e.copy(allDay = false, startMin = 480, durationMin = 60) }
        if (!e.allDay) {
            FieldRow("Bắt đầu", Fmt.time(e.startMin ?: 480)) { ask = Ask.TIME }
            FieldRow("Thời lượng", "${Fmt.dur(e.durationMin)}, ${Fmt.range(e.startMin ?: 480, e.durationMin)}") { ask = Ask.LENGTH }
        }
        FieldRow("Lặp", Fmt.repeat(e.freq, e.byDays)) { ask = Ask.REPEAT }
        if (e.freq != Freq.NONE) FieldRow("Kết thúc", e.untilDate?.let(Fmt::full) ?: "Không có ngày kết thúc") { ask = Ask.UNTIL }
        FieldRow("Nhắc", if (e.allDay) "Không nhắc" else Fmt.remind(e.reminderOffsets), last = true) { if (!e.allDay) ask = Ask.REMIND }
        Input(e.note, { e = e.copy(note = it) }, "Ghi chú", single = false)
        if (old != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Btn(if (done) "Bỏ đánh dấu" else "Đã xong", Modifier.weight(1f), primary = false, bg = colors.background) { vm.run { vm.repo.setDone(ItemKind.EVENT, old.id, x.date, !done) }; close() }
            Btn("Tập trung", Modifier.weight(1f), primary = false, bg = colors.background) { vm.sheet = SheetKind.FocusSetup(eventId = old.id, title = old.title, categoryId = old.categoryId) }
        }
    }
    scope?.let { f -> ScopeDialog("Áp dụng cho buổi nào?", { scope = null }) { f(it) } }
    when (ask) {
        Ask.DATE -> DateDialog(e.startDate, { ask = null }) { e = e.copy(startDate = it, byDays = if (e.freq == Freq.WEEKLY && old == null) dayBit(it.dayOfWeek) else e.byDays) }
        Ask.UNTIL -> DateDialog(e.untilDate ?: e.startDate.plusMonths(1), { ask = null }) { e = e.copy(untilDate = maxOf(it, e.startDate)) }
        Ask.TIME -> TimeDialog(e.startMin ?: 480, "Bắt đầu lúc", { ask = null }) { e = e.copy(startMin = it) }
        Ask.LENGTH -> DurationDialog("Thời lượng", { ask = null }) { e = e.copy(durationMin = it) }
        Ask.REMIND -> RemindDialog(eventRemind, { ask = null }) { e = e.copy(reminderOffsets = it) }
        Ask.CATEGORY -> CategoryDialog(s.categories, { ask = null }) { e = e.copy(categoryId = it.id); picked = true }
        Ask.REPEAT -> PickList("Lặp", listOf("Không lặp", "Mỗi ngày", "Hằng tuần"), { ask = null }) {
            e = e.copy(freq = Freq.entries[it], byDays = if (it == 2) (if (e.byDays != 0) e.byDays else dayBit(e.startDate.dayOfWeek)) else 0, untilDate = if (it == 0) null else e.untilDate)
        }
        else -> {}
    }
}

// ---- việc nhỏ và deadline ----

private enum class AskT { DUE, DUE_TIME, SLOT_DATE, SLOT_TIME, SLOT_LEN, ESTIMATE, REMIND, CATEGORY, PROJECT }

@Composable
private fun TaskSheet(vm: AppVm, s: Snapshot, x: Task) {
    val old = s.task(x.id)
    var t by remember { mutableStateOf(x) }
    var picked by remember { mutableStateOf(old != null || x.projectId != null) }
    var ask by remember { mutableStateOf<AskT?>(null) }
    var drop by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val close = { vm.sheet = null }
    val cat = if (picked) t.categoryId else Classifier.pick(t.title, s.categories, s.memory)?.id ?: t.categoryId
    val project = s.project(t.projectId)
    Sheet(close, {
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            if (old != null) Btn("Xóa", Modifier.width(104.dp), primary = false, danger = true, bg = colors.background) { drop = true }
            Btn("Lưu", Modifier.weight(1f).testTag("luuViec"), enabled = t.title.isNotBlank()) {
                val v = t.copy(title = t.title.trim(), categoryId = cat)
                vm.run { val id = vm.repo.saveTask(v); vm.notice = Notice("Đã lưu ${v.title}", if (old == null) "Hoàn tác" else null) { vm.repo.deleteTask(v.copy(id = id)) } }
                close()
            }
        }
    }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(if (old != null) "Việc" else if (project != null) "Việc nhỏ mới" else when (t.track) { Track.DAY -> "Việc nhỏ trong ngày"; Track.WEEK -> "Việc trong tuần"; else -> "Deadline mới" }, Modifier.weight(1f))
            CatTag(s.catName(cat), s.catKey(cat)) { ask = AskT.CATEGORY }
        }
        Input(t.title, { t = t.copy(title = it) }, "Tên việc", Modifier.padding(top = 8.dp).testTag("ten"))
        if (project == null) {
            Spacer(Modifier.height(6.dp))
            Choices(listOf("Trong ngày", "Trong tuần", "Có hạn"), listOf(Track.DAY, Track.WEEK, Track.DEADLINE).indexOf(t.track)) {
                t = when (it) {
                    0 -> t.copy(track = Track.DAY, dueDate = if (t.track == Track.WEEK) today else t.dueDate)
                    1 -> t.copy(track = Track.WEEK, dueDate = t.dueDate.monday.plusDays(6), dueMin = null, reminderOffsets = emptyList())
                    else -> t.copy(track = Track.DEADLINE, reminderOffsets = t.reminderOffsets.ifEmpty { listOf(1440) })
                }
            }
        }
        if (t.track == Track.WEEK) FieldRow("Tuần", "${Fmt.dm(t.dueDate.monday)} đến ${Fmt.dm(t.dueDate)}") { ask = AskT.DUE }
        else {
            FieldRow("Hạn ngày", Fmt.full(t.dueDate) + if (t.dueDate == today) " (hôm nay)" else "") { ask = AskT.DUE }
            FieldRow("Hạn giờ", t.dueMin?.let(Fmt::time) ?: "Cuối ngày") { ask = AskT.DUE_TIME }
        }
        SwitchRow("Có khung giờ làm", t.hasSlot, if (t.hasSlot) null else "Không bật thì việc chỉ có hạn, làm lúc nào cũng được") { on ->
            t = if (on) t.copy(slotDate = if (t.track == Track.DAY) t.dueDate else maxOf(today, minOf(t.dueDate, today)), slotMin = nextHalf(), slotLen = 60) else t.copy(slotDate = null, slotMin = null, slotLen = null)
        }
        if (t.hasSlot) {
            FieldRow("Làm ngày", Fmt.full(t.slotDate!!)) { ask = AskT.SLOT_DATE }
            FieldRow("Làm lúc", Fmt.range(t.slotMin!!, t.slotLen ?: 60)) { ask = AskT.SLOT_TIME }
            FieldRow("Trong", Fmt.dur(t.slotLen ?: 60)) { ask = AskT.SLOT_LEN }
            if (t.slotDate!!.atMin(t.slotMin!!) > t.dueAt) Tx("Khung giờ này sau hạn", T.label, colors.danger)
        }
        if (s.projects.isNotEmpty()) FieldRow("Dự án", project?.title ?: "Không thuộc dự án") { ask = AskT.PROJECT }
        if (t.track == Track.DEADLINE) FieldRow("Cần làm", t.estimateMin?.let(Fmt::dur) ?: "Chưa ước lượng") { ask = AskT.ESTIMATE }
        if (t.track != Track.WEEK) FieldRow("Nhắc hạn", Fmt.remind(t.reminderOffsets), last = true) { ask = AskT.REMIND }
        if (project != null && t.dueDate > project.dueDate) Tx("Hạn này sau ngày kết thúc dự án (${Fmt.dm(project.dueDate)})", T.label, colors.danger, Modifier.padding(vertical = 4.dp))
        Input(t.note, { t = t.copy(note = it) }, "Ghi chú", Modifier.padding(top = 6.dp), single = false)
        if (old != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Btn(if (old.status == ItemStatus.DONE) "Mở lại" else "Đã xong", Modifier.weight(1f), primary = false, bg = colors.background) { vm.toggle(old); close() }
            Btn("Tập trung", Modifier.weight(1f), primary = false, bg = colors.background) { vm.sheet = SheetKind.FocusSetup(taskId = old.id, title = old.title, categoryId = old.categoryId) }
        }
    }
    if (drop && old != null) Confirm("Xóa việc này?", old.title, "Xóa", { drop = false }, true) {
        val planned = s.sessions.filter { it.taskId == old.id }
        vm.run("Đã xóa ${old.title}", { vm.repo.restoreTask(old, planned) }) { vm.repo.deleteTask(old) }
        close()
    }
    when (ask) {
        AskT.DUE -> DateDialog(t.dueDate, { ask = null }) { d ->
            t = t.copy(dueDate = if (t.track == Track.WEEK) d.monday.plusDays(6) else d, slotDate = if (t.hasSlot && t.track == Track.DAY) d else t.slotDate)
        }
        AskT.DUE_TIME -> if (t.dueMin == null) TimeDialog(17 * 60, "Hạn lúc", { ask = null }) { m -> t = t.copy(dueMin = m, reminderOffsets = if (t.track == Track.DAY && t.reminderOffsets.isEmpty()) Defaults.smallOffsets else t.reminderOffsets) }
        else { var edit by remember { mutableStateOf(false) }
            if (edit) TimeDialog(t.dueMin!!, "Hạn lúc", { ask = null }) { t = t.copy(dueMin = it) }
            else PickList("Hạn giờ", listOf("Đổi giờ", "Cuối ngày, không cần giờ"), { if (!edit) ask = null }) { if (it == 0) edit = true else t = t.copy(dueMin = null) } }
        AskT.SLOT_DATE -> DateDialog(t.slotDate ?: t.dueDate, { ask = null }) { t = t.copy(slotDate = it) }
        AskT.SLOT_TIME -> TimeDialog(t.slotMin ?: 480, "Bắt đầu lúc", { ask = null }) { t = t.copy(slotMin = it) }
        AskT.SLOT_LEN -> DurationDialog("Làm trong bao lâu?", { ask = null }) { t = t.copy(slotLen = it) }
        AskT.ESTIMATE -> DurationDialog("Cần làm bao lâu?", { ask = null }) { t = t.copy(estimateMin = it) }
        AskT.REMIND -> RemindDialog(taskRemind, { ask = null }) { t = t.copy(reminderOffsets = it) }
        AskT.CATEGORY -> CategoryDialog(s.categories, { ask = null }) { t = t.copy(categoryId = it.id); picked = true }
        AskT.PROJECT -> s.projects.filter { it.status == ItemStatus.OPEN || it.id == t.projectId }.let { ps ->
            PickList("Dự án", listOf("Không thuộc dự án") + ps.map { it.title }, { ask = null }) { i ->
                t = if (i == 0) t.copy(projectId = null) else t.copy(projectId = ps[i - 1].id, track = Track.DEADLINE)
            }
        }
        null -> {}
    }
}

private fun nextHalf() = ((LocalDateTime.now().minuteOfDay / 30 + 1) * 30).coerceAtMost(23 * 60)

// ---- dự án ----

@Composable
private fun ProjectSheet(vm: AppVm, s: Snapshot, x: Project) {
    var p by remember { mutableStateOf(x) }
    var ask by remember { mutableIntStateOf(0) }
    val close = { vm.sheet = null }
    val today = LocalDate.now()
    val isNew = x.id == 0L
    Sheet(close, {
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
            if (!isNew) Btn("Xóa", Modifier.width(104.dp), primary = false, danger = true, bg = colors.background) { ask = 4 }
            Btn(if (isNew) "Tạo dự án" else "Lưu", Modifier.weight(1f).testTag("luuDuAn"), enabled = p.title.isNotBlank()) {
                vm.run {
                    val id = vm.repo.saveProject(p.copy(title = p.title.trim(), status = if (p.dueDate != x.dueDate) ItemStatus.OPEN else p.status))
                    vm.sheet = null
                    if (isNew) { vm.snap.value; vm.pages = vm.pages + Page.ProjectDetail(id) }
                }
            }
        }
    }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(if (isNew) "Dự án mới" else "Sửa dự án", Modifier.weight(1f)); CatTag(s.catName(p.categoryId), s.catKey(p.categoryId)) { ask = 3 }
        }
        Input(p.title, { p = p.copy(title = it) }, "Tên dự án", Modifier.padding(top = 8.dp).testTag("tenDuAn"))
        Spacer(Modifier.height(6.dp))
        val spans = listOf(14L, 30L, 60L)
        Choices(listOf("2 tuần", "1 tháng", "2 tháng"), spans.indexOf(p.dueDate.toEpochDay() - p.startDate.toEpochDay())) { p = p.copy(dueDate = p.startDate.plusDays(spans[it])) }
        FieldRow("Bắt đầu", Fmt.full(p.startDate)) { ask = 1 }
        FieldRow("Hạn cuối", "${Fmt.full(p.dueDate)}, ${Fmt.daysLeft(today, p.dueDate)}", last = true) { ask = 2 }
        Input(p.note, { p = p.copy(note = it) }, "Mục tiêu hoặc ghi chú", single = false)
    }
    when (ask) {
        1 -> DateDialog(p.startDate, { ask = 0 }) { p = p.copy(startDate = it, dueDate = maxOf(p.dueDate, it)) }
        2 -> DateDialog(p.dueDate, { ask = 0 }) { p = p.copy(dueDate = maxOf(it, p.startDate)) }
        3 -> CategoryDialog(s.categories, { ask = 0 }) { p = p.copy(categoryId = it.id) }
        4 -> s.tasks.count { it.projectId == x.id }.let { n ->
            Confirm("Xóa dự án?", "“${x.title}” và $n việc nhỏ bên trong sẽ bị xóa, không lấy lại được.", "Xóa", { ask = 0 }, true) { vm.run("Đã xóa dự án") { vm.repo.deleteProject(x) }; close() }
        }
    }
}

// ---- phiên làm việc ----

@Composable
private fun SessionSheet(vm: AppVm, s: Snapshot, id: Long) {
    val w = s.sessions.find { it.id == id }
    val t = w?.let { s.task(it.taskId) }
    if (w == null || t == null) { LaunchedEffect(Unit) { vm.sheet = null }; return }
    var ask by remember { mutableIntStateOf(0) }
    val close = { vm.sheet = null }
    fun save(n: WorkSession) = vm.run("Đã dời phiên") { vm.repo.saveSession(n.copy(locked = true, status = SessionStatus.PLANNED)) }
    Sheet(close) {
        Heading(t.title)
        Muted("Phiên app xếp cho deadline, ${Fmt.due(t.dueDate, t.dueMin).lowercase()}", style = T.body)
        FieldRow("Ngày", Fmt.full(w.date)) { ask = 1 }
        FieldRow("Giờ", Fmt.range(w.startMin, w.durationMin)) { ask = 2 }
        FieldRow("Giữ nguyên khi xếp lại", if (w.locked) "Có" else "Không", last = true) { vm.run { vm.repo.saveSession(w.copy(locked = !w.locked)) } }
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Btn("Mở deadline", Modifier.weight(1f), primary = false, bg = colors.background) { vm.sheet = SheetKind.TaskEdit(t) }
            Btn("Bỏ phiên", Modifier.weight(1f), primary = false, danger = true, bg = colors.background) { vm.run("Đã bỏ phiên", { vm.repo.saveSession(w) }) { vm.repo.deleteSession(w) }; close() }
        }
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Btn(if (w.status == SessionStatus.DONE) "Bỏ đánh dấu" else "Đã xong", Modifier.weight(1f), primary = false, bg = colors.background) {
                vm.run { vm.repo.setSession(id, if (w.status == SessionStatus.DONE) SessionStatus.PLANNED else SessionStatus.DONE) }; close()
            }
            Btn("Bắt đầu tập trung", Modifier.weight(1f)) { vm.sheet = SheetKind.FocusSetup(t.id, w.id, null, t.title, t.categoryId) }
        }
    }
    when (ask) {
        1 -> DateDialog(w.date, { ask = 0 }) { save(w.copy(date = it)) }
        2 -> TimeDialog(w.startMin, "Bắt đầu lúc", { ask = 0 }) { save(w.copy(startMin = it)) }
    }
}

// ---- xếp lịch: luôn cho xem trước, chỉ đổi khi người dùng đồng ý ----

@Composable
private fun PlanSheet(vm: AppVm, s: Snapshot, st: Settings) {
    val plan = remember(s, st) { val now = LocalDateTime.now(); Planner.of(s, now, st.plan).plan(Planner.planTasks(s)) }
    fun line(w: WorkSession) = "${Fmt.dayDm(w.date)}, ${Fmt.range(w.startMin, w.durationMin)}".replaceFirstChar { it.uppercaseChar() }
    val noEstimate = s.tasks.filter { it.status == ItemStatus.OPEN && it.track == Track.DEADLINE && it.estimateMin == null && it.dueAt >= LocalDateTime.now() }
    val n = plan.add.size + plan.move.size + plan.remove.size
    Sheet({ vm.sheet = null }, {
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            Btn(if (n == 0) "Đóng" else "Bỏ qua", Modifier.weight(1f), primary = false, bg = colors.background) { vm.sheet = null }
            if (n > 0) Btn("Áp dụng", Modifier.weight(1f)) { vm.run("Đã đổi $n phiên") { vm.repo.apply(plan) }; vm.sheet = null }
        }
    }) {
        Heading(if (n == 0) "Lịch đang ổn, không cần đổi" else "Đề xuất đổi $n phiên")
        @Composable fun part(name: String, rows: List<Pair<Long, String>>) {
            if (rows.isEmpty()) return
            Tx(name, T.strong, colors.ink, Modifier.padding(top = 14.dp))
            rows.groupBy { it.first }.forEach { (id, l) ->
                Tx(s.task(id)?.title ?: "", T.label, s.catColors(s.task(id)?.categoryId ?: 0).on, Modifier.padding(top = 6.dp))
                l.forEach { Tx(it.second, T.body, colors.ink) }
            }
        }
        part("Thêm", plan.add.sortedBy { absMin(it.date, it.startMin) }.map { it.taskId to line(it) })
        part("Dời", plan.move.map { it.to.taskId to "${line(it.from)} → ${line(it.to)}" })
        part("Bỏ", plan.remove.map { it.taskId to line(it) })
        plan.shortfall.forEach { (id, m) -> Tx("${s.task(id)?.title}: còn thiếu ${Fmt.dur(m)} trước hạn", T.strong, colors.danger, Modifier.padding(top = 12.dp)) }
        if (noEstimate.isNotEmpty()) {
            Muted("Chưa xếp được vì chưa biết cần bao lâu:", Modifier.padding(top = 14.dp), T.body)
            noEstimate.take(5).forEach { t -> FieldRow(t.title, "Điền thời gian") { vm.sheet = SheetKind.TaskEdit(t) } }
        }
    }
}
