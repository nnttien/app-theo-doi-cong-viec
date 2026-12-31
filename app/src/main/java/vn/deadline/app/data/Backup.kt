package vn.deadline.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.deadline.app.core.*

object Defaults {
    val categories = listOf(
        Category(name = "Lịch học trên trường", colorKey = "school", keywords = "lên lớp,tiết,giảng đường,thi,kiểm tra", sortOrder = 0),
        Category(name = "Tự học", colorKey = "study", keywords = "học,ôn,đọc,luyện,tiếng anh,ielts", sortOrder = 1),
        Category(name = "Bài tập và dự án", colorKey = "project", keywords = "nộp,tiểu luận,bài tập,slide,thuyết trình,báo cáo,dự án,đồ án", sortOrder = 2),
        Category(name = "Công việc", colorKey = "work", keywords = "làm thêm,ca,họp,thực tập,phỏng vấn", sortOrder = 3),
        Category(name = "Sức khỏe", colorKey = "health", keywords = "ngủ,ăn,gym,chạy,tập,khám", sortOrder = 4),
        Category(name = "Cá nhân", colorKey = "personal", keywords = "gia đình,bạn,sinh nhật,đi chơi,dọn", sortOrder = 5),
    )
    val deadlineOffsets = listOf(10080, 4320, 1440, 180)
    val smallOffsets = listOf(60)
}

class BackupError(message: String) : Exception(message)

@Serializable
data class BackupFile(
    val app: String,
    val schemaVersion: Int,
    val exportedAt: Long,
    val categories: List<Category>,
    val events: List<Event>,
    val exceptions: List<EventException>,
    val states: List<OccurrenceState>,
    val projects: List<Project>,
    val tasks: List<Task>,
    val sessions: List<WorkSession>,
    val focus: List<FocusSession>,
    val memory: List<CategoryMemory>,
    val sounds: List<UserSound>,
)

object Backup {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(s: Snapshot, at: Long): String = json.encodeToString(BackupFile.serializer(),
        BackupFile("Deadline!", VERSION, at, s.categories, s.events, s.exceptions, s.states, s.projects, s.tasks, s.sessions,
            s.focus.filter { it.endedAt != null }, s.memory, s.sounds))

    /** Kiểm tra toàn bộ trước khi đụng vào dữ liệu hiện tại. */
    fun decode(text: String): BackupFile {
        val b = try { json.decodeFromString(BackupFile.serializer(), text) } catch (_: Exception) {
            throw BackupError("Không đọc được file này. Dữ liệu hiện tại không đổi.")
        }
        if (b.app != "Deadline!") throw BackupError("Đây không phải file sao lưu của Deadline!. Dữ liệu hiện tại không đổi.")
        if (b.schemaVersion > VERSION) throw BackupError("File này từ bản app mới hơn. Hãy cập nhật app rồi thử lại.")
        val cats = b.categories.mapTo(HashSet()) { it.id }
        val events = b.events.mapTo(HashSet()) { it.id }
        val tasks = b.tasks.mapTo(HashSet()) { it.id }
        val projects = b.projects.mapTo(HashSet()) { it.id }
        val ok = cats.isNotEmpty() && b.events.all { it.categoryId in cats && it.durationMin > 0 } &&
            b.projects.all { it.categoryId in cats } && b.tasks.all { it.categoryId in cats && (it.projectId == null || it.projectId in projects) } &&
            b.exceptions.all { it.eventId in events } && b.states.all { it.eventId in events } && b.sessions.all { it.taskId in tasks }
        if (!ok) throw BackupError("File sao lưu bị thiếu dữ liệu. Dữ liệu hiện tại không đổi.")
        return b
    }
}
