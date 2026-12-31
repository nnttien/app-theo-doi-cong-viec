package vn.deadline.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import vn.deadline.app.container
import vn.deadline.app.core.*
import vn.deadline.app.data.Settings
import java.time.LocalDate

@Composable
fun notificationsOn(): Boolean {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(ctx.container.notifier.enabled) }
    LifecycleResumeEffect(Unit) { on = ctx.container.notifier.enabled; onPauseOrDispose {} }
    return on
}

@Composable
fun TodayScreen(vm: AppVm, s: Snapshot, st: Settings) {
    val notify = notificationsOn()
    val now = rememberNow()
    val today = now.toLocalDate()
    val nowAbs = absMin(today, now.minuteOfDay)
    val items = remember(s, today) { Agenda.items(s, today, today) }
    val board = remember(s, today) { Tracking.day(s.tasks, today, today) }
    val mine = items.filter { !it.routine && it.date == today }
    val free = board.free
    val open = mine.count { !it.done } + free.count { it.status == ItemStatus.OPEN }
    val nextItems = mine.filter { !it.done && (it.allDay || it.end > nowAbs) }
    val past = mine.filter { !it.done && !it.allDay && it.end <= nowAbs }
    val top = remember(s, today) { s.tasks.filter { it.status == ItemStatus.OPEN && it.track == Track.DEADLINE && it.dueAt >= now }.minByOrNull { it.dueAt } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp)) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Muted(Fmt.long(today), style = T.body)
                        Heading(when { open > 0 -> "Còn $open việc hôm nay"; mine.isEmpty() && free.isEmpty() -> "Hôm nay trống"; else -> "Đã xong việc hôm nay" }, style = T.display)
                    }
                    IconBtn(Icons.gear, "Cài đặt") { vm.open(Page.Settings) }
                }
                DayStrip(s, items, today, now.minuteOfDay, Modifier.padding(top = 16.dp))
            }
            if (!notify) item {
                Card(Modifier.padding(top = 12.dp)) {
                    Tx("Thông báo đang tắt", T.strong, colors.danger)
                    Tx("Việc vẫn được lưu nhưng bạn sẽ không được nhắc.", T.body, colors.ink)
                    TextBtn("Bật thông báo") { vm.open(Page.Health) }
                }
            }
            top?.let { t -> item { TopDeadline(vm, s, t, today) } }
            if (past.isNotEmpty()) item {
                Heading("Đã làm chưa?", Modifier.padding(top = 18.dp))
                past.forEach { i -> PastRow(vm, s, i) }
            }
            if (board.all.isNotEmpty()) item {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Heading("Việc nhỏ hôm nay")
                    Tx("${board.done} trên ${board.all.size} xong", T.label, colors.muted)
                }
                Bar(board.done.toFloat() / board.all.size, colors.ink, Modifier.padding(top = 8.dp, bottom = 4.dp), colors.line)
                free.forEach { TaskRow(vm, s, it, today) }
            }
            item { Heading("Tiếp theo", Modifier.padding(top = 18.dp)) }
            if (nextItems.isEmpty()) item {
                if (mine.isEmpty() && free.isEmpty()) Empty("Hôm nay chưa có việc nào", "Gõ một câu như “mai 14h họp nhóm”.", "Thêm việc") { vm.sheet = SheetKind.QuickAdd() }
                else Muted("Không còn việc có giờ nào hôm nay.", Modifier.padding(vertical = 12.dp), T.body)
            }
            items(nextItems.size, { nextItems[it].key }) { AgendaRow(vm, s, nextItems[it]) }
            val since = maxOf(st.lastBackup, st.installedAt)
            if (since > 0 && System.currentTimeMillis() - since > 7 * 86_400_000L) item {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Muted("Hơn một tuần chưa sao lưu", style = T.body)
                    TextBtn("Sao lưu") { vm.open(Page.Settings) }
                }
            }
        }
        QuickAddBar { vm.sheet = SheetKind.QuickAdd() }
    }
}

@Composable
fun QuickAddBar(text: String = "Thêm việc bằng một câu", onClick: () -> Unit) {
    val k = colors
    Row(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp).fillMaxWidth().heightIn(min = 52.dp).clip(Shape.card).background(k.ink).clickable(role = Role.Button, onClick = onClick).padding(start = 18.dp, end = 8.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Tx(text, T.body.copy(fontWeight = T.label.fontWeight), k.onInk, Modifier.weight(1f))
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(k.onInk), Alignment.Center) { Icon(Icons.plus, null, Modifier.size(18.dp), k.ink) }
    }
}

