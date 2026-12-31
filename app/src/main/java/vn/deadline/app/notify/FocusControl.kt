package vn.deadline.app.notify

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.deadline.app.audio.SoundPlayer
import vn.deadline.app.core.FocusMode
import vn.deadline.app.core.FocusSession
import vn.deadline.app.core.FocusStatus
import vn.deadline.app.core.FocusTimer
import vn.deadline.app.core.Fmt
import vn.deadline.app.core.Garden
import vn.deadline.app.data.Prefs
import vn.deadline.app.data.Repo
import java.time.LocalDate

/** Mỗi lúc chỉ một phiên chạy. Trạng thái ghi vào Room ở mọi bước để app đóng rồi mở vẫn tiếp đúng phút. */
class FocusControl(
    private val repo: Repo, private val prefs: Prefs, private val alarms: AlarmScheduler, private val notifier: Notifier, private val sound: SoundPlayer,
) {
    private val lock = Mutex()
    private suspend fun active() = repo.read().focus.lastOrNull { it.endedAt == null }
    private val threeHours = 3 * 3600_000L

    suspend fun start(base: FocusSession) = lock.withLock {
        if (active() != null) return@withLock
        cancelBreak()
        val c = repo.clock()
        val s = prefs.flow.first()
        val f = FocusTimer.resume(base.copy(id = 0, date = LocalDate.now(), startedAt = c.wall, focusedMs = 0, soundId = s.soundId), c)
        val id = repo.saveFocus(f)
        arm(f.copy(id = id))
        s.soundId?.let { sound.play(it) }
    }

    private fun arm(f: FocusSession) {
        val c = repo.clock()
        alarms.setFocusEnd(c.wall + if (f.mode == FocusMode.COUNTDOWN) FocusTimer.remaining(f, c) else threeHours)
        notifier.focusRunning(f, c)
    }

    suspend fun pause() = lock.withLock { active()?.let { pauseNow(it) } ?: Unit }

    private suspend fun pauseNow(f: FocusSession) {
        val p = FocusTimer.pause(f, repo.clock())
        repo.saveFocus(p)
        alarms.cancelFocusEnd()
        notifier.focusRunning(p, repo.clock())
        sound.pause()
    }

    suspend fun resume() = lock.withLock {
        val f = active() ?: return@withLock
        if (f.status != FocusStatus.PAUSED) return@withLock
        val r = FocusTimer.resume(f, repo.clock())
        repo.saveFocus(r)
        arm(r)
        prefs.flow.first().soundId?.let { sound.play(it) }
    }

    suspend fun checkpoint() = lock.withLock { active()?.let { f -> FocusTimer.checkpoint(f, repo.clock()).let { if (it != f) repo.saveFocus(it) } } ?: Unit }

    suspend fun stop() = lock.withLock { active()?.let { finish(it) } ?: Unit }

    private suspend fun finish(f: FocusSession): FocusSession {
        val done = FocusTimer.finish(f, repo.clock())
        repo.finishFocus(done)
        alarms.cancelFocusEnd()
        notifier.cancelFocus()
        sound.fadeOut()
        return done
    }

    suspend fun onAlarm() = lock.withLock {
        val f = active() ?: return@withLock
        if (f.status != FocusStatus.RUNNING) return@withLock
        if (f.mode == FocusMode.COUNT_UP) {
            notifier.focusEnd("Bạn vẫn đang tập trung chứ?", "Đồng hồ đếm tăng đã chạy ${Fmt.dur((FocusTimer.focused(f, repo.clock()) / 60_000).toInt())}.")
            return@withLock
        }
        val c = repo.clock()
        if (FocusTimer.remaining(f, c) > 1500) { arm(f); return@withLock } // giờ hệ thống bị đổi, đặt lại
        val done = finish(f)
        notifier.focusEnd("Hết giờ, cây đã nở hoa", "${done.title}: ${Fmt.dur((done.focusedMs / 60_000).toInt())}. Nghỉ một chút nhé.")
    }

    suspend fun startBreak(minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        prefs.update { it.copy(breakEndsAt = at) }
        alarms.setBreakEnd(at)
    }

    suspend fun cancelBreak() { prefs.update { it.copy(breakEndsAt = 0) }; alarms.cancelBreakEnd() }

    suspend fun onBreakEnd() {
        prefs.update { it.copy(breakEndsAt = 0) }
        notifier.focusEnd("Hết giờ nghỉ", "Bắt đầu phiên mới khi bạn sẵn sàng.")
    }

    /** Mở app hoặc máy vừa khởi động: phiên chạy từ lần bật máy trước chuyển sang tạm dừng, không tính giờ máy tắt. */
    suspend fun recover() = lock.withLock {
        val f = active() ?: return@withLock
        val c = repo.clock()
        when {
            FocusTimer.rebooted(f, c) -> pauseNow(f)
            f.status == FocusStatus.RUNNING && f.mode == FocusMode.COUNTDOWN && FocusTimer.remaining(f, c) == 0L -> finish(f)
            f.status == FocusStatus.RUNNING -> arm(f)
        }
    }

    companion object {
        /** Phiên vừa kết thúc mà chưa đủ 10 phút thì vẫn tính giờ nhưng không trồng cây. */
        fun summary(f: FocusSession) = if (Garden.planted(f)) "Đã trồng một cây" else "Đã tính giờ, chưa đủ 10 phút để trồng cây"
    }
}
