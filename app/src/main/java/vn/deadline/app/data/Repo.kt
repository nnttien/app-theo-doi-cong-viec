package vn.deadline.app.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings as SysSettings
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.deadline.app.core.*
import vn.deadline.app.notify.AlarmScheduler
import java.time.LocalDate

enum class Scope { THIS, FOLLOWING, ALL }

/** Mọi đường ghi dữ liệu lịch đi qua [write], xong là gọi AlarmScheduler.sync(). */
class Repo(private val ctx: Context, private val db: AppDb, private val appScope: CoroutineScope) {
    private val dao = db.dao()
    lateinit var alarms: AlarmScheduler

    @Suppress("UNCHECKED_CAST")
    private val live: Flow<Snapshot> = combine(
        listOf(dao.categories(), dao.events(), dao.exceptions(), dao.states(), dao.projects(), dao.tasks(), dao.sessions(), dao.focus(), dao.memory(), dao.sounds()),
    ) { a ->
        Snapshot(a[0] as List<Category>, a[1] as List<Event>, a[2] as List<EventException>, a[3] as List<OccurrenceState>, a[4] as List<Project>,
            a[5] as List<Task>, a[6] as List<WorkSession>, a[7] as List<FocusSession>, a[8] as List<CategoryMemory>, a[9] as List<UserSound>, true)
    }
    val snapshot = live.stateIn(appScope, SharingStarted.Eagerly, Snapshot())

    /** Đọc thẳng từ đĩa, dùng trong receiver khi app vừa được đánh thức. */
    suspend fun read() = Snapshot(dao.categoriesNow(), dao.eventsNow(), dao.exceptionsNow(), dao.statesNow(), dao.projectsNow(), dao.tasksNow(), dao.sessionsNow(), dao.focusNow(), dao.memoryNow(), dao.soundsNow(), true)

    private suspend fun <T> write(block: suspend () -> T): T = db.withTransaction { block() }.also { alarms.sync() }

    suspend fun seed() {
        if (dao.categoriesNow().isEmpty()) db.withTransaction { Defaults.categories.forEach { dao.put(it) } }
    }

