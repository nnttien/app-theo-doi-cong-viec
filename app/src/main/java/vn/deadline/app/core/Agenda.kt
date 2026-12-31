package vn.deadline.app.core

import java.time.LocalDate

data class Occurrence(
    val event: Event,
    val originalDate: LocalDate,
    val date: LocalDate,
    val startMin: Int?,
    val durationMin: Int,
)

object OccurrenceExpander {
    fun matches(e: Event, d: LocalDate): Boolean = when {
        d < e.startDate || (e.untilDate != null && d > e.untilDate) -> false
        e.freq == Freq.NONE -> d == e.startDate
        e.freq == Freq.DAILY -> true
        else -> e.byDays and dayBit(d.dayOfWeek) != 0
    }

    /** Các buổi bắt đầu trong [from, to]. Buổi qua nửa đêm của ngày trước cần gọi với from lùi một ngày. */
    fun expand(e: Event, exceptions: List<EventException>, from: LocalDate, to: LocalDate): List<Occurrence> {
        val mine = exceptions.filter { it.eventId == e.id }.associateBy { it.originalDate }
        val out = ArrayList<Occurrence>()
        if (e.freq == Freq.NONE) {
            if (e.startDate in from..to && e.startDate !in mine) out += Occurrence(e, e.startDate, e.startDate, e.startMin, e.durationMin)
        } else {
            var d = maxOf(from, e.startDate)
            val end = e.untilDate?.let { minOf(it, to) } ?: to
            while (d <= end) {
                if (matches(e, d) && d !in mine) out += Occurrence(e, d, d, e.startMin, e.durationMin)
                d = d.plusDays(1)
            }
        }
        for (x in mine.values) {
            if (x.status != ExceptionStatus.MOVED) continue
            val nd = x.newDate ?: x.originalDate
            if (nd in from..to) out += Occurrence(e, x.originalDate, nd, x.newStartMin ?: e.startMin, x.newDurationMin ?: e.durationMin)
        }
        return out.sortedWith(compareBy({ it.date }, { it.startMin ?: -1 }))
    }

    /** null nếu lặp không có ngày kết thúc. */
    fun count(freq: Freq, byDays: Int, start: LocalDate, until: LocalDate?): Int? {
        if (freq == Freq.NONE) return 1
        if (until == null) return null
        var n = 0
        var d = start
        while (d <= until) {
            if (freq == Freq.DAILY || byDays and dayBit(d.dayOfWeek) != 0) n++
            d = d.plusDays(1)
        }
        return n
    }
}

enum class ItemKind { EVENT, SESSION, TASK }

/** Một khối trên lịch, dù đến từ event, phiên làm việc hay việc nhỏ có khung giờ. */
data class AgendaItem(
    val kind: ItemKind,
    val refId: Long,
    val originalDate: LocalDate,
    val date: LocalDate,
    val startMin: Int?,
    val durationMin: Int,
    val title: String,
    val categoryId: Long,
    val done: Boolean,
    val routine: Boolean = false,
) {
    val key get() = "$kind:$refId:$originalDate"
    val allDay get() = startMin == null
    val dashed get() = kind == ItemKind.SESSION
    val start get() = absMin(date, startMin ?: 0)
    val end get() = start + if (allDay) 1440 else durationMin
}

object Agenda {
    /** Mọi khối chạm vào [from, to], kể cả buổi đêm hôm trước kéo sang. */
    fun items(s: Snapshot, from: LocalDate, to: LocalDate): List<AgendaItem> {
        val out = ArrayList<AgendaItem>()
        val states = s.states.associate { (it.eventId to it.date) to it.state }
        val exByEvent = s.exceptions.groupBy { it.eventId }
        val early = from.minusDays(1)
        for (e in s.events) for (o in OccurrenceExpander.expand(e, exByEvent[e.id].orEmpty(), early, to)) {
            val st = states[e.id to o.originalDate]
            if (st == OccState.SKIPPED) continue
            out += AgendaItem(ItemKind.EVENT, e.id, o.originalDate, o.date, if (e.allDay) null else o.startMin, o.durationMin,
                e.title, e.categoryId, st == OccState.DONE, e.kind == EventKind.ROUTINE)
        }
        for (w in s.sessions) {
            if (w.date !in early..to || w.status == SessionStatus.MISSED) continue
            val t = s.task(w.taskId) ?: continue
            if (t.status != ItemStatus.OPEN && w.status == SessionStatus.PLANNED) continue
            out += AgendaItem(ItemKind.SESSION, w.id, w.date, w.date, w.startMin, w.durationMin, t.title, t.categoryId, w.status == SessionStatus.DONE)
        }
        for (t in s.tasks) {
            val d = t.slotDate ?: continue
            val m = t.slotMin ?: continue
            if (d !in early..to || t.status == ItemStatus.DROPPED) continue
            out += AgendaItem(ItemKind.TASK, t.id, d, d, m, t.slotLen ?: 60, t.title, t.categoryId, t.status == ItemStatus.DONE)
        }
        val lo = absMin(from, 0)
        return out.filter { it.end > lo }.sortedWith(compareBy({ it.start }, { it.key }))
    }

    /** Phần của khối nằm trong ngày d, tính bằng phút từ 0:00; null nếu không chạm. */
    fun clip(i: AgendaItem, d: LocalDate): IntRange? {
        val base = absMin(d, 0)
        val a = maxOf(i.start, base) - base
        val b = minOf(i.end, base + 1440) - base
        return if (b > a) a.toInt()..b.toInt() else null
    }

    data class Placed(val item: AgendaItem, val from: Int, val to: Int, val col: Int, val cols: Int)

    /** Chia cột cho các việc trùng giờ trong một ngày. */
    fun layout(items: List<AgendaItem>, d: LocalDate): List<Placed> {
        val blocks = items.filter { !it.allDay }.mapNotNull { i -> clip(i, d)?.let { i to it } }
            .sortedWith(compareBy({ it.second.first }, { -it.second.last }))
        val out = ArrayList<Placed>()
        val group = ArrayList<Placed>()
        val colEnds = ArrayList<Int>()
        var groupEnd = -1
        fun flush() {
            group.mapTo(out) { it.copy(cols = colEnds.size) }
            group.clear(); colEnds.clear()
        }
        for ((item, r) in blocks) {
            if (r.first >= groupEnd) flush()
            var c = colEnds.indexOfFirst { it <= r.first }
            if (c < 0) { c = colEnds.size; colEnds += 0 }
            colEnds[c] = r.last
            groupEnd = maxOf(groupEnd, r.last)
            group += Placed(item, r.first, r.last, c, 0)
        }
        flush()
        return out
    }

    fun conflicts(items: List<AgendaItem>, start: Long, end: Long, exceptKey: String? = null) =
        items.filter { !it.allDay && !it.routine && it.key != exceptKey && it.start < end && it.end > start }
}
