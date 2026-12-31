package vn.deadline.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import vn.deadline.app.core.*
import vn.deadline.app.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private const val MID = 5000
private val GUTTER = 30.dp

private data class Move(val item: AgendaItem, val date: LocalDate, val min: Int)

@Composable
fun CalendarScreen(vm: AppVm, s: Snapshot, st: Settings) {
    val now = rememberNow()
    val today = now.toLocalDate()
    val mode = st.calendarMode
    var anchor by remember { mutableStateOf(today) }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Move?>(null) }

    key(mode, anchor) {
        val pager = rememberPagerState(MID) { MID * 2 }
        fun first(page: Int): LocalDate = (page - MID).toLong().let { p ->
            when (mode) { 0 -> anchor.plusDays(p); 1 -> anchor.plusDays(3 * p); 2 -> anchor.monday.plusWeeks(p); else -> anchor.withDayOfMonth(1).plusMonths(p) }
        }
        val shown = first(pager.currentPage)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp, 8.dp, 16.dp, 4.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Heading("Tháng ${shown.monthValue}" + if (shown.year != today.year) ", ${shown.year}" else "", style = T.display)
                    TextBtn("Hôm nay") { if (anchor == today) scope.launch { pager.animateScrollToPage(MID) } else anchor = today }
                }
                Segmented(listOf("Ngày", "3 ngày", "Tuần", "Tháng"), mode, Modifier.padding(top = 6.dp)) { m -> anchor = if (today in shown..last(mode, shown)) today else shown; vm.set { it.copy(calendarMode = m) } }
            }
            val scroll = rememberScrollState()
            val hour = if (mode == 2) 35.dp else 48.dp
            val density = LocalDensity.current
            LaunchedEffect(Unit) { with(density) { scroll.scrollTo((hour.toPx() * ((now.minuteOfDay / 60f) - 2f)).roundToInt().coerceAtLeast(0)) } }
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { page ->
                val from = first(page)
                if (mode == 3) MonthPage(s, from, today) { anchor = it; vm.set { x -> x.copy(calendarMode = 0) } }
                else {
                    val days = remember(from, mode) { List(listOf(1, 3, 7)[mode]) { from.plusDays(it.toLong()) } }
                    val items = remember(s, from, mode) { Agenda.items(s, days.first(), days.last()) }
                    Column {
                        DayHeader(vm, s, days, items, today)
                        Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                            Grid(s, days, items, now, hour, mode == 2, vm::open, { d, m ->
                                vm.sheet = SheetKind.EventEdit(Event(title = "", categoryId = s.categories.first { it.colorKey == "personal" || !it.archived }.id, startDate = d, startMin = m), d)
                            }) { i, d, m -> pending = Move(i, d, m) }
                        }
                    }
                }
            }
        }
    }
    pending?.let { m ->
        fun apply(scope: vn.deadline.app.data.Scope) = vm.run("Đã dời sang ${Fmt.time(m.min)} ${Fmt.dayDm(m.date)}") { moveItem(vm, s, m, scope) }
        val e = if (m.item.kind == ItemKind.EVENT) s.events.find { it.id == m.item.refId } else null
        if (e != null && e.freq != Freq.NONE) ScopeDialog("Dời buổi nào?", { pending = null }) { apply(it) }
        else LaunchedEffect(m) { apply(vn.deadline.app.data.Scope.ALL); pending = null }
    }
}

private fun last(mode: Int, d: LocalDate) = when (mode) { 0 -> d; 1 -> d.plusDays(2); 2 -> d.plusDays(6); else -> d.plusMonths(1).minusDays(1) }

private suspend fun moveItem(vm: AppVm, s: Snapshot, m: Move, scope: vn.deadline.app.data.Scope) {
    when (m.item.kind) {
        ItemKind.EVENT -> s.events.find { it.id == m.item.refId }?.let { e ->
            vm.repo.updateEvent(e, m.item.originalDate, e.copy(startDate = m.date, startMin = m.min, durationMin = m.item.durationMin), scope)
        }
        // Phiên người dùng tự kéo thì khóa lại, planner không dời nữa.
        ItemKind.SESSION -> s.sessions.find { it.id == m.item.refId }?.let { vm.repo.saveSession(it.copy(date = m.date, startMin = m.min, locked = true)) }
        ItemKind.TASK -> s.task(m.item.refId)?.let { vm.repo.saveTask(it.copy(slotDate = m.date, slotMin = m.min)) }
    }
}

