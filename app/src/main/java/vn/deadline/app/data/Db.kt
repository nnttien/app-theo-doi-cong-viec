package vn.deadline.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import vn.deadline.app.core.AlarmType
import vn.deadline.app.core.Category
import vn.deadline.app.core.CategoryMemory
import vn.deadline.app.core.Event
import vn.deadline.app.core.EventException
import vn.deadline.app.core.FocusSession
import vn.deadline.app.core.OccurrenceState
import vn.deadline.app.core.Project
import vn.deadline.app.core.RefType
import vn.deadline.app.core.Task
import vn.deadline.app.core.UserSound
import vn.deadline.app.core.WorkSession
import java.time.LocalDate

enum class AlarmState { PENDING, FIRED, MISSED }

/** Mỗi dòng là một phút cần báo. Nội dung đọc lại từ dữ liệu lúc nổ, nên việc đã xóa hoặc dời không báo nhầm. */
@Entity(tableName = "scheduled_alarm", indices = [Index(value = ["stableKey"], unique = true)])
data class ScheduledAlarm(
    @PrimaryKey(autoGenerate = true) val requestCode: Int = 0,
    val stableKey: String,
    val fireAt: Long,
    val strict: Boolean,
    val label: String,
    val state: AlarmState = AlarmState.PENDING,
    val firedAt: Long? = null,
)

@Entity(tableName = "snooze")
data class Snooze(
    @PrimaryKey val key: String,
    val fireAt: Long,
    val type: AlarmType,
    val refType: RefType,
    val refId: Long,
    val refDate: LocalDate?,
    val title: String,
)

class Converters {
    @TypeConverter fun date(v: Long?): LocalDate? = v?.let(LocalDate::ofEpochDay)
    @TypeConverter fun date(v: LocalDate?): Long? = v?.toEpochDay()
    @TypeConverter fun ints(v: String): List<Int> = v.split(',').mapNotNull { it.toIntOrNull() }
    @TypeConverter fun ints(v: List<Int>): String = v.joinToString(",")
}

@Dao
interface AppDao {
    @Query("SELECT * FROM category ORDER BY sortOrder, id") fun categories(): Flow<List<Category>>
    @Query("SELECT * FROM event") fun events(): Flow<List<Event>>
    @Query("SELECT * FROM event_exception") fun exceptions(): Flow<List<EventException>>
    @Query("SELECT * FROM occurrence_state") fun states(): Flow<List<OccurrenceState>>
    @Query("SELECT * FROM project ORDER BY dueDate, id") fun projects(): Flow<List<Project>>
    @Query("SELECT * FROM task") fun tasks(): Flow<List<Task>>
    @Query("SELECT * FROM session") fun sessions(): Flow<List<WorkSession>>
    @Query("SELECT * FROM focus_session ORDER BY startedAt") fun focus(): Flow<List<FocusSession>>
    @Query("SELECT * FROM category_memory") fun memory(): Flow<List<CategoryMemory>>
    @Query("SELECT * FROM user_sound ORDER BY id") fun sounds(): Flow<List<UserSound>>

