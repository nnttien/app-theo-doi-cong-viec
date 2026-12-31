package vn.deadline.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vn.deadline.app.core.*
import vn.deadline.app.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Bốn cách theo dõi: việc có hạn, việc nhỏ trong ngày, trong tuần, và dự án dài hạn. */
@Composable
fun DeadlineScreen(vm: AppVm, s: Snapshot, st: Settings) {
    val now = rememberNow()
    val today = now.toLocalDate()
    var day by remember { mutableStateOf(today) }
    var week by remember { mutableStateOf(today.monday) }
    var showDone by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp)) {
            when (vm.board) {
                0 -> deadlines(vm, s, st, now, showDone) { showDone = !showDone }
                1 -> dayBoard(vm, s, day, today) { day = it }
                2 -> weekBoard(vm, s, week, today) { week = it }
                else -> projects(vm, s, now)
            }
        }
        when (vm.board) {
            0 -> QuickAddBar { vm.sheet = SheetKind.QuickAdd() }
            1 -> QuickAddBar(if (day == today) "Thêm việc nhỏ hôm nay" else "Thêm việc nhỏ ${Fmt.dayDm(day)}") { vm.sheet = SheetKind.TaskEdit(vm.newTask(Track.DAY, day)) }
            2 -> QuickAddBar("Thêm việc trong tuần") { vm.sheet = SheetKind.TaskEdit(vm.newTask(Track.WEEK, week)) }
            else -> QuickAddBar("Tạo dự án") { vm.sheet = SheetKind.ProjectEdit(Project(title = "", categoryId = (s.categories.find { it.colorKey == "project" } ?: s.categories.first()).id, startDate = today, dueDate = today.plusDays(30))) }
        }
    }
}

private fun LazyListScope.head(vm: AppVm, sub: String) = item {
    Heading("Deadline", style = T.display)
    Muted(sub, style = T.body)
    Segmented(listOf("Có hạn", "Ngày", "Tuần", "Dự án"), vm.board, Modifier.padding(top = 10.dp)) { vm.board = it }
}

private fun LazyListScope.deadlines(vm: AppVm, s: Snapshot, st: Settings, now: LocalDateTime, showDone: Boolean, onDone: () -> Unit) {
    val today = now.toLocalDate()
    // Việc nhỏ của dự án chỉ lên đây khi sắp đến hạn; xem đủ trong Dự án.
    val open = s.tasks.filter { it.status == ItemStatus.OPEN && it.track == Track.DEADLINE && (it.projectId == null || it.estimateMin != null || it.dueDate <= today.plusDays(7)) }.sortedWith(compareBy({ it.dueAt }, { it.id }))
    val risks = vm.riskOf(s, st, now)
    fun risk(t: Task) = risks[t.id]?.risk ?: Risk.NONE
    val (late, rest) = open.partition { it.dueAt < now || risk(it) == Risk.LATE }
    val (tight, fine) = rest.partition { risk(it) == Risk.TIGHT }
    head(vm, when { late.isNotEmpty() -> "${late.size} việc có nguy cơ trễ"; tight.isNotEmpty() -> "${tight.size} việc sát giờ"; open.isEmpty() -> "Không có hạn nào đang mở"; else -> "Mọi việc đúng tiến độ" })
    if (open.isEmpty()) item { Empty("Chưa có deadline nào", "Gõ một câu như “nộp tiểu luận 23h59 ngày 15/1, cần 6 tiếng”.", "Thêm deadline") { vm.sheet = SheetKind.QuickAdd() } }
    items(late.size, { late[it].id }) { DeadlineCard(vm, s, late[it], risks[late[it].id], now) }
    if (late.isNotEmpty() || tight.isNotEmpty() || risks.isNotEmpty()) item {
        var reduce by remember { mutableStateOf(false) }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            Btn("Xếp lại lịch", Modifier.weight(1f)) { vm.sheet = SheetKind.Plan }
            late.firstOrNull { it.estimateMin != null }?.let { t ->
                Btn("Giảm khối lượng", Modifier.weight(1f), primary = false) { reduce = true }
                if (reduce) DurationDialog("${t.title} cần bao lâu?", { reduce = false }, durations.filter { it < t.estimateMin!! }) { m -> vm.run("Đã giảm còn ${Fmt.dur(m)}") { vm.repo.saveTask(t.copy(estimateMin = m)) } }
            }
        }
    }
    for ((name, list) in listOf("Sát giờ" to tight, "Đúng tiến độ" to fine)) if (list.isNotEmpty()) {
        item { Heading(name, Modifier.padding(top = 22.dp)) }
        items(list.size, { list[it].id }) { DeadlineCard(vm, s, list[it], risks[list[it].id], now) }
    }
    val done = s.tasks.filter { it.status == ItemStatus.DONE && it.track == Track.DEADLINE }.sortedByDescending { it.doneAt ?: 0 }.take(30)
    if (done.isNotEmpty()) {
        item { TextBtn(if (showDone) "Ẩn việc đã xong" else "Đã xong (${done.size})", Modifier.padding(top = 14.dp), onClick = onDone) }
        if (showDone) items(done.size, { "d${done[it].id}" }) { TaskRow(vm, s, done[it], today) }
    }
}