@Composable
fun ScopeDialog(title: String, onClose: () -> Unit, onPick: (vn.deadline.app.data.Scope) -> Unit) =
    PickList(title, listOf("Chỉ buổi này", "Buổi này và các buổi sau", "Tất cả"), onClose) { onPick(vn.deadline.app.data.Scope.entries[it]) }

@Composable
private fun DayHeader(vm: AppVm, s: Snapshot, days: List<LocalDate>, items: List<AgendaItem>, today: LocalDate) {
    val k = colors
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
        Spacer(Modifier.width(GUTTER))
        days.forEach { d ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Muted(Fmt.dayShort(d))
                Box(Modifier.padding(top = 2.dp).defaultMinSize(28.dp, 28.dp).clip(RoundedCornerShape(9.dp)).background(if (d == today) k.ink else Color.Transparent), Alignment.Center) {
                    Tx("${d.dayOfMonth}", T.time.copy(fontSize = T.body.fontSize), if (d == today) k.onInk else k.ink)
                }
                val base = absMin(d, 0)
                items.filter { it.allDay && it.start == base }.take(2).forEach { i ->
                    val c = s.catColors(i.categoryId)
                    Tx(i.title, T.grid, c.on, Modifier.padding(1.dp).fillMaxWidth().clip(Shape.grid).background(c.container).clickable { vm.open(i) }.padding(4.dp, 3.dp), 1)
                }
            }
        }
    }
    HorizontalDivider(color = k.line)
}

@Composable
private fun Grid(
    s: Snapshot, days: List<LocalDate>, items: List<AgendaItem>, now: LocalDateTime, hour: Dp, week: Boolean,
    onOpen: (AgendaItem) -> Unit, onEmpty: (LocalDate, Int) -> Unit, onMove: (AgendaItem, LocalDate, Int) -> Unit,
) {
    val k = colors
    val placed = remember(items, days) { days.map { Agenda.layout(items, it) } }
    BoxWithConstraints(Modifier.fillMaxWidth().height(hour * 24).background(k.surface)) {
        val col = (maxWidth - GUTTER) / days.size
        Box(Modifier.fillMaxSize().drawBehind {
            val g = GUTTER.toPx()
            for (h in 1..23) if (!week || h % 2 == 0) drawLine(k.line, Offset(g, h * hour.toPx()), Offset(size.width, h * hour.toPx()), 1.dp.toPx())
            for (d in days.indices) drawLine(k.line, Offset(g + d * col.toPx(), 0f), Offset(g + d * col.toPx(), size.height), 1.dp.toPx())
        }.pointerInput(days, hour) {
            detectTapGestures { p ->
                val i = ((p.x - GUTTER.toPx()) / col.toPx()).toInt()
                if (p.x > GUTTER.toPx() && i in days.indices) onEmpty(days[i], (p.y / hour.toPx() * 2).toInt() * 30)
            }
        })
        for (h in 1..23) if (!week || h % 2 == 0) Tx("$h", T.time.copy(fontSize = T.nav.fontSize), k.muted, Modifier.offset(y = hour * h - 8.dp).width(GUTTER - 6.dp), 1, androidx.compose.ui.text.style.TextAlign.End)
        days.forEachIndexed { di, d ->
            val x0 = GUTTER + col * di
            for (p in placed[di]) key(p.item.key, di) {
                val cap = if (week && p.cols > 2) 2 else p.cols
                if (p.col < cap) {
                    val w = col / cap
                    Block(s, p, d, days, di, col, hour, week, Modifier.offset(x0 + w * p.col, hour * (p.from / 60f)).size(w, hour * ((p.to - p.from) / 60f)), onOpen, onMove)
                } else if (p.col == cap) Tx("+${p.cols - cap}", T.grid, k.ink, Modifier.offset(x0 + col - 22.dp, hour * (p.from / 60f) + 1.dp).zIndex(2f).clip(Shape.grid).background(k.line).padding(3.dp, 1.dp))
            }
            if (d == now.toLocalDate()) Box(Modifier.offset(x0, hour * (now.minuteOfDay / 60f)).size(col, 2.dp).zIndex(3f).background(k.danger))
        }
    }
}