    @Query("SELECT * FROM category ORDER BY sortOrder, id") suspend fun categoriesNow(): List<Category>
    @Query("SELECT * FROM event") suspend fun eventsNow(): List<Event>
    @Query("SELECT * FROM event_exception") suspend fun exceptionsNow(): List<EventException>
    @Query("SELECT * FROM occurrence_state") suspend fun statesNow(): List<OccurrenceState>
    @Query("SELECT * FROM project ORDER BY dueDate, id") suspend fun projectsNow(): List<Project>
    @Query("SELECT * FROM task") suspend fun tasksNow(): List<Task>
    @Query("SELECT * FROM session") suspend fun sessionsNow(): List<WorkSession>
    @Query("SELECT * FROM focus_session ORDER BY startedAt") suspend fun focusNow(): List<FocusSession>
    @Query("SELECT * FROM category_memory") suspend fun memoryNow(): List<CategoryMemory>
    @Query("SELECT * FROM user_sound ORDER BY id") suspend fun soundsNow(): List<UserSound>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: Category): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: Event): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: EventException): Long
    @Upsert suspend fun put(x: OccurrenceState)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: Project): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: Task): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: WorkSession): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: FocusSession): Long
    @Upsert suspend fun put(x: CategoryMemory)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: UserSound): Long

    @Delete suspend fun del(x: Event)
    @Delete suspend fun del(x: Task)
    @Delete suspend fun del(x: Project)
    @Delete suspend fun del(x: WorkSession)
    @Delete suspend fun del(x: UserSound)

    @Query("DELETE FROM event_exception WHERE eventId = :id") suspend fun delExceptions(id: Long)
    @Query("DELETE FROM event_exception WHERE eventId = :id AND originalDate >= :from") suspend fun delExceptionsFrom(id: Long, from: LocalDate)
    @Query("DELETE FROM event_exception WHERE eventId = :id AND originalDate = :date") suspend fun delException(id: Long, date: LocalDate)
    @Query("DELETE FROM occurrence_state WHERE eventId = :id") suspend fun delStates(id: Long)
    @Query("DELETE FROM occurrence_state WHERE eventId = :id AND date = :date") suspend fun delState(id: Long, date: LocalDate)
    @Query("DELETE FROM session WHERE taskId = :id") suspend fun delSessions(id: Long)
    @Query("DELETE FROM session WHERE taskId = :id AND status = 'PLANNED'") suspend fun delPlanned(id: Long)

    @Query("DELETE FROM category") suspend fun clearCategories()
    @Query("DELETE FROM event") suspend fun clearEvents()
    @Query("DELETE FROM event_exception") suspend fun clearExceptions()
    @Query("DELETE FROM occurrence_state") suspend fun clearStates()
    @Query("DELETE FROM project") suspend fun clearProjects()
    @Query("DELETE FROM task") suspend fun clearTasks()
    @Query("DELETE FROM session") suspend fun clearSessions()
    @Query("DELETE FROM focus_session") suspend fun clearFocus()
    @Query("DELETE FROM category_memory") suspend fun clearMemory()
    @Query("DELETE FROM user_sound") suspend fun clearSounds()
}

@Dao
interface AlarmDao {
    @Query("SELECT * FROM scheduled_alarm WHERE state = 'PENDING'") suspend fun pending(): List<ScheduledAlarm>
    @Query("SELECT * FROM scheduled_alarm WHERE requestCode = :code") suspend fun byCode(code: Int): ScheduledAlarm?
    @Query("SELECT * FROM scheduled_alarm WHERE stableKey = :key") suspend fun byKey(key: String): ScheduledAlarm?
    @Query("SELECT * FROM scheduled_alarm WHERE state != 'PENDING' ORDER BY fireAt DESC LIMIT 20") fun log(): Flow<List<ScheduledAlarm>>
    @Insert suspend fun add(x: ScheduledAlarm): Long
    @Update suspend fun update(x: ScheduledAlarm)
    @Delete suspend fun del(x: ScheduledAlarm)
    @Query("DELETE FROM scheduled_alarm WHERE state != 'PENDING' AND fireAt < :before") suspend fun prune(before: Long)
    @Query("SELECT * FROM snooze") suspend fun snoozes(): List<Snooze>
    @Upsert suspend fun put(x: Snooze)
    @Delete suspend fun del(x: Snooze)
}

@Database(
    entities = [Category::class, Event::class, EventException::class, OccurrenceState::class, Project::class, Task::class, WorkSession::class,
        FocusSession::class, UserSound::class, CategoryMemory::class, ScheduledAlarm::class, Snooze::class],
    version = 1,
)
@TypeConverters(Converters::class)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
    abstract fun alarms(): AlarmDao
}
