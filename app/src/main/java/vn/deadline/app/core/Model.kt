@file:UseSerializers(LocalDateSerializer::class)

package vn.deadline.app.core

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Giờ trong ngày luôn là số phút tính từ 0:00, ngày là ngày địa phương: đổi múi giờ thì 21:00 vẫn là 21:00. */
object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

enum class EventKind { FIXED, ROUTINE }
enum class Freq { NONE, DAILY, WEEKLY }
enum class ExceptionStatus { CANCELLED, MOVED }
enum class OccState { DONE, SKIPPED }
enum class ItemStatus { OPEN, DONE, DROPPED }
enum class SessionStatus { PLANNED, DONE, MISSED }
enum class FocusMode { COUNTDOWN, COUNT_UP }
enum class FocusStatus { RUNNING, PAUSED, COMPLETED, ENDED_EARLY }

/** DEADLINE: việc có hạn riêng. DAY: việc nhỏ trong ngày. WEEK: việc làm lúc nào cũng được trong tuần. */
enum class Track { DEADLINE, DAY, WEEK }

@Serializable
@Entity(tableName = "category")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String,
    val keywords: String = "",
    val weeklyGoalMin: Int? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
)

@Serializable
@Entity(tableName = "event", indices = [Index("startDate")])
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val categoryId: Long,
    val kind: EventKind = EventKind.FIXED,
    val startDate: LocalDate,
    val startMin: Int? = null,
    val durationMin: Int = 60,
    val allDay: Boolean = false,
    val freq: Freq = Freq.NONE,
    /** bit 0 = thứ Hai ... bit 6 = Chủ nhật */
    val byDays: Int = 0,
    val untilDate: LocalDate? = null,
    val reminderOffsets: List<Int> = listOf(15),
    val note: String = "",
    val rawInput: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
@Entity(tableName = "event_exception", indices = [Index(value = ["eventId", "originalDate"], unique = true)])
data class EventException(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val originalDate: LocalDate,
    val status: ExceptionStatus,
    val newDate: LocalDate? = null,
    val newStartMin: Int? = null,
    val newDurationMin: Int? = null,
)

@Serializable
@Entity(tableName = "occurrence_state", primaryKeys = ["eventId", "date"])
data class OccurrenceState(val eventId: Long, val date: LocalDate, val state: OccState)

@Serializable
@Entity(tableName = "project")
data class Project(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val categoryId: Long,
    val startDate: LocalDate,
    val dueDate: LocalDate,
    val note: String = "",
    val status: ItemStatus = ItemStatus.OPEN,
    val createdAt: Long = 0,
)

/** Hạn (dueDate, dueMin) luôn có ngày. Khung giờ (slot...) là tùy chọn, không có thì việc nằm ở "Không có khung giờ". */
@Serializable
@Entity(tableName = "task", indices = [Index("dueDate"), Index("projectId")])
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val categoryId: Long,
    val projectId: Long? = null,
    val track: Track = Track.DEADLINE,
    val dueDate: LocalDate,
    val dueMin: Int? = null,
    val slotDate: LocalDate? = null,
    val slotMin: Int? = null,
    val slotLen: Int? = null,
    val estimateMin: Int? = null,
    val priority: Int = 2,
    val minSessionMin: Int = 25,
    val status: ItemStatus = ItemStatus.OPEN,
    val doneAt: Long? = null,
    val reminderOffsets: List<Int> = emptyList(),
    val note: String = "",
    val rawInput: String = "",
    val createdAt: Long = 0,
) {
    val hasSlot get() = slotDate != null && slotMin != null
    val dueAt: LocalDateTime get() = dueDate.atMin(dueMin ?: END_OF_DAY)
}

@Serializable
@Entity(tableName = "session", indices = [Index("taskId"), Index("date")])
data class WorkSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val date: LocalDate,
    val startMin: Int,
    val durationMin: Int,
    val status: SessionStatus = SessionStatus.PLANNED,
    val locked: Boolean = false,
)

@Serializable
@Entity(tableName = "focus_session")
data class FocusSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long? = null,
    val sessionId: Long? = null,
    val eventId: Long? = null,
    val categoryId: Long,
    val title: String,
    /** Ngày bắt đầu: phiên qua nửa đêm vẫn tính cho ngày này. */
    val date: LocalDate,
    val startedAt: Long,
    val endedAt: Long? = null,
    val mode: FocusMode = FocusMode.COUNTDOWN,
    val plannedMin: Int? = 50,
    val focusedMs: Long = 0,
    val status: FocusStatus = FocusStatus.RUNNING,
    val soundId: String? = null,
    val resumedElapsed: Long = 0,
    val bootCount: Int = 0,
)

@Serializable
@Entity(tableName = "user_sound")
data class UserSound(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fileName: String,
    val durationMs: Long,
    val addedAt: Long,
)

@Serializable
@Entity(tableName = "category_memory")
data class CategoryMemory(@PrimaryKey val titleKey: String, val categoryId: Long)

const val END_OF_DAY = 1439

fun LocalDate.atMin(min: Int): LocalDateTime = atStartOfDay().plusMinutes(min.toLong())
val LocalDateTime.minuteOfDay get() = hour * 60 + minute
val LocalDate.monday: LocalDate get() = minusDays((dayOfWeek.value - 1).toLong())
fun dayBit(d: DayOfWeek) = 1 shl (d.value - 1)

/** Phút tuyệt đối, dùng để so khoảng thời gian qua nửa đêm. */
fun absMin(date: LocalDate, min: Int): Long = date.toEpochDay() * 1440 + min

data class Snapshot(
    val categories: List<Category> = emptyList(),
    val events: List<Event> = emptyList(),
    val exceptions: List<EventException> = emptyList(),
    val states: List<OccurrenceState> = emptyList(),
    val projects: List<Project> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val sessions: List<WorkSession> = emptyList(),
    val focus: List<FocusSession> = emptyList(),
    val memory: List<CategoryMemory> = emptyList(),
    val sounds: List<UserSound> = emptyList(),
    val loaded: Boolean = false,
) {
    private val catById by lazy { categories.associateBy { it.id } }
    private val taskById by lazy { tasks.associateBy { it.id } }
    private val projectById by lazy { projects.associateBy { it.id } }
    fun category(id: Long) = catById[id]
    fun task(id: Long) = taskById[id]
    fun project(id: Long?) = id?.let { projectById[it] }
}