/** Dải ngày: 24 giờ theo đúng tỉ lệ, kèm vạch hiện tại. */
@Composable
private fun DayStrip(s: Snapshot, items: List<AgendaItem>, day: LocalDate, minute: Int, modifier: Modifier) {
    val k = colors
    val blocks = items.filter { !it.allDay }.sortedByDescending { it.routine }.mapNotNull { i -> Agenda.clip(i, day)?.let { r -> r to if (i.routine) k.line else k.cat(s.catKey(i.categoryId)).strong } }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(44.dp).clip(Shape.block).background(k.surface).semantics { contentDescription = "Dải 24 giờ, ${items.count { !it.routine && !it.allDay }} việc có giờ" }) {
            val w = size.width / 1440
            for ((r, c) in blocks) {
                drawRect(c, Offset(r.first * w, 0f), Size((r.last - r.first) * w, size.height))
                drawRect(k.surface, Offset(r.last * w - 2.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            }
            drawRect(k.danger, Offset((minute * w - 1.5.dp.toPx()).coerceAtLeast(0f), 0f), Size(3.dp.toPx(), size.height))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) { listOf("0h", "6h", "12h", "18h", "24h").forEach { Tx(it, T.time.copy(fontSize = T.label.fontSize), k.muted) } }
    }
}

@Composable
private fun TopDeadline(vm: AppVm, s: Snapshot, t: Task, today: LocalDate) {
    val done = Progress.doneMinutes(t.id, s.sessions, s.focus)
    Card(Modifier.padding(top = 14.dp), { vm.sheet = SheetKind.TaskEdit(t) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Tx(t.title, T.strong, colors.ink, Modifier.weight(1f).padding(end = 8.dp), 2)
            Tx(Fmt.daysLeft(today, t.dueDate), T.strong, colors.ink)
        }
        val head = t.estimateMin?.let { "Đã làm ${Fmt.dur(done)} trên ${Fmt.dur(it)}. " } ?: s.project(t.projectId)?.let { "${it.title}. " } ?: ""
        Muted(head + Fmt.due(t.dueDate, t.dueMin), Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun PastRow(vm: AppVm, s: Snapshot, i: AgendaItem) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(Shape.block).background(colors.surface).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { vm.open(i) }.padding(vertical = 10.dp)) {
            Tx(i.title, T.strong, colors.ink, max = 2)
            Muted("${Fmt.range(i.startMin!!, i.durationMin)} · ${s.catName(i.categoryId)}")
        }
        if (i.kind == ItemKind.SESSION) TextBtn("Chưa", color = colors.muted) {
            vm.run { vm.repo.setSession(i.refId, SessionStatus.MISSED); vm.sheet = SheetKind.Plan }
        }
        TextBtn("Xong") { vm.toggle(i, true) }
    }
}

@Composable
fun AgendaRow(vm: AppVm, s: Snapshot, i: AgendaItem) {
    val cat = s.catColors(i.categoryId)
    val time = i.startMin?.let { Fmt.range(it, i.durationMin) } ?: "Cả ngày"
    Row(Modifier.padding(top = 8.dp)) {
        Tx(i.startMin?.let(Fmt::time) ?: "", T.time, colors.muted, Modifier.width(52.dp).padding(top = 12.dp))
        SwipeDone({ vm.toggle(i, true) }, Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clip(Shape.block).background(cat.container).let { if (i.dashed) it.dashed(cat.on, 12.dp) else it }.clickable { vm.open(i) }.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp).semantics(mergeDescendants = true) {}) {
                    Tx(i.title, T.strong, cat.on, max = 2)
                    Tx("$time · ${s.catName(i.categoryId)}", T.label.copy(fontWeight = T.body.fontWeight), cat.on)
                }
                if (!i.allDay) IconBtn(Icons.play, "Bắt đầu tập trung: ${i.title}", tint = cat.on) { vm.focusOn(i) }
                CheckCircle(i.done, i.title, cat.on) { vm.toggle(i) }
            }
        }
    }
}

/** Một việc nhỏ: ô đánh dấu, hạn, khung giờ nếu có, tên dự án nếu có. */
@Composable
fun TaskRow(vm: AppVm, s: Snapshot, t: Task, today: LocalDate, showProject: Boolean = true, trailing: (@Composable () -> Unit)? = null) {
    val k = colors
    val cat = s.catColors(t.categoryId)
    val done = t.status == ItemStatus.DONE
    val late = !done && t.dueDate < today
    val due = when {
        t.track == Track.WEEK -> "Trong tuần, trước ${Fmt.dayDm(t.dueDate.plusDays(1))}"
        t.dueDate == today -> if (t.dueMin == null) "Hạn hôm nay" else "Hạn ${Fmt.time(t.dueMin)} hôm nay"
        else -> Fmt.due(t.dueDate, t.dueMin) + if (late) ", ${Fmt.daysLeft(today, t.dueDate)}" else ""
    }
    val slot = if (t.hasSlot) (if (t.slotDate == today) "" else Fmt.dayDm(t.slotDate!!) + " ") + Fmt.range(t.slotMin!!, t.slotLen ?: 60) else null
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(Shape.block).background(k.surface).clickable { vm.sheet = SheetKind.TaskEdit(t) }.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(done, t.title, cat.strong) { vm.toggle(t) }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Tx(t.title, T.strong.copy(textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null), if (done) k.muted else k.ink, max = 3)
            Tx(listOfNotNull(slot, due, if (showProject) s.project(t.projectId)?.title else null).joinToString(" · "), T.label.copy(fontWeight = T.body.fontWeight), if (late) k.danger else k.muted)
        }
        trailing?.invoke()
    }
}