@Composable
private fun DeadlineCard(vm: AppVm, s: Snapshot, t: Task, r: RiskInfo?, now: LocalDateTime) {
    val k = colors
    val today = now.toLocalDate()
    val past = t.dueAt < now
    val bad = past || r?.risk == Risk.LATE
    val done = Progress.doneMinutes(t.id, s.sessions, s.focus)
    val planned = s.sessions.count { it.taskId == t.id && it.status == SessionStatus.PLANNED && it.date >= today }
    val days = ChronoUnit.DAYS.between(today, t.dueDate)
    val hours = ChronoUnit.HOURS.between(now, t.dueAt)
    val text = when {
        past -> "Đã quá hạn"
        r == null -> "Chưa ước lượng thời gian cần"
        r.risk == Risk.LATE -> "Cần ${Fmt.dur(r.need)}, chỉ còn trống ${Fmt.dur(r.have)}"
        else -> "Đã làm ${Fmt.dur(done)} trên ${Fmt.dur(t.estimateMin!!)}" + if (planned > 0) ", $planned phiên đã xếp" else ", chưa xếp phiên nào"
    }
    Card(Modifier.padding(top = 10.dp), { vm.sheet = SheetKind.TaskEdit(t) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val c = if (bad) k.danger else k.ink
                Tx("${if (past) -days else if (days == 0L) hours else days}", T.number, c)
                Muted(if (past) "ngày trễ" else if (days == 0L) "giờ" else "ngày")
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Tx(t.title, T.strong, k.ink, max = 3)
                Muted(listOfNotNull(Fmt.due(t.dueDate, t.dueMin), s.project(t.projectId)?.title).joinToString(" · "))
                t.estimateMin?.let { Bar(done.toFloat() / it.coerceAtLeast(1), s.catColors(t.categoryId).strong, Modifier.padding(top = 10.dp)) }
                Tx(text, T.label.copy(fontWeight = if (bad) T.strong.fontWeight else T.body.fontWeight), if (bad) k.danger else k.muted, Modifier.padding(top = 8.dp))
            }
            CheckCircle(false, t.title, s.catColors(t.categoryId).strong) { vm.toggle(t) }
        }
    }
}

// ---- việc nhỏ trong ngày ----

