package vn.deadline.app

import org.junit.Assert.*
import org.junit.Test
import vn.deadline.app.core.*
import java.time.LocalDate
import java.time.LocalDateTime

class CoreTest {
    private val mon = LocalDate.parse("2027-01-04")
    private val now = mon.atMin(8 * 60)
    private val cat = listOf(Category(1, "A", "study"))
    private fun abs(day: Long, h: Int) = absMin(mon.plusDays(day), h * 60)

    // ---- lịch ----
    @Test fun suaMotBuoi() {
        val e = Event(1, "x", 1, startDate = mon, startMin = 60, freq = Freq.DAILY, untilDate = mon.plusDays(3))
        val ex = listOf(EventException(1, 1, mon, ExceptionStatus.CANCELLED), EventException(2, 1, mon.plusDays(1), ExceptionStatus.MOVED, mon.plusDays(9), 90))
        val r = OccurrenceExpander.expand(e, ex, mon, mon.plusDays(20))
        assertEquals(listOf(2L, 3L, 9L).map { mon.plusDays(it) }, r.map { it.date }); assertEquals(90, r.last().startMin)
    }

    @Test fun quaNuaDemVeHaiNgay() {
        val s = Snapshot(cat, listOf(Event(1, "ngủ", 1, startDate = mon, startMin = 23 * 60, durationMin = 420)))
        val i = Agenda.items(s, mon.plusDays(1), mon.plusDays(1)).single()
        assertEquals(0..360, Agenda.clip(i, mon.plusDays(1))); assertEquals(1380..1440, Agenda.clip(i, mon))
    }

    @Test fun chiaCot() {
        fun e(id: Long, a: Int, l: Int) = Event(id, "$id", 1, startDate = mon, startMin = a, durationMin = l)
        val l = Agenda.layout(Agenda.items(Snapshot(cat, listOf(e(1, 60, 120), e(2, 90, 30), e(3, 120, 30), e(4, 300, 30))), mon, mon), mon)
        assertEquals(listOf(2, 2, 2, 1), l.map { it.cols }); assertEquals(listOf(0, 1, 1, 0), l.map { it.col })
    }

    // ---- theo dõi ----
    private fun task(id: Long, due: LocalDate, track: Track = Track.DAY, done: Boolean = false, slot: Int? = null, project: Long? = null) =
        Task(id, "t$id", 1, projectId = project, track = track, dueDate = due, slotDate = slot?.let { due }, slotMin = slot, slotLen = slot?.let { 60 },
            status = if (done) ItemStatus.DONE else ItemStatus.OPEN)

    @Test fun bangNgay() {
        val b = Tracking.day(listOf(task(1, mon), task(2, mon, slot = 600), task(3, mon.minusDays(1)), task(4, mon.minusDays(1), done = true),
            task(5, mon.plusDays(6), Track.WEEK), task(6, mon, done = true)), mon, mon)
        assertEquals(listOf(2L), b.slotted.map { it.id }); assertEquals(listOf(1L, 6L), b.free.map { it.id })
        assertEquals(listOf(3L), b.overdue.map { it.id }); assertEquals(1, b.done); assertEquals(3, b.all.size)
    }

    @Test fun bangTuan() {
        val w = Tracking.week(listOf(task(1, mon.plusDays(6), Track.WEEK), task(2, mon.plusDays(2)), task(3, mon.plusDays(7)), task(4, mon.minusDays(1))), mon.plusDays(3))
        assertEquals(listOf(1L), w.anytime.map { it.id }); assertEquals(setOf(1L, 2L), w.all.map { it.id }.toSet()); assertEquals(0, w.done)
    }

    @Test fun duAnMotThang() {
        val p = Project(7, "Web", 1, mon, mon.plusDays(30))
        val open = listOf(task(1, mon.plusDays(5), done = true, project = 7), task(2, mon.plusDays(20), project = 7), task(3, mon.plusDays(25), project = 7), task(9, mon))
        val a = Tracking.project(p, open, mon.plusDays(6).atMin(0))
        assertEquals(3, a.total); assertEquals(1, a.done); assertEquals(24L, a.daysLeft); assertEquals(Tracking.Pace.ON_TRACK, a.pace); assertEquals(2L, a.next?.id)
        assertEquals(Tracking.Pace.BEHIND, Tracking.project(p, open, mon.plusDays(18).atMin(0)).pace)
        assertEquals(Tracking.Pace.BEHIND, Tracking.project(p, listOf(task(1, mon, project = 7), task(2, mon.plusDays(9), project = 7)), mon.plusDays(1).atMin(0)).pace)
        assertEquals(Tracking.Pace.OVERDUE, Tracking.project(p, open, mon.plusDays(31).atMin(0)).pace)
        assertEquals(Tracking.Pace.EMPTY, Tracking.project(p, emptyList(), now).pace)
    }