@Composable
private fun Block(
    s: Snapshot, p: Agenda.Placed, day: LocalDate, days: List<LocalDate>, di: Int, col: Dp, hour: Dp, week: Boolean,
    modifier: Modifier, onOpen: (AgendaItem) -> Unit, onMove: (AgendaItem, LocalDate, Int) -> Unit,
) {
    val i = p.item
    val c = if (i.routine) CatColors(colors.line, colors.background, colors.muted) else s.catColors(i.categoryId)
    var drag by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val step = with(density) { hour.toPx() / 4 }
    val colPx = with(density) { col.toPx() }
    val startMin = i.startMin ?: 0
    val quarters = (drag.y / step).roundToInt()
    val shiftDays = (drag.x / colPx).roundToInt().coerceIn(-di, days.size - 1 - di)
    val target = (startMin + quarters * 15).coerceIn(0, 1425)
    val range = Fmt.range(if (dragging) target else startMin, i.durationMin)
    Column(modifier.zIndex(if (dragging) 5f else 1f)
        .offset(with(density) { (shiftDays * colPx).toDp() }, with(density) { (quarters * step).toDp() })
        .padding(1.dp).clip(Shape.grid).background(c.container).let { if (i.dashed) it.dashed(c.on, 6.dp) else it }
        .pointerInput(i.key, startMin, day) {
            detectDragGesturesAfterLongPress(
                onDragStart = { dragging = true; drag = Offset.Zero },
                onDragCancel = { dragging = false; drag = Offset.Zero },
                onDragEnd = {
                    val q = (drag.y / step).roundToInt()
                    val sd = (drag.x / colPx).roundToInt().coerceIn(-di, days.size - 1 - di)
                    val m = (startMin + q * 15).coerceIn(0, 1425)
                    dragging = false
                    drag = Offset.Zero
                    if (m != startMin || sd != 0) onMove(i, i.date.plusDays(sd.toLong()), m)
                },
            ) { ch, d -> ch.consume(); drag += d }
        }
        .clickable { onOpen(i) }
        .semantics(mergeDescendants = true) { contentDescription = "${i.title}, ${Fmt.range(startMin, i.durationMin)}, ${s.catName(i.categoryId)}${if (i.done) ", đã xong" else ""}" }
        .padding(if (week) 3.dp else 6.dp, 3.dp)) {
        Tx((if (i.done) "✓ " else "") + i.title, if (week) T.grid else T.label.copy(fontWeight = T.strong.fontWeight), c.on)
        if (dragging || (!week && p.to - p.from >= 45)) Tx(range, T.time.copy(fontSize = T.nav.fontSize), c.on, max = 1)
    }
}

@Composable
private fun MonthPage(s: Snapshot, first: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val k = colors
    val start = first.monday
    val weeks = (ChronoUnit.DAYS.between(start, first.plusMonths(1)) + 6) / 7
    val byDay = remember(s, first) { Agenda.items(s, start, start.plusDays(weeks * 7 - 1)).filter { !it.routine }.groupBy { it.date } }
    val due = remember(s, first) { s.tasks.filter { it.status == ItemStatus.OPEN && !it.hasSlot }.groupBy { it.dueDate } }
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(Modifier.padding(vertical = 6.dp)) { for (i in 0L..6L) Tx(Fmt.dayShort(start.plusDays(i)), T.label, k.muted, Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center) }
        for (w in 0 until weeks) Row(Modifier.weight(1f)) {
            for (i in 0L..6L) {
                val d = start.plusDays(w * 7 + i)
                val cats = byDay[d].orEmpty().map { it.categoryId } + due[d].orEmpty().map { it.categoryId }
                Column(Modifier.weight(1f).fillMaxHeight().padding(1.dp).clip(Shape.block).background(if (d.month == first.month) k.surface else Color.Transparent).clickable { onDay(d) }
                    .semantics(mergeDescendants = true) { contentDescription = "${Fmt.dayDm(d)}, ${cats.size} việc" }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.defaultMinSize(26.dp, 26.dp).clip(RoundedCornerShape(9.dp)).background(if (d == today) k.ink else Color.Transparent), Alignment.Center) {
                        Tx("${d.dayOfMonth}", T.time, if (d == today) k.onInk else if (d.month == first.month) k.ink else k.muted)
                    }
                    cats.take(3).forEach { Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(s.catColors(it).strong)) }
                    if (cats.size > 3) Tx("+${cats.size - 3}", T.nav, k.muted)
                }
            }
        }
    }
}
