package vn.deadline.app.core

import java.time.LocalDate
import java.time.LocalDateTime

data class Iv(val start: Long, val end: Long) { val len get() = (end - start).toInt() }

object FreeSlotFinder {
    fun free(from: Long, to: Long, busy: List<Iv>, minLen: Int = 25): List<Iv> {
        val out = ArrayList<Iv>()
        var cur = from
        for (b in busy.sortedBy { it.start }) {
            if (b.end <= cur) continue
            if (b.start >= to) break
            if (b.start - cur >= minLen) out += Iv(cur, b.start)
            cur = maxOf(cur, b.end)
        }
        if (to - cur >= minLen) out += Iv(cur, to)
        return out
    }
}

data class PlanTask(val id: Long, val due: Long, val remaining: Int, val priority: Int)
data class PlanPrefs(val maxPerDay: Int = 240, val minFree: Int = 120, val focusFrom: Int = 8 * 60, val focusTo: Int = 11 * 60)
data class SessionMove(val from: WorkSession, val to: WorkSession)
data class PlanProposal(
    val add: List<WorkSession>, val move: List<SessionMove>, val remove: List<WorkSession>, val shortfall: Map<Long, Int>,
) {
    val empty get() = add.isEmpty() && move.isEmpty() && remove.isEmpty()
}

enum class Risk { NONE, ON_TRACK, TIGHT, LATE }
data class RiskInfo(val risk: Risk, val need: Int, val have: Int)

