package vn.deadline.app.core

/** Ba đồng hồ của máy tại một thời điểm. elapsed không nhảy khi người dùng đổi giờ. */
data class DeviceClock(val wall: Long, val elapsed: Long, val boot: Int)

object FocusTimer {
    fun focused(s: FocusSession, c: DeviceClock): Long =
        if (s.status == FocusStatus.RUNNING && s.bootCount == c.boot) s.focusedMs + (c.elapsed - s.resumedElapsed).coerceAtLeast(0)
        else s.focusedMs

    fun remaining(s: FocusSession, c: DeviceClock): Long =
        ((s.plannedMin ?: 0) * 60_000L - focused(s, c)).coerceAtLeast(0)

    fun rebooted(s: FocusSession, c: DeviceClock) = s.status == FocusStatus.RUNNING && s.bootCount != c.boot

    fun pause(s: FocusSession, c: DeviceClock) = s.copy(focusedMs = focused(s, c), status = FocusStatus.PAUSED)

    fun resume(s: FocusSession, c: DeviceClock) =
        s.copy(status = FocusStatus.RUNNING, resumedElapsed = c.elapsed, bootCount = c.boot)

    /** Ghi lại số phút đã đếm mà không dừng, để khởi động lại máy cũng không mất. */
    fun checkpoint(s: FocusSession, c: DeviceClock) =
        if (s.status == FocusStatus.RUNNING && s.bootCount == c.boot) s.copy(focusedMs = focused(s, c), resumedElapsed = c.elapsed) else s

    fun finish(s: FocusSession, c: DeviceClock): FocusSession {
        val planned = s.plannedMin?.times(60_000L)
        val ms = focused(s, c)
        val full = if (s.mode == FocusMode.COUNTDOWN) planned != null && ms >= planned - 500 else ms >= 25 * 60_000L
        return s.copy(
            focusedMs = if (full && s.mode == FocusMode.COUNTDOWN && planned != null) planned else ms,
            status = if (full) FocusStatus.COMPLETED else FocusStatus.ENDED_EARLY, endedAt = c.wall,
        )
    }
}

enum class GrowthStage { SEED, SPROUT, SAPLING, BUD, BLOOM;
    companion object {
        fun of(percent: Int) = when {
            percent >= 100 -> BLOOM
            percent >= 75 -> BUD
            percent >= 35 -> SAPLING
            percent >= 10 -> SPROUT
            else -> SEED
        }

        /** Đếm tăng lấy mốc 25 phút cho bông đầu tiên. */
        fun of(s: FocusSession, focusedMs: Long): GrowthStage {
            val target = (if (s.mode == FocusMode.COUNT_UP) 25 else s.plannedMin ?: 25) * 60_000L
            return of((focusedMs * 100 / target).toInt())
        }
    }
}

object Garden {
    fun planted(s: FocusSession) = s.status == FocusStatus.COMPLETED || (s.status == FocusStatus.ENDED_EARLY && s.focusedMs >= 10 * 60_000L)
    fun big(s: FocusSession) = s.focusedMs >= 50 * 60_000L
}

object Progress {
    private fun List<FocusSession>.min() = (sumOf { it.focusedMs } / 60_000L).toInt()

    /** Phút đã làm của task. Phiên có giờ tập trung thật thì lấy giờ thật, không cộng thêm thời lượng phiên. */
    fun doneMinutes(taskId: Long, sessions: List<WorkSession>, focus: List<FocusSession>): Int {
        val f = focus.filter { it.taskId == taskId }
        val bySession = f.filter { it.sessionId != null }.groupBy { it.sessionId }
        val own = sessions.filter { it.taskId == taskId }
        val fromSessions = own.sumOf { s ->
            bySession[s.id]?.min() ?: if (s.status == SessionStatus.DONE) s.durationMin else 0
        }
        val ids = own.mapTo(HashSet()) { it.id }
        return fromSessions + f.filter { it.sessionId == null || it.sessionId !in ids }.min()
    }
}