    fun clock() = DeviceClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(), SysSettings.Global.getInt(ctx.contentResolver, SysSettings.Global.BOOT_COUNT, 0))

    // ---- lưu từ câu nhập ----
    data class Saved(val events: List<Long> = emptyList(), val tasks: List<Long> = emptyList())

    suspend fun saveDraft(d: Draft, categoryId: Long, offsets: List<Int>, raw: String, remember: Boolean): Saved = write {
        val now = System.currentTimeMillis()
        if (remember) dao.put(CategoryMemory(NormText.key(d.title), categoryId))
        if (d.isTask) Saved(tasks = d.dates.map {
            dao.put(Task(title = d.title, categoryId = categoryId, track = d.track, dueDate = it, dueMin = if (d.track == Track.WEEK) null else d.startMin,
                estimateMin = d.estimateMin, reminderOffsets = if (d.track == Track.WEEK) emptyList() else offsets, rawInput = raw, createdAt = now))
        }) else Saved(events = d.dates.map {
            dao.put(Event(title = d.title, categoryId = categoryId, kind = d.kind, startDate = it, startMin = d.startMin, durationMin = d.durationMin,
                allDay = d.allDay, freq = d.freq, byDays = d.byDays, untilDate = d.until, reminderOffsets = if (d.allDay || d.kind == EventKind.ROUTINE) emptyList() else offsets,
                rawInput = raw, createdAt = now, updatedAt = now))
        })
    }

    suspend fun undo(s: Saved) = write {
        val snap = read()
        s.events.forEach { id -> snap.events.find { it.id == id }?.let { removeEvent(it) } }
        s.tasks.forEach { id -> snap.task(id)?.let { removeTask(it) } }
    }

    // ---- event ----
    private suspend fun removeEvent(e: Event) { dao.del(e); dao.delExceptions(e.id); dao.delStates(e.id) }
    private suspend fun removeTask(t: Task) { dao.del(t); dao.delSessions(t.id) }

    suspend fun addEvent(e: Event) = write { dao.put(e.copy(createdAt = System.currentTimeMillis())) }

    suspend fun deleteEvent(e: Event, date: LocalDate, scope: Scope): Unit = write {
        when {
            e.freq == Freq.NONE || scope == Scope.ALL || (scope == Scope.FOLLOWING && date <= e.startDate) -> removeEvent(e)
            scope == Scope.THIS -> { dao.delException(e.id, date); dao.put(EventException(eventId = e.id, originalDate = date, status = ExceptionStatus.CANCELLED)) }
            else -> cutBefore(e, date)
        }
    }

    private suspend fun cutBefore(e: Event, date: LocalDate) {
        dao.put(e.copy(untilDate = date.minusDays(1), updatedAt = System.currentTimeMillis()))
        dao.delExceptionsFrom(e.id, date)
    }

    /** [edited] mang ngày mới ở startDate. Dời một buổi chỉ ghi ngoại lệ, không đổi cả chuỗi. */
    suspend fun updateEvent(old: Event, date: LocalDate, edited: Event, scope: Scope): Unit = write {
        val now = System.currentTimeMillis()
        val sameContent = edited.title == old.title && edited.categoryId == old.categoryId && edited.note == old.note &&
            edited.reminderOffsets == old.reminderOffsets && edited.allDay == old.allDay && edited.freq == old.freq
        when {
            old.freq == Freq.NONE -> dao.put(edited.copy(id = old.id, updatedAt = now))
            scope == Scope.THIS -> {
                dao.delException(old.id, date)
                if (sameContent) dao.put(EventException(eventId = old.id, originalDate = date, status = ExceptionStatus.MOVED,
                    newDate = edited.startDate, newStartMin = edited.startMin, newDurationMin = edited.durationMin))
                else {
                    dao.put(EventException(eventId = old.id, originalDate = date, status = ExceptionStatus.CANCELLED))
                    dao.put(edited.copy(id = 0, freq = Freq.NONE, byDays = 0, untilDate = null, createdAt = now, updatedAt = now))
                }
            }
            scope == Scope.ALL || date <= old.startDate -> {
                val shift = edited.startDate.toEpochDay() - date.toEpochDay()
                val start = old.startDate.plusDays(shift)
                dao.put(edited.copy(id = old.id, startDate = start, byDays = shiftDays(old, edited, shift), updatedAt = now))
            }
            else -> {
                val shift = edited.startDate.toEpochDay() - date.toEpochDay()
                cutBefore(old, date)
                dao.put(edited.copy(id = 0, byDays = shiftDays(old, edited, shift), createdAt = now, updatedAt = now))
            }
        }
    }

    /** Kéo chuỗi hằng tuần sang thứ khác thì các thứ dời theo. */
    private fun shiftDays(old: Event, edited: Event, shift: Long): Int {
        if (edited.freq != Freq.WEEKLY) return 0
        if (edited.byDays != old.byDays || shift == 0L) return edited.byDays
        val k = Math.floorMod(shift, 7L).toInt()
        return ((edited.byDays shl k) or (edited.byDays shr (7 - k))) and 127
    }

    // ---- đánh dấu ----
    suspend fun setDone(kind: ItemKind, id: Long, date: LocalDate, done: Boolean) = when (kind) {
        ItemKind.EVENT -> write { if (done) dao.put(OccurrenceState(id, date, OccState.DONE)) else dao.delState(id, date) }
        ItemKind.SESSION -> setSession(id, if (done) SessionStatus.DONE else SessionStatus.PLANNED)
        ItemKind.TASK -> setTaskDone(id, done)
    }

    suspend fun setSession(id: Long, st: SessionStatus): Unit = write { read().sessions.find { it.id == id }?.let { dao.put(it.copy(status = st)) } }

    suspend fun setTaskDone(id: Long, done: Boolean): Unit = write {
        read().task(id)?.let {
            dao.put(it.copy(status = if (done) ItemStatus.DONE else ItemStatus.OPEN, doneAt = if (done) System.currentTimeMillis() else null))
            if (done) dao.delPlanned(id)
        }
    }

    // ---- task, dự án ----
    suspend fun saveTask(t: Task): Long = write { dao.put(if (t.createdAt == 0L) t.copy(createdAt = System.currentTimeMillis()) else t).let { if (t.id != 0L) t.id else it } }
    suspend fun deleteTask(t: Task) = write { removeTask(t) }
    suspend fun restoreTask(t: Task, s: List<WorkSession>): Unit = write { dao.put(t); s.forEach { dao.put(it) } }
    suspend fun saveProject(p: Project): Long = write { dao.put(if (p.createdAt == 0L) p.copy(createdAt = System.currentTimeMillis()) else p).let { if (p.id != 0L) p.id else it } }
    suspend fun deleteProject(p: Project): Unit = write {
        read().tasks.filter { it.projectId == p.id }.forEach { removeTask(it) }
        dao.del(p)
    }

    // ---- phiên ----
    suspend fun saveSession(s: WorkSession) = write { dao.put(s) }
    suspend fun deleteSession(s: WorkSession) = write { dao.del(s) }
    suspend fun apply(p: PlanProposal): Unit = write {
        p.remove.forEach { dao.del(it) }
        p.move.forEach { dao.put(it.to) }
        p.add.forEach { dao.put(it) }
    }

    // ---- khác ----
    suspend fun saveCategory(c: Category) = write { dao.put(c) }
    suspend fun saveFocus(f: FocusSession): Long = write { dao.put(f) }
    suspend fun finishFocus(f: FocusSession): Unit = write {
        dao.put(f)
        if (f.status == FocusStatus.COMPLETED) f.sessionId?.let { id -> read().sessions.find { it.id == id }?.let { dao.put(it.copy(status = SessionStatus.DONE)) } }
    }
    suspend fun addSound(s: UserSound) = dao.put(s)
    suspend fun deleteSound(s: UserSound) = dao.del(s)

    suspend fun restore(b: BackupFile): Unit = write {
        dao.clearCategories(); dao.clearEvents(); dao.clearExceptions(); dao.clearStates(); dao.clearProjects(); dao.clearTasks()
        dao.clearSessions(); dao.clearFocus(); dao.clearMemory(); dao.clearSounds()
        b.categories.forEach { dao.put(it) }; b.events.forEach { dao.put(it) }; b.exceptions.forEach { dao.put(it) }; b.states.forEach { dao.put(it) }
        b.projects.forEach { dao.put(it) }; b.tasks.forEach { dao.put(it) }; b.sessions.forEach { dao.put(it) }; b.focus.forEach { dao.put(it) }
        b.memory.forEach { dao.put(it) }; b.sounds.forEach { dao.put(it) }
    }

    fun launch(block: suspend () -> Unit) = appScope.launch { block() }
}
