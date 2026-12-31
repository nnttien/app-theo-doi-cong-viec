package vn.deadline.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.deadline.app.AppContainer
import vn.deadline.app.core.*
import vn.deadline.app.data.Settings
import java.time.LocalDate

sealed interface Page {
    data object Settings : Page
    data object Health : Page
    data object Focus : Page
    data class ProjectDetail(val id: Long) : Page
}

sealed interface SheetKind {
    data class QuickAdd(val text: String = "") : SheetKind
    /** event.startDate là ngày đang hiện, date là ngày gốc của buổi trong chuỗi. */
    data class EventEdit(val event: Event, val date: LocalDate) : SheetKind
    data class TaskEdit(val task: Task) : SheetKind
    data class ProjectEdit(val project: Project) : SheetKind
    data class SessionEdit(val id: Long) : SheetKind
    data object Plan : SheetKind
    data class FocusSetup(val taskId: Long? = null, val sessionId: Long? = null, val eventId: Long? = null, val title: String = "Tập trung", val categoryId: Long? = null) : SheetKind
    data object Sounds : SheetKind
}

data class Notice(val text: String, val action: String? = null, val onAction: suspend () -> Unit = {})

class AppVm(val c: AppContainer) : ViewModel() {
    val repo = c.repo
    val snap = repo.snapshot
    val settings = c.prefs.flow.stateIn(viewModelScope, SharingStarted.Eagerly, null as Settings?)

    var tab by mutableStateOf(0)
    var board by mutableStateOf(0)
    var pages by mutableStateOf(listOf<Page>())
    var sheet by mutableStateOf<SheetKind?>(null)
    var notice by mutableStateOf<Notice?>(null)

    fun open(p: Page) { if (pages.lastOrNull() != p) pages = pages + p }
    fun back() { pages = pages.dropLast(1) }

    /** Lưu lỗi thì nói rõ, không báo thành công giả. */
    fun run(done: String? = null, undo: (suspend () -> Unit)? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                if (done != null) notice = Notice(done, undo?.let { "Hoàn tác" }) { undo?.invoke() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { notice = Notice("Chưa lưu được. Thử lại") }
        }
    }

    fun set(f: (Settings) -> Settings) = run { c.prefs.update(f); c.alarms.sync() }

    fun toggle(i: AgendaItem, done: Boolean = !i.done) =
        run(if (done) "Đã xong: ${i.title}" else null, { repo.setDone(i.kind, i.refId, i.originalDate, !done) }) { repo.setDone(i.kind, i.refId, i.originalDate, done) }

    fun toggle(t: Task) {
        val done = t.status != ItemStatus.DONE
        val planned = snap.value.sessions.filter { it.taskId == t.id }
        run(if (done) "Đã xong: ${t.title}" else null, { repo.restoreTask(t, planned) }) { repo.setTaskDone(t.id, done) }
    }

    fun open(i: AgendaItem) {
        val s = snap.value
        sheet = when (i.kind) {
            ItemKind.EVENT -> s.events.find { it.id == i.refId }?.let { SheetKind.EventEdit(it.copy(startDate = i.date, startMin = i.startMin, durationMin = i.durationMin), i.originalDate) }
            ItemKind.TASK -> s.task(i.refId)?.let { SheetKind.TaskEdit(it) }
            ItemKind.SESSION -> SheetKind.SessionEdit(i.refId)
        }
    }

    fun focusOn(i: AgendaItem) {
        val s = snap.value
        val task = if (i.kind == ItemKind.SESSION) s.sessions.find { it.id == i.refId }?.taskId else if (i.kind == ItemKind.TASK) i.refId else null
        sheet = SheetKind.FocusSetup(task, i.refId.takeIf { i.kind == ItemKind.SESSION }, i.refId.takeIf { i.kind == ItemKind.EVENT }, i.title, i.categoryId)
    }

    /** Việc nhỏ mới, đã điền sẵn theo nơi bấm nút. */
    fun newTask(track: Track, date: LocalDate, project: Project? = null): Task {
        val cats = snap.value.categories
        val cat = project?.categoryId ?: (cats.find { it.colorKey == "personal" } ?: cats.firstOrNull())?.id ?: 0
        return Task(title = "", categoryId = cat, projectId = project?.id, track = track, dueDate = if (track == Track.WEEK) date.monday.plusDays(6) else date,
            reminderOffsets = if (project != null || track == Track.DEADLINE) listOf(1440) else emptyList())
    }

    fun riskOf(s: Snapshot, st: Settings, now: java.time.LocalDateTime) = Planner.of(s, now, st.plan).risks(Planner.planTasks(s))
}
