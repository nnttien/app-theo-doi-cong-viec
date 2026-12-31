package vn.deadline.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Theo dõi việc nhỏ trong ngày, trong tuần và dự án dài hạn. */
object Tracking {
    data class DayBoard(val slotted: List<Task>, val free: List<Task>, val overdue: List<Task>) {
        val all get() = slotted + free
        val done get() = all.count { it.status == ItemStatus.DONE }
    }

    private val order = compareBy<Task>({ it.status == ItemStatus.DONE }, { it.dueAt }, { it.priority }, { it.id })

    /** Việc thuộc ngày d: có khung giờ trong ngày, hoặc hạn đúng ngày đó. Việc trong tuần chưa chọn ngày không tính. */
    fun day(tasks: List<Task>, d: LocalDate, today: LocalDate): DayBoard {
        val live = tasks.filter { it.status != ItemStatus.DROPPED }
        val mine = live.filter { it.slotDate == d || (it.dueDate == d && it.track != Track.WEEK) }
        val (slotted, free) = mine.partition { it.slotDate == d && it.slotMin != null }
        val overdue = if (d != today) emptyList() else live.filter { it.status == ItemStatus.OPEN && it.dueDate < today && it.slotDate != d }
        return DayBoard(slotted.sortedBy { it.slotMin }, free.sortedWith(order), overdue.sortedWith(order))
    }

    data class WeekBoard(val anytime: List<Task>, val byDay: List<Pair<LocalDate, List<Task>>>) {
        val all get() = (anytime + byDay.flatMap { it.second }).distinctBy { it.id }
        val done get() = all.count { it.status == ItemStatus.DONE }
    }

    fun week(tasks: List<Task>, anyDay: LocalDate): WeekBoard {
        val mon = anyDay.monday
        val sun = mon.plusDays(6)
        val live = tasks.filter { it.status != ItemStatus.DROPPED }
        val anytime = live.filter { it.track == Track.WEEK && it.dueDate in mon..sun && it.slotDate == null }.sortedWith(order)
        val days = (0L..6L).map { i -> mon.plusDays(i).let { d -> d to day(live, d, sun.plusDays(1)).all } }
        return WeekBoard(anytime, days)
    }

    enum class Pace { DONE, ON_TRACK, BEHIND, OVERDUE, EMPTY }

    data class ProjectProgress(
        val total: Int, val done: Int, val overdue: Int,
        val elapsed: Float, val daysLeft: Long, val pace: Pace, val next: Task?,
    ) {
        val ratio get() = if (total == 0) 0f else done.toFloat() / total
    }

    /**
     * Nhịp của dự án so với các hạn đã đặt: chỉ "chậm" khi có việc nhỏ quá hạn,
     * hoặc tỉ lệ xong thua tỉ lệ thời gian đã qua hơn 20 điểm.
     */
    fun project(p: Project, tasks: List<Task>, now: LocalDateTime): ProjectProgress {
        val mine = tasks.filter { it.projectId == p.id && it.status != ItemStatus.DROPPED }
        val done = mine.count { it.status == ItemStatus.DONE }
        val open = mine.filter { it.status == ItemStatus.OPEN }
        val late = open.count { it.dueAt < now }
        val today = now.toLocalDate()
        val span = ChronoUnit.DAYS.between(p.startDate, p.dueDate).coerceAtLeast(1)
        val elapsed = (ChronoUnit.DAYS.between(p.startDate, today).toFloat() / span).coerceIn(0f, 1f)
        val left = ChronoUnit.DAYS.between(today, p.dueDate)
        val ratio = if (mine.isEmpty()) 0f else done.toFloat() / mine.size
        val pace = when {
            p.status == ItemStatus.DONE -> Pace.DONE
            left < 0 -> Pace.OVERDUE
            mine.isEmpty() -> Pace.EMPTY
            late > 0 || ratio + 0.2f < elapsed -> Pace.BEHIND
            else -> Pace.ON_TRACK
        }
        return ProjectProgress(mine.size, done, late, elapsed, left, pace, open.minWithOrNull(order))
    }
}