/** Tham lam theo hạn sớm nhất, tất định: cùng đầu vào luôn ra cùng kết quả. */
class Planner(
    private val now: Long,
    /** Giờ ngủ, ăn, event đã cộng đệm. */
    private val busy: List<Iv>,
    private val existing: List<WorkSession>,
    private val prefs: PlanPrefs = PlanPrefs(),
) {
    private val break10 = 10
    private fun WorkSession.abs() = absMin(date, startMin)
    private val future = existing.filter { it.status == SessionStatus.PLANNED && it.abs() >= now }
    private val locked = future.filter { it.locked }

    private inner class Day(val index: Long, val taken: MutableList<Iv>) {
        val base = index * 1440
        var used = 0
        /** Hôm nay chỉ còn một phần ngày nên thời gian trống tối thiểu cũng giảm theo tỉ lệ. */
        val minFree = if (base < now) (prefs.minFree * (base + 1440 - now) / 1440).toInt() else prefs.minFree
        fun slots(limit: Long = Long.MAX_VALUE) = FreeSlotFinder.free(maxOf(base, now), minOf(base + 1440, limit), taken)
        fun capacity() = minOf(prefs.maxPerDay - used, slots().sumOf { it.len } - minFree).coerceAtLeast(0)
    }

    private fun days(until: Long): List<Day> {
        val first = now / 1440
        val last = minOf((until - 1) / 1440, first + 29)
        val pads = locked.map { Iv(it.abs() - break10, it.abs() + it.durationMin + break10) }
        return (first..last).map { d ->
            val base = d * 1440
            Day(d, (busy + pads).filter { it.end > base && it.start < base + 1440 }.toMutableList()).also { day ->
                day.used = locked.filter { it.date.toEpochDay() == d }.sumOf { it.durationMin }
            }
        }
    }

    private fun innerDue(due: Long): Long {
        val inner = due - if (due - now < 48 * 60) 180 else 1440
        return if (inner > now) inner else due
    }

    private fun lockedFor(id: Long) = locked.filter { it.taskId == id }.sumOf { it.durationMin }

    fun plan(tasks: List<PlanTask>): PlanProposal {
        val open = tasks.filter { it.due > now && it.remaining > 0 }
            .sortedWith(compareBy({ innerDue(it.due) }, { it.priority }, { -it.remaining }, { it.id }))
        val days = if (open.isEmpty()) emptyList() else days(open.maxOf { it.due })
        val made = ArrayList<WorkSession>()
        val short = LinkedHashMap<Long, Int>()
        for (t in tasks) if (t.remaining > 0 && t.due <= now) short[t.id] = t.remaining
        for (t in open) {
            val need = t.remaining - lockedFor(t.id)
            if (need <= 0) continue
            val limit = innerDue(t.due)
            val range = days.filter { it.base < limit }
            val pieces = split(need)
            var missing = 0
            pieces.forEachIndexed { i, len ->
                val want = if (range.isEmpty()) 0 else i * range.size / pieces.size
                val order = range.drop(want) + range.take(want).reversed()
                val spot = order.firstNotNullOfOrNull { d -> if (d.capacity() >= len) place(d, len, limit)?.let { d to it } else null }
                if (spot == null) missing += len
                else {
                    val (d, at) = spot
                    d.taken += Iv(at - break10, at + len + break10)
                    d.used += len
                    made += WorkSession(taskId = t.id, date = LocalDate.ofEpochDay(at / 1440), startMin = (at % 1440).toInt(), durationMin = len)
                }
            }
            if (missing > 0) short[t.id] = missing
        }
        return diff(made, short)
    }

    private fun place(d: Day, len: Int, limit: Long): Long? {
        val slots = d.slots(limit).filter { it.len >= len }
        val from = d.base + prefs.focusFrom
        val to = d.base + prefs.focusTo
        return slots.firstNotNullOfOrNull { s -> maxOf(s.start, from).takeIf { it + len <= minOf(s.end, to) } } ?: slots.firstOrNull()?.start
    }

    private fun diff(made: List<WorkSession>, short: Map<Long, Int>): PlanProposal {
        val old = future.filter { !it.locked }.toMutableList()
        val fresh = made.filterTo(ArrayList()) { m ->
            val same = old.firstOrNull { it.taskId == m.taskId && it.date == m.date && it.startMin == m.startMin && it.durationMin == m.durationMin }
            if (same != null) old.remove(same)
            same == null
        }
        val moves = ArrayList<SessionMove>()
        val add = ArrayList<WorkSession>()
        for (m in fresh) {
            val o = old.firstOrNull { it.taskId == m.taskId }
            if (o == null) add += m else { old.remove(o); moves += SessionMove(o, m.copy(id = o.id)) }
        }
        return PlanProposal(add, moves, old, short)
    }

    /** Thời gian còn xếp được trước hạn thật, sau khi trừ phần của các task có hạn sớm hơn. */
    fun risks(tasks: List<PlanTask>): Map<Long, RiskInfo> {
        val sorted = tasks.sortedWith(compareBy({ it.due }, { it.priority }, { it.id }))
        val out = HashMap<Long, RiskInfo>()
        var before = 0
        for (t in sorted) {
            val have = if (t.due <= now) 0 else {
                val mine = lockedFor(t.id)
                val total = days(t.due).sumOf { d ->
                    minOf(prefs.maxPerDay - d.used, d.slots(t.due).sumOf { it.len } - d.minFree).coerceAtLeast(0)
                }
                (total + mine - before).coerceAtLeast(0)
            }
            val risk = when {
                have < t.remaining -> Risk.LATE
                have * 4L < t.remaining * 5L -> Risk.TIGHT
                else -> Risk.ON_TRACK
            }
            out[t.id] = RiskInfo(risk, t.remaining, have)
            before += (t.remaining - lockedFor(t.id)).coerceAtLeast(0)
        }
        return out
    }

    companion object {
        /** Phiên 50 phút; phần dư dưới 25 phút gộp vào phiên cuối. */
        fun split(minutes: Int): List<Int> {
            if (minutes <= 50) return listOf(minutes)
            val n = minutes / 50
            val rest = minutes % 50
            return when {
                rest == 0 -> List(n) { 50 }
                rest < 25 -> List(n - 1) { 50 } + (50 + rest)
                else -> List(n) { 50 } + rest
            }
        }

        fun planTasks(s: Snapshot): List<PlanTask> = s.tasks
            .filter { it.status == ItemStatus.OPEN && it.estimateMin != null }
            .map {
                val due = absMin(it.dueDate, it.dueMin ?: END_OF_DAY)
                PlanTask(it.id, due, (it.estimateMin!! - Progress.doneMinutes(it.id, s.sessions, s.focus)).coerceAtLeast(0), it.priority)
            }

        fun of(s: Snapshot, now: LocalDateTime, prefs: PlanPrefs): Planner {
            val today = now.toLocalDate()
            val items = Agenda.items(s, today, today.plusDays(30))
            val busy = items.filter { !it.allDay && it.kind != ItemKind.SESSION }.map {
                val pad = if (it.routine) 0 else 10
                Iv(it.start - pad, it.end + pad)
            }
            return Planner(absMin(today, now.minuteOfDay), busy, s.sessions.filter { w -> s.task(w.taskId)?.status == ItemStatus.OPEN }, prefs)
        }
    }
}