private fun LazyListScope.dayBoard(vm: AppVm, s: Snapshot, day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val b = Tracking.day(s.tasks, day, today)
    val name = if (day == today) "Hôm nay" else Fmt.long(day)
    head(vm, if (b.all.isEmpty()) "$name chưa có việc nhỏ nào" else "$name xong ${b.done} trên ${b.all.size} việc")
    item { WeekStrip(s, day, today, onDay) }
    if (b.all.isNotEmpty()) item { Bar(b.done.toFloat() / b.all.size, colors.ink, Modifier.padding(top = 12.dp), colors.line) }
    if (b.overdue.isNotEmpty()) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Heading("Quá hạn")
                TextBtn("Dời hết sang hôm nay") {
                    val old = b.overdue
                    vm.run("Đã dời ${old.size} việc", { old.forEach { vm.repo.saveTask(it) } }) { old.forEach { vm.repo.saveTask(toToday(it, today)) } }
                }
            }
        }
        items(b.overdue.size, { "o${b.overdue[it].id}" }) { i ->
            val t = b.overdue[i]
            TaskRow(vm, s, t, today) { TextBtn("Hôm nay") { vm.run("Đã dời: ${t.title}", { vm.repo.saveTask(t) }) { vm.repo.saveTask(toToday(t, today)) } } }
        }
    }
    if (b.slotted.isNotEmpty()) {
        item { Heading("Có khung giờ", Modifier.padding(top = 18.dp)) }
        items(b.slotted.size, { b.slotted[it].id }) { TaskRow(vm, s, b.slotted[it], day) }
    }
    if (b.free.isNotEmpty()) {
        item { Heading("Không có khung giờ", Modifier.padding(top = 18.dp)) }
        items(b.free.size, { b.free[it].id }) { TaskRow(vm, s, b.free[it], today) }
    }
    if (b.all.isEmpty() && b.overdue.isEmpty()) item { Empty("Chia ngày thành vài việc nhỏ", "Mỗi việc có hạn rõ ràng. Khung giờ thì có cũng được, không có cũng được.") }
}

private fun toToday(t: Task, today: LocalDate) = t.copy(dueDate = today, track = if (t.track == Track.WEEK) Track.DAY else t.track,
    slotDate = null, slotMin = null, slotLen = null)

/** Bảy ngày trong tuần, mỗi ngày kèm số việc xong trên tổng. */
@Composable
private fun WeekStrip(s: Snapshot, day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val k = colors
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0L..6L) {
            val d = day.monday.plusDays(i)
            val b = Tracking.day(s.tasks, d, d.plusDays(1))
            val on = d == day
            Column(Modifier.weight(1f).clip(Shape.block).background(if (on) k.ink else k.background).selectable(on, role = Role.Tab) { onDay(d) }.padding(vertical = 6.dp)
                .semantics(mergeDescendants = true) { contentDescription = "${Fmt.dayDm(d)}, xong ${b.done} trên ${b.all.size}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                val c = if (on) k.onInk else if (d == today) k.ink else k.muted
                Tx(Fmt.dayShort(d), T.label, c)
                Tx("${d.dayOfMonth}", T.time.copy(fontSize = T.body.fontSize), if (on) k.onInk else k.ink)
                Tx(if (b.all.isEmpty()) "–" else "${b.done}/${b.all.size}", T.nav, c)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TextBtn("Tuần trước", color = k.muted) { onDay(day.minusWeeks(1)) }
        if (day != today) TextBtn("Về hôm nay") { onDay(today) }
        TextBtn("Tuần sau", color = k.muted) { onDay(day.plusWeeks(1)) }
    }
}

// ---- việc trong tuần ----

private fun LazyListScope.weekBoard(vm: AppVm, s: Snapshot, week: LocalDate, today: LocalDate, onWeek: (LocalDate) -> Unit) {
    val b = Tracking.week(s.tasks, week)
    head(vm, if (b.all.isEmpty()) "Tuần ${Fmt.dm(week)} đến ${Fmt.dm(week.plusDays(6))} chưa có việc nào" else "Tuần ${Fmt.dm(week)} đến ${Fmt.dm(week.plusDays(6))}: xong ${b.done} trên ${b.all.size}")
    item {
        Bar(if (b.all.isEmpty()) 0f else b.done.toFloat() / b.all.size, colors.ink, Modifier.padding(top = 14.dp), colors.line,
            mark = if (today in week..week.plusDays(6)) (today.dayOfWeek.value) / 7f else null, markColor = colors.danger)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextBtn("Tuần trước", color = colors.muted) { onWeek(week.minusWeeks(1)) }
            if (week != today.monday) TextBtn("Tuần này") { onWeek(today.monday) }
            TextBtn("Tuần sau", color = colors.muted) { onWeek(week.plusWeeks(1)) }
        }
        Heading("Lúc nào trong tuần cũng được", Modifier.padding(top = 4.dp))
        if (b.anytime.isEmpty()) Muted("Thêm việc cần xong trong tuần mà chưa cần chọn ngày.", Modifier.padding(top = 4.dp), T.body)
    }
    items(b.anytime.size, { b.anytime[it].id }) { i ->
        val t = b.anytime[i]
        TaskRow(vm, s, t, today) {
            if (t.status == ItemStatus.OPEN && today in week..week.plusDays(6)) TextBtn("Làm hôm nay") {
                vm.run("Đã đưa vào hôm nay", { vm.repo.saveTask(t) }) { vm.repo.saveTask(t.copy(track = Track.DAY, dueDate = today)) }
            }
        }
    }
    for ((d, list) in b.byDay) if (list.isNotEmpty()) {
        item { Heading((if (d == today) "Hôm nay, " else "") + Fmt.dayDm(d).let { if (d == today) it else it.replaceFirstChar { c -> c.uppercaseChar() } }, Modifier.padding(top = 18.dp)) }
        items(list.size, { "$d${list[it].id}" }) { TaskRow(vm, s, list[it], if (list[it].slotDate == d) d else today) }
    }
}

