package vn.deadline.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.deadline.app.container
import vn.deadline.app.core.*
import vn.deadline.app.data.AlarmDao
import vn.deadline.app.data.AlarmState
import vn.deadline.app.data.Prefs
import vn.deadline.app.data.Repo
import vn.deadline.app.data.ScheduledAlarm
import vn.deadline.app.data.Snooze
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val MIN = 60_000L

fun LocalDateTime.epochMs() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun localTime(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

class AlarmScheduler(
    private val ctx: Context, private val dao: AlarmDao, private val repo: Repo, private val prefs: Prefs, private val notifier: Notifier,
) {
    private val am = ctx.getSystemService(AlarmManager::class.java)
    private val lock = Mutex()

    fun canExact() = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    /** Chạy lại bao nhiêu lần cũng không sinh trùng: khóa ổn định là phút cần báo. */
    suspend fun sync() = lock.withLock {
        val now = LocalDateTime.now()
        val nowMs = System.currentTimeMillis()
        val wanted = ReminderCalculator.wanted(repo.read(), now, now.plusDays(ReminderCalculator.HORIZON_DAYS), prefs.flow.first().reminders)
        val want = HashMap<Long, Pair<Boolean, String>>()
        val labels = wanted.groupBy { it.fireAt }
        for ((t, strict) in ReminderCalculator.minutes(wanted)) want[t.epochMs()] = strict to label(labels[t].orEmpty().map { it.title })
        for (s in dao.snoozes()) {
            val at = s.fireAt / MIN * MIN
            if (at > nowMs) want[at] = true to label(listOf(s.title) + listOfNotNull(want[at]?.second))
        }

        var missed = 0
        for (a in dao.pending()) {
            if (a.fireAt <= nowMs) {
                // Chừa 2 phút cho alarm vừa đến hạn và đang được giao.
                if (nowMs - a.fireAt > 2 * MIN) { dao.update(a.copy(state = AlarmState.MISSED)); missed++ }
            } else if (a.fireAt !in want) { am.cancel(intent(a.requestCode)); dao.del(a) }
        }
        for ((at, v) in want) {
            val key = "m:$at"
            val old = dao.byKey(key)
            if (old != null && old.state != AlarmState.PENDING) { if (old.fireAt > nowMs) dao.del(old) else continue }
            val row = ScheduledAlarm(old?.takeIf { it.state == AlarmState.PENDING }?.requestCode ?: 0, key, at, v.first, v.second)
            val code = if (row.requestCode != 0) { if (row != old) dao.update(row); row.requestCode } else dao.add(row).toInt()
            // Đặt lại kể cả khi đã có dòng: khởi động lại máy hoặc buộc dừng làm mất alarm của hệ thống.
            set(at, v.first, intent(code))
        }
        dao.prune(nowMs - 30L * 24 * 60 * MIN)
        if (missed > 0) notifier.missed(missed)
    }

    private fun label(t: List<String>) = t.firstOrNull().orEmpty() + if (t.size > 1) " và ${t.size - 1} nhắc khác" else ""

    private fun set(at: Long, strict: Boolean, pi: PendingIntent) {
        when {
            !canExact() -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            strict -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, notifier.open(5)), pi)
            else -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun intent(code: Int): PendingIntent = PendingIntent.getBroadcast(ctx, 1000 + code,
        Intent(ctx, AlarmReceiver::class.java).setAction("alarm").putExtra("code", code), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    suspend fun fire(code: Int) {
        val row = lock.withLock {
            val r = dao.byCode(code) ?: return
            if (r.state != AlarmState.PENDING) return
            dao.update(r.copy(state = AlarmState.FIRED, firedAt = System.currentTimeMillis()))
            r
        }
        val at = localTime(row.fireAt)
        val snap = repo.read()
        ReminderCalculator.wanted(snap, at.minusSeconds(1), at.plusSeconds(59), prefs.flow.first().reminders).forEach(notifier::show)
        for (s in dao.snoozes()) if (s.fireAt / MIN * MIN <= row.fireAt) {
            dao.del(s)
            if (alive(snap, s)) notifier.show(Wanted(at, s.type, s.refType, s.refId, s.refDate, s.title, if (s.type == AlarmType.TEST) "Thông báo chạy tốt. Xem độ trễ trong nhật ký." else "Nhắc lại"))
        }
        sync()
    }

    private fun alive(s: Snapshot, z: Snooze) = when (z.refType) {
        RefType.TASK -> s.task(z.refId)?.status == ItemStatus.OPEN
        RefType.PROJECT -> s.project(z.refId)?.status == ItemStatus.OPEN
        RefType.SESSION -> s.sessions.any { it.id == z.refId && it.status == SessionStatus.PLANNED }
        RefType.EVENT -> z.refDate != null && s.events.any { it.id == z.refId } && s.states.none { it.eventId == z.refId && it.date == z.refDate } &&
            s.exceptions.none { it.eventId == z.refId && it.originalDate == z.refDate && it.status == ExceptionStatus.CANCELLED }
        RefType.NONE -> true
    }

    suspend fun snooze(type: AlarmType, ref: RefType, id: Long, date: LocalDate?, title: String, minutes: Int) {
        // Làm tròn lên phút kế tiếp để không báo sớm.
        val at = (System.currentTimeMillis() + minutes * MIN + MIN - 1) / MIN * MIN
        dao.put(Snooze("$type:$ref:$id:$date", at, type, ref, id, date, title))
        sync()
    }

    val log = dao.log()

    // ---- tập trung: cần đúng giây nên đặt alarm riêng ----
    fun setFocusEnd(at: Long) = set(at, true, focusIntent(1, "focusEnd"))
    fun cancelFocusEnd() = am.cancel(focusIntent(1, "focusEnd"))
    fun setBreakEnd(at: Long) = set(at, true, focusIntent(2, "breakEnd"))
    fun cancelBreakEnd() = am.cancel(focusIntent(2, "breakEnd"))
    private fun focusIntent(code: Int, action: String) = PendingIntent.getBroadcast(ctx, code,
        Intent(ctx, AlarmReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** goAsync cho phép làm việc ngắn ngoài luồng chính trước khi máy ngủ lại. */
private fun BroadcastReceiver.async(ctx: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    ctx.container.scope.launch { try { block() } finally { pending.finish() } }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = async(ctx) {
        val c = ctx.container
        when (i.action) {
            "focusEnd" -> c.focus.onAlarm()
            "breakEnd" -> c.focus.onBreakEnd()
            else -> c.alarms.fire(i.getIntExtra("code", -1))
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = async(ctx) {
        val c = ctx.container
        i.getStringExtra("tag")?.let(c.notifier::cancel)
        val id = i.getLongExtra("id", 0)
        val ref = RefType.valueOf(i.getStringExtra("ref") ?: return@async)
        val date = i.getStringExtra("date")?.let(LocalDate::parse)
        when (i.action) {
            DONE -> when (ref) {
                RefType.EVENT -> date?.let { c.repo.setDone(ItemKind.EVENT, id, it, true) }
                RefType.TASK -> c.repo.setTaskDone(id, true)
                RefType.SESSION -> c.repo.setSession(id, SessionStatus.DONE)
                else -> {}
            }
            SNOOZE -> c.alarms.snooze(AlarmType.valueOf(i.getStringExtra("type") ?: return@async), ref, id, date, i.getStringExtra("title").orEmpty(), 10)
        }
    }

    companion object { const val DONE = "done"; const val SNOOZE = "snooze" }
}

/** Khởi động máy, đổi giờ hoặc múi giờ, cập nhật app. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")) return
        async(ctx) { ctx.container.focus.recover(); ctx.container.alarms.sync() }
    }
}

class DailySync(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { applicationContext.container.alarms.sync(); return Result.success() }

    companion object {
        fun enqueue(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("daily-sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailySync>(1, TimeUnit.DAYS).build())
        }
    }
}
