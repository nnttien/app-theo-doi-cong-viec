package vn.deadline.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class AlarmType { DEADLINE, EVENT, SESSION, OVERVIEW, REVIEW, TEST }
enum class RefType { EVENT, TASK, SESSION, PROJECT, NONE }

data class Wanted(
    val fireAt: LocalDateTime, val type: AlarmType, val refType: RefType, val refId: Long,
    val refDate: LocalDate?, val title: String, val text: String,
    /** Dùng setAlarmClock, loại ít bị hoãn nhất. */
    val strict: Boolean = false,
)

data class ReminderPrefs(val overviewMin: Int = 7 * 60, val reviewMin: Int = 21 * 60 + 30, val dayLevelMin: Int = 8 * 60)

object ReminderCalculator {
    const val HORIZON_DAYS = 14L
    const val MAX_ALARMS = 100

    /** Mọi nhắc trong khoảng (after, until]. Việc đã xong, đã xóa, đã dời thì không còn trong kết quả. */
    fun wanted(s: Snapshot, after: LocalDateTime, until: LocalDateTime, p: ReminderPrefs = ReminderPrefs()): List<Wanted> {
        val out = ArrayList<Wanted>()
        fun put(w: Wanted) { if (w.fireAt > after && w.fireAt <= until) out += w }
        val from = after.toLocalDate()
        val to = until.toLocalDate()

        val offsets = s.events.associate { it.id to it.reminderOffsets }
        val maxDays = (offsets.values.flatten().maxOrNull() ?: 0) / 1440 + 1L
        for (i in Agenda.items(s, from, to.plusDays(maxDays))) {
            if (i.done || i.startMin == null) continue
            val at = i.date.atMin(i.startMin)
            when (i.kind) {
                ItemKind.EVENT -> for (o in offsets[i.refId].orEmpty())
                    put(Wanted(at.minusMinutes(o.toLong()), AlarmType.EVENT, RefType.EVENT, i.refId, i.originalDate, i.title,
                        if (o == 0) "Bắt đầu bây giờ, ${Fmt.range(i.startMin, i.durationMin)}" else "Còn ${Fmt.dur(o)} nữa, ${Fmt.range(i.startMin, i.durationMin)}"))
                ItemKind.SESSION -> put(Wanted(at, AlarmType.SESSION, RefType.SESSION, i.refId, i.date, i.title, "Đến giờ làm, ${Fmt.dur(i.durationMin)}"))
                ItemKind.TASK -> put(Wanted(at.minusMinutes(15), AlarmType.EVENT, RefType.TASK, i.refId, i.date, i.title,
                    "Còn 15 phút nữa, ${Fmt.range(i.startMin, i.durationMin)}"))
            }
        }
        for (t in s.tasks) {
            if (t.status != ItemStatus.OPEN) continue
            for (o in t.reminderOffsets) put(deadline(t.dueDate, t.dueMin, o, p, RefType.TASK, t.id, t.title))
        }
        for (pr in s.projects) {
            if (pr.status != ItemStatus.OPEN) continue
            for (o in listOf(10080, 4320, 1440)) put(deadline(pr.dueDate, null, o, p, RefType.PROJECT, pr.id, pr.title))
        }
        var d = from
        while (d <= to) {
            val items = Agenda.items(s, d, d).filter { it.date == d && !it.routine }
            val board = Tracking.day(s.tasks, d, d)
            val small = board.all.filter { it.status == ItemStatus.OPEN && !(it.hasSlot && it.slotDate == d) }
            val late = board.overdue
            val open = items.filter { !it.done }
            if (open.isNotEmpty() || small.isNotEmpty()) {
                val first = open.firstOrNull { !it.allDay }
                val text = listOfNotNull(
                    first?.let { "Đầu tiên: ${it.title} lúc ${Fmt.time(it.startMin!!)}" },
                    small.takeIf { it.isNotEmpty() }?.let { "Việc nhỏ: " + it.take(3).joinToString(", ") { t -> t.title } },
                ).joinToString(". ")
                put(Wanted(d.atMin(p.overviewMin), AlarmType.OVERVIEW, RefType.NONE, 0, d, "Hôm nay có ${open.size + small.size} việc", text))
            }
            val left = open.count { it.end <= absMin(d, p.reviewMin) } + small.size + late.size
            if (left > 0) put(Wanted(d.atMin(p.reviewMin), AlarmType.REVIEW, RefType.NONE, 0, d, "Còn $left việc chưa đánh dấu", "Đã làm xong chưa? Chạm để rà lại."))
            d = d.plusDays(1)
        }
        return out.sortedWith(compareBy({ it.fireAt }, { it.type }, { it.refId }))
    }

    /** Hạn không có giờ thì các mốc tính theo ngày báo buổi sáng, thay vì 23:59. */
    private fun deadline(due: LocalDate, dueMin: Int?, offset: Int, p: ReminderPrefs, ref: RefType, id: Long, title: String): Wanted {
        val at = if (dueMin == null && offset >= 1440) due.minusDays(offset / 1440L).atMin(p.dayLevelMin)
        else due.atMin(dueMin ?: END_OF_DAY).minusMinutes(offset.toLong())
        val whenText = Fmt.due(due, dueMin)
        val lead = if (offset == 0) "Đến hạn" else "Còn ${Fmt.dur(offset)}"
        return Wanted(at, AlarmType.DEADLINE, ref, id, due, title, "$lead. $whenText", strict = offset <= 1440)
    }

    /** Các phút cần đặt alarm: việc cùng phút gộp làm một, tối đa 100, gần nhất trước. true là cần setAlarmClock. */
    fun minutes(wanted: List<Wanted>): Map<LocalDateTime, Boolean> =
        wanted.groupBy { it.fireAt.truncatedTo(ChronoUnit.MINUTES) }.toSortedMap().entries.take(MAX_ALARMS)
            .associate { (k, v) -> k to v.any { it.strict } }
}