// ---- dự án ----

private fun LazyListScope.projects(vm: AppVm, s: Snapshot, now: LocalDateTime) {
    val open = s.projects.filter { it.status == ItemStatus.OPEN }
    val done = s.projects.filter { it.status == ItemStatus.DONE }
    val slow = open.count { Tracking.project(it, s.tasks, now).pace in setOf(Tracking.Pace.BEHIND, Tracking.Pace.OVERDUE) }
    head(vm, when { open.isEmpty() -> "Chưa có dự án nào đang chạy"; slow > 0 -> "$slow trên ${open.size} dự án đang chậm"; else -> "${open.size} dự án đúng nhịp" })
    if (s.projects.isEmpty()) item { Empty("Theo dõi một dự án dài", "Đặt ngày kết thúc, ví dụ sau một tháng, rồi chia thành việc nhỏ có hạn riêng.") }
    items(open.size, { open[it].id }) { ProjectCard(vm, s, open[it], now) }
    if (done.isNotEmpty()) item { Heading("Đã xong", Modifier.padding(top = 22.dp)) }
    items(done.size, { "p${done[it].id}" }) { ProjectCard(vm, s, done[it], now) }
}

@Composable
fun paceText(p: Tracking.ProjectProgress) = when (p.pace) {
    Tracking.Pace.DONE -> "Đã xong"
    Tracking.Pace.EMPTY -> "Chưa có việc nhỏ nào"
    Tracking.Pace.OVERDUE -> "Quá hạn ${-p.daysLeft} ngày, còn ${p.total - p.done} việc"
    Tracking.Pace.BEHIND -> if (p.overdue > 0) "Chậm: ${p.overdue} việc quá hạn" else "Chậm: xong ${(p.ratio * 100).toInt()}%, thời gian đã qua ${(p.elapsed * 100).toInt()}%"
    Tracking.Pace.ON_TRACK -> "Đúng nhịp"
}

private val Tracking.ProjectProgress.bad get() = pace == Tracking.Pace.BEHIND || pace == Tracking.Pace.OVERDUE