    // ---- planner ----
    private val sleep = (-1L..31L).map { Iv(abs(it, 23), abs(it + 1, 6)) }
    private fun planner(busy: List<Iv> = sleep, old: List<WorkSession> = emptyList(), p: PlanPrefs = PlanPrefs()) = Planner(abs(0, 8), busy, old, p)
    private fun WorkSession.iv() = Iv(absMin(date, startMin), absMin(date, startMin) + durationMin)

    @Test fun xepKhongChong() {
        val busy = sleep + (0L..6L).map { Iv(abs(it, 8) - 10, abs(it, 12) + 10) }
        val r = planner(busy).plan(listOf(PlanTask(1, abs(5, 23), 600, 2), PlanTask(2, abs(3, 12), 120, 1)))
        assertTrue(r.shortfall.isEmpty()); assertEquals(720, r.add.sumOf { it.durationMin })
        val all = r.add.map { it.iv() }
        for (a in all) { assertTrue(busy.none { it.start < a.end && it.end > a.start }); assertTrue(all.none { it != a && it.start < a.end && it.end > a.start }) }
        assertTrue(r.add.filter { it.taskId == 2L }.all { it.iv().end <= abs(2, 12) })
        assertTrue(r.add.groupBy { it.date }.values.all { d -> d.sumOf { it.durationMin } <= 240 })
        assertEquals(r, planner(busy).plan(listOf(PlanTask(1, abs(5, 23), 600, 2), PlanTask(2, abs(3, 12), 120, 1))))
    }

    @Test fun thieuGioBaoDung() {
        val r = planner(p = PlanPrefs(maxPerDay = 100)).plan(listOf(PlanTask(1, abs(2, 8), 500, 2)))
        assertEquals(500, r.add.sumOf { it.durationMin } + r.shortfall.getValue(1)); assertTrue(r.shortfall.getValue(1) >= 200)
    }

    @Test fun giuPhienKhoa() {
        val lock = WorkSession(9, 1, mon.plusDays(1), 600, 50, locked = true)
        val free = WorkSession(8, 1, mon.plusDays(1), 900, 50)
        val r = planner(old = listOf(lock, free)).plan(listOf(PlanTask(1, abs(5, 8), 150, 2)))
        assertTrue(r.remove.none { it.id == 9L } && r.move.none { it.from.id == 9L })
        assertEquals(100, r.add.sumOf { it.durationMin } + r.move.sumOf { it.to.durationMin })
        // áp dụng rồi xếp lại thì không đổi gì
        val done = listOf(lock) + r.move.map { it.to } + r.add.mapIndexed { i, s -> s.copy(id = 100L + i) }
        assertTrue(planner(old = done).plan(listOf(PlanTask(1, abs(5, 8), 150, 2))).empty)
    }

    @Test fun nguyCo() {
        val r = planner().risks(listOf(PlanTask(1, abs(1, 8), 600, 2), PlanTask(2, abs(20, 8), 600, 2)))
        assertEquals(Risk.LATE, r.getValue(1).risk); assertEquals(Risk.ON_TRACK, r.getValue(2).risk)
        assertEquals(listOf(50, 70), Planner.split(120)); assertEquals(listOf(50, 50, 30), Planner.split(130))
    }

    // ---- nhắc ----
    @Test fun nhacDungGio() {
        val s = Snapshot(cat,
            events = listOf(Event(1, "Họp", 1, startDate = mon, startMin = 14 * 60)),
            tasks = listOf(Task(5, "Nộp bài", 1, dueDate = mon.plusDays(3), dueMin = 17 * 60, reminderOffsets = listOf(10080, 4320, 1440, 180)), task(6, mon, slot = 20 * 60)))
        val w = ReminderCalculator.wanted(s, now, now.plusDays(14))
        assertEquals(listOf(mon.atMin(13 * 60 + 45)), w.filter { it.refType == RefType.EVENT }.map { it.fireAt })
        assertEquals(listOf(mon.atMin(17 * 60), mon.plusDays(2).atMin(17 * 60), mon.plusDays(3).atMin(14 * 60)), w.filter { it.type == AlarmType.DEADLINE }.map { it.fireAt })
        assertTrue(w.filter { it.type == AlarmType.DEADLINE }.drop(1).all { it.strict })
        assertTrue(w.any { it.refType == RefType.TASK && it.refId == 6L && it.fireAt == mon.atMin(19 * 60 + 45) })
        assertTrue(w.any { it.type == AlarmType.REVIEW && it.fireAt.toLocalDate() == mon })
        val done = s.copy(states = listOf(OccurrenceState(1, mon, OccState.DONE)), tasks = s.tasks.map { it.copy(status = ItemStatus.DONE) })
        assertTrue(ReminderCalculator.wanted(done, now, now.plusDays(1)).isEmpty())
    }

    @Test fun gopCungPhut() {
        val s = Snapshot(cat, (1L..3L).map { Event(it, "$it", 1, startDate = mon, startMin = 14 * 60) })
        val w = ReminderCalculator.wanted(s, mon.atMin(13 * 60), mon.atMin(14 * 60))
        assertEquals(3, w.size); assertEquals(1, ReminderCalculator.minutes(w).size)
        val many = Snapshot(cat, (0 until 300).map { Event(it + 1L, "$it", 1, startDate = mon.plusDays(1), startMin = 300 + it) })
        assertEquals(100, ReminderCalculator.minutes(ReminderCalculator.wanted(many, now, now.plusDays(14))).size)
    }

    @Test fun hanKhongGioBaoBuoiSang() {
        val s = Snapshot(cat, tasks = listOf(Task(1, "x", 1, dueDate = mon.plusDays(2), reminderOffsets = listOf(1440))))
        assertEquals(mon.plusDays(1).atMin(480), ReminderCalculator.wanted(s, now, now.plusDays(3)).first { it.type == AlarmType.DEADLINE }.fireAt)
    }

    // ---- tập trung ----
    private val min = 60_000L
    private fun c(m: Long, wall: Long = m * min, boot: Int = 1) = DeviceClock(wall, m * min, boot)
    private val f0 = FocusSession(1, categoryId = 1, title = "x", date = mon, startedAt = 0, resumedElapsed = 0, bootCount = 1)

    @Test fun tamDungNhieuLan() {
        var f = FocusTimer.pause(f0, c(10)); assertEquals(10 * min, FocusTimer.focused(f, c(30)))
        f = FocusTimer.resume(f, c(30)); f = FocusTimer.pause(f, c(35)); f = FocusTimer.resume(f, c(100))
        assertEquals(20 * min, FocusTimer.focused(f, c(105))); assertEquals(30 * min, FocusTimer.remaining(f, c(105)))
        assertEquals(20 * min, FocusTimer.focused(FocusTimer.checkpoint(f, c(102)), c(105)))
    }

    @Test fun doiGioHeThongKhongNhay() = assertEquals(FocusTimer.remaining(f0, c(10)), FocusTimer.remaining(f0, c(10, wall = 999_999_999)))

    @Test fun khoiDongLaiMay() {
        assertTrue(FocusTimer.rebooted(f0, c(5, boot = 2))); assertEquals(0L, FocusTimer.focused(f0, c(500, boot = 2)))
    }

    @Test fun ketThuc() {
        assertEquals(FocusStatus.COMPLETED, FocusTimer.finish(f0, c(51)).status); assertEquals(50 * min, FocusTimer.finish(f0, c(51)).focusedMs)
        val early = FocusTimer.finish(f0, c(12)); assertEquals(FocusStatus.ENDED_EARLY, early.status); assertTrue(Garden.planted(early))
        assertFalse(Garden.planted(FocusTimer.finish(f0, c(9))))
    }

    @Test fun giaiDoanCay() = assertEquals(
        listOf(GrowthStage.SEED, GrowthStage.SPROUT, GrowthStage.SPROUT, GrowthStage.SAPLING, GrowthStage.SAPLING, GrowthStage.BUD, GrowthStage.BUD, GrowthStage.BLOOM),
        listOf(9, 10, 34, 35, 74, 75, 99, 100).map { GrowthStage.of(it) })

    @Test fun khongDemHaiLan() {
        val s = listOf(WorkSession(3, 5, mon, 600, 50, SessionStatus.DONE), WorkSession(4, 5, mon, 700, 50, SessionStatus.DONE))
        val f = f0.copy(taskId = 5, sessionId = 3, focusedMs = 50 * min, status = FocusStatus.COMPLETED)
        assertEquals(50, Progress.doneMinutes(5, s.take(1), listOf(f))); assertEquals(100, Progress.doneMinutes(5, s, listOf(f)))
        assertEquals(120, Progress.doneMinutes(5, s, listOf(f, f.copy(id = 2, sessionId = null, focusedMs = 20 * min))))
    }

    @Test fun saoLuuGiuNguyen() {
        val s = Snapshot(cat, events = listOf(Event(1, "Họp", 1, startDate = mon, startMin = 1)), projects = listOf(Project(1, "P", 1, mon, mon)), tasks = listOf(task(1, mon, project = 1)))
        val json = vn.deadline.app.data.Backup.encode(s, 5)
        assertEquals(s.tasks, vn.deadline.app.data.Backup.decode(json).tasks)
        assertThrows(vn.deadline.app.data.BackupError::class.java) { vn.deadline.app.data.Backup.decode(json.take(80)) }
        assertThrows(vn.deadline.app.data.BackupError::class.java) { vn.deadline.app.data.Backup.decode(json.replace("\"projectId\":1", "\"projectId\":99")) }
    }
}