@Composable
private fun ProjectCard(vm: AppVm, s: Snapshot, p: Project, now: LocalDateTime) {
    val pr = Tracking.project(p, s.tasks, now)
    val k = colors
    Card(Modifier.padding(top = 10.dp), { vm.open(Page.ProjectDetail(p.id)) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Tx(p.title, T.strong, k.ink, Modifier.weight(1f).padding(end = 8.dp), 2)
            Tx(Fmt.daysLeft(now.toLocalDate(), p.dueDate), T.strong, if (pr.pace == Tracking.Pace.OVERDUE) k.danger else k.ink)
        }
        Muted("Hạn ${Fmt.dayDm(p.dueDate)} · Xong ${pr.done} trên ${pr.total} việc", Modifier.padding(top = 2.dp))
        Bar(pr.ratio, s.catColors(p.categoryId).strong, Modifier.padding(top = 12.dp, bottom = 8.dp), mark = pr.elapsed.takeIf { p.status == ItemStatus.OPEN })
        Tx(paceText(pr), T.label, if (pr.bad) k.danger else k.muted)
        pr.next?.let { Tx("Tiếp theo: ${it.title}, ${Fmt.due(it.dueDate, it.dueMin).replaceFirstChar { c -> c.lowercaseChar() }}", T.label, k.ink, Modifier.padding(top = 4.dp), 2) }
    }
}

@Composable
fun ProjectScreen(vm: AppVm, s: Snapshot, id: Long) {
    val p = s.project(id) ?: run { LaunchedEffect(Unit) { vm.back() }; return }
    val now = rememberNow()
    val today = now.toLocalDate()
    val pr = Tracking.project(p, s.tasks, now)
    val tasks = s.tasks.filter { it.projectId == id && it.status != ItemStatus.DROPPED }.sortedWith(compareBy({ it.dueAt }, { it.id }))
    val k = colors
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    IconBtn(Icons.back, "Quay lại", Modifier.offset((-12).dp)) { vm.back() }
                    TextBtn("Sửa") { vm.sheet = SheetKind.ProjectEdit(p) }
                }
                Heading(p.title, style = T.display)
                Muted("${Fmt.dayDm(p.startDate)} đến ${Fmt.dayDm(p.dueDate)}, ${Fmt.daysLeft(today, p.dueDate)}".replaceFirstChar { it.uppercaseChar() }, style = T.body)
                Card(Modifier.padding(top = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Tx("Việc đã xong", T.body, k.muted); Tx("${pr.done} trên ${pr.total}", T.strong, k.ink) }
                    Bar(pr.ratio, s.catColors(p.categoryId).strong, Modifier.padding(vertical = 8.dp))
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Tx("Thời gian đã qua", T.body, k.muted); Tx("${(pr.elapsed * 100).toInt()}%", T.strong, k.ink) }
                    Bar(pr.elapsed, k.muted, Modifier.padding(vertical = 8.dp))
                    Tx(paceText(pr), T.strong, if (pr.bad) k.danger else k.ink)
                }
                if (p.note.isNotBlank()) Muted(p.note, Modifier.padding(top = 10.dp), T.body)
                if (pr.total > 0 && pr.done == pr.total && p.status == ItemStatus.OPEN) Btn("Đánh dấu dự án đã xong", Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    vm.run("Đã xong dự án", { vm.repo.saveProject(p) }) { vm.repo.saveProject(p.copy(status = ItemStatus.DONE)) }
                }
            }
            if (tasks.isEmpty()) item { Empty("Chưa có việc nhỏ nào", "Chia dự án thành các việc làm được trong một buổi, mỗi việc một hạn.") }
            tasks.groupBy { it.dueDate.monday }.forEach { (mon, list) ->
                item(key = "w$mon") {
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Heading(if (mon == today.monday) "Tuần này" else "Tuần ${Fmt.dm(mon)} đến ${Fmt.dm(mon.plusDays(6))}")
                        Muted("${list.count { it.status == ItemStatus.DONE }} trên ${list.size}")
                    }
                }
                items(list.size, { list[it].id }) { TaskRow(vm, s, list[it], today, showProject = false) }
            }
        }
        QuickAddBar("Thêm việc nhỏ vào dự án") { vm.sheet = SheetKind.TaskEdit(vm.newTask(Track.DEADLINE, minOf(maxOf(today, p.startDate), p.dueDate), p)) }
        Spacer(Modifier.navigationBarsPadding())
    }
}
