package vn.deadline.app

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.deadline.app.core.*
import vn.deadline.app.data.AlarmState
import vn.deadline.app.data.Backup
import vn.deadline.app.data.Defaults
import vn.deadline.app.data.Scope
import vn.deadline.app.ui.MainActivity
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val c get() = ctx.container
    private val today: LocalDate = LocalDate.now()
    private var act: ActivityScenario<MainActivity>? = null

    @Before fun clean() = runBlocking {
        ins.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        c.focus.stop()
        c.db.withTransaction {
            c.db.dao().run {
                clearEvents(); clearExceptions(); clearStates(); clearProjects(); clearTasks(); clearSessions(); clearFocus(); clearMemory(); clearCategories()
                Defaults.categories.forEachIndexed { i, x -> put(x.copy(id = i + 1L)) }
            }
        }
        c.prefs.update { vn.deadline.app.data.Settings(onboarded = true, installedAt = System.currentTimeMillis()) }
    }

    @After fun close() { act?.close() }
    private fun launch() { act = ActivityScenario.launch(MainActivity::class.java); rule.waitForIdle() }
    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(700)
        val dir = File(ctx.getExternalFilesDir(null), "anh").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun waitText(t: String, sub: Boolean = false) = rule.waitUntil(15_000) { rule.onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty() }
    private fun tab(t: String) { rule.onAllNodesWithText(t).filterToOne(hasClickAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected)).performClick(); rule.waitForIdle() }
    private fun snap() = runBlocking { c.repo.read() }

    @Test fun goCauLuuBonBuoiRoiHoanTac() {
        launch()
        waitText("Hôm nay trống")
        rule.onNodeWithText("Thêm việc bằng một câu").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cau").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("cau").performTextInput("học tiếng anh từ 21h-22h, từ ngày 6/1 -> 9/1")
        waitText("Lưu 4 buổi")
        shot("03-nhap-cau")
        rule.onNodeWithTag("luu").performScrollTo().performClick()
        waitText("Đã lưu 4 buổi")
        val e = snap().events.single()
        assertEquals(4, OccurrenceExpander.count(e.freq, e.byDays, e.startDate, e.untilDate)); assertEquals(1260, e.startMin)
        rule.onNodeWithText("Hoàn tác").performClick()
        rule.waitUntil(5_000) { snap().events.isEmpty() }
    }

    @Test fun taoDuAnVaViecNhoKhongCanKhungGio() {
        launch()
        tab("Deadline"); rule.onNodeWithText("Dự án").performClick()
        rule.onNodeWithText("Tạo dự án").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("tenDuAn").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tenDuAn").performTextInput("Đồ án web")
        rule.onNodeWithTag("luuDuAn").performScrollTo().performClick()
        waitText("Thêm việc nhỏ vào dự án")
        rule.onNodeWithText("Thêm việc nhỏ vào dự án").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("ten").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("ten").performTextInput("Vẽ sơ đồ dữ liệu")
        shot("09-viec-nho")
        rule.onNodeWithTag("luuViec").performScrollTo().performClick()
        waitText("Vẽ sơ đồ dữ liệu")
        val s = snap()
        val t = s.tasks.single()
        assertEquals(s.projects.single().id, t.projectId); assertFalse(t.hasSlot); assertEquals(today, t.dueDate)
        assertEquals(today.plusDays(30), s.projects.single().dueDate)
        rule.onNodeWithContentDescription("Đánh dấu xong: Vẽ sơ đồ dữ liệu").performClick()
        rule.waitUntil(5_000) { snap().tasks.single().status == ItemStatus.DONE }
    }

    @Test fun suaXoaChuoiVaSaoLuu() = runBlocking {
        val r = c.repo
        val mon = today.monday.plusWeeks(1)
        r.addEvent(Event(title = "Giải tích", categoryId = 1, startDate = mon, startMin = 420, freq = Freq.DAILY, untilDate = mon.plusDays(9)))
        fun days() = snap().let { s -> s.events.flatMap { OccurrenceExpander.expand(it, s.exceptions, mon, mon.plusDays(30)) }.sortedBy { it.date } }
        assertEquals(10, days().size)
        r.deleteEvent(snap().events[0], mon.plusDays(2), Scope.THIS); assertEquals(9, days().size)
        val e = snap().events[0]
        r.updateEvent(e, mon.plusDays(3), e.copy(startDate = mon.plusDays(3), startMin = 600), Scope.THIS)
        assertEquals(9, days().size); assertEquals(600, days().single { it.date == mon.plusDays(3) }.startMin)
        val e2 = snap().events[0]
        r.updateEvent(e2, mon.plusDays(5), e2.copy(startDate = mon.plusDays(5), startMin = 900), Scope.FOLLOWING)
        assertEquals(9, days().size); assertEquals(5, days().count { it.startMin == 900 }); assertEquals(2, snap().events.size)
        r.saveTask(Task(title = "x", categoryId = 1, dueDate = mon, reminderOffsets = listOf(1440)))
        val before = snap()
        val json = Backup.encode(before, 1)
        r.deleteEvent(snap().events[0], mon, Scope.ALL)
        r.restore(Backup.decode(json))
        assertEquals(before.copy(focus = emptyList()), snap().copy(focus = emptyList()))
    }

    @Test fun dongBoAlarmKhongSinhTrung() = runBlocking {
        c.repo.addEvent(Event(title = "Họp", categoryId = 1, startDate = today.plusDays(1), startMin = 600))
        val a = c.db.alarms().pending().map { it.requestCode to it.stableKey }.toSet()
        assertTrue(a.isNotEmpty())
        repeat(3) { c.alarms.sync() }
        assertEquals(a, c.db.alarms().pending().map { it.requestCode to it.stableKey }.toSet())
        c.repo.deleteEvent(snap().events[0], today.plusDays(1), Scope.ALL)
        assertTrue(c.db.alarms().pending().none { it.label.contains("Họp") })
    }

    @Test fun alarmThatNoDungGio() = runBlocking {
        c.alarms.snooze(AlarmType.TEST, RefType.NONE, 1, null, "Thử thông báo", 1)
        val end = System.currentTimeMillis() + 135_000
        var hit: vn.deadline.app.data.ScheduledAlarm? = null
        while (hit == null && System.currentTimeMillis() < end) { Thread.sleep(1000); hit = c.alarms.log.first().firstOrNull { it.state == AlarmState.FIRED && it.label.contains("Thử thông báo") } }
        assertNotNull("alarm không nổ", hit)
        assertTrue("trễ ${hit!!.firedAt!! - hit.fireAt} ms", hit.firedAt!! - hit.fireAt in 0..30_000)
        Thread.sleep(1000)
        assertTrue(ctx.getSystemService(android.app.NotificationManager::class.java).activeNotifications.any { it.notification.extras.getString("android.title") == "Thử thông báo" })
        assertTrue(c.db.alarms().snoozes().isEmpty())
    }

    @Test fun tapTrungCoTiengNen() = runBlocking {
        c.prefs.update { it.copy(soundId = "rain") }
        launch()
        c.focus.start(FocusSession(categoryId = 3, title = "Viết tiểu luận, phần 2", date = today, startedAt = 0, plannedMin = 50))
        rule.waitUntil(15_000) { c.sound.playing.value == "rain" }
        assertEquals(FocusStatus.RUNNING, snap().focus.last().status)
        c.focus.pause(); Thread.sleep(1500)
        assertNull(c.sound.playing.value); assertEquals(FocusStatus.PAUSED, snap().focus.last().status)
        // giả lập đã tập trung 26 phút 12 giây để xem cây con
        val f = snap().focus.last()
        c.repo.saveFocus(f.copy(focusedMs = 26 * 60_000L + 12_000))
        c.focus.resume()
        act!!.onActivity { it.startActivity(android.content.Intent(it, MainActivity::class.java).putExtra("openFocus", true).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        waitText("Tạm dừng"); shot("05-tap-trung")
        rule.onNodeWithText("Đổi").performClick(); waitText("Sóng biển"); shot("06-tieng-nen")
        c.focus.stop()
        assertEquals(FocusStatus.ENDED_EARLY, snap().focus.last().status)
    }

    private fun demo() = runBlocking {
        val r = c.repo
        val mon = today.monday
        val now = LocalDateTime.now()
        val base = (now.hour + 1).coerceAtMost(20) * 60
        suspend fun ev(t: String, cat: Long, d: Int, a: Int, l: Int) = r.addEvent(Event(title = t, categoryId = cat, startDate = mon.plusDays(d.toLong()), startMin = a, durationMin = l))
        r.addEvent(Event(title = "Ngủ", categoryId = 5, kind = EventKind.ROUTINE, startDate = mon.minusDays(1), startMin = 1380, durationMin = 450, freq = Freq.DAILY, reminderOffsets = emptyList()))
        ev("Giải tích", 1, 0, 420, 150); ev("Giải tích", 1, 2, 420, 150); ev("Cơ sở dữ liệu", 1, 4, 540, 150); ev("Làm thêm", 4, 1, 780, 240); ev("Làm thêm", 4, 3, 780, 240)
        ev("Chạy bộ", 5, 1, 1080, 60); ev("Gặp bạn", 6, 5, 900, 180); ev("Gia đình", 6, 6, 600, 240)
        r.addEvent(Event(title = "Họp nhóm", categoryId = 4, startDate = today, startMin = base, durationMin = 60))
        r.addEvent(Event(title = "Học tiếng Anh", categoryId = 2, startDate = today, startMin = base + 90, durationMin = 60, freq = Freq.DAILY, untilDate = today.plusDays(3)))
        r.saveTask(Task(title = "Nộp tiểu luận", categoryId = 3, dueDate = today.plusDays(9), dueMin = 1439, estimateMin = 360, reminderOffsets = listOf(1440)))
        r.saveTask(Task(title = "Slide thuyết trình", categoryId = 3, dueDate = today.plusDays(1), dueMin = 1020, estimateMin = 900))
        r.saveTask(Task(title = "Ôn thi cơ sở dữ liệu", categoryId = 2, dueDate = today.plusDays(14), dueMin = 420, estimateMin = 600))
        r.saveTask(Task(title = "Trả sách thư viện", categoryId = 6, track = Track.DAY, dueDate = today, dueMin = 1020))
        r.saveTask(Task(title = "Đọc chương 3", categoryId = 2, track = Track.DAY, dueDate = today, status = ItemStatus.DONE, doneAt = System.currentTimeMillis()))
        r.saveTask(Task(title = "Làm bài tập SQL", categoryId = 3, track = Track.DAY, dueDate = today, slotDate = today, slotMin = 21 * 60 + 30, slotLen = 45))
        r.saveTask(Task(title = "Gửi mail cho thầy", categoryId = 1, track = Track.DAY, dueDate = today.minusDays(1)))
        r.saveTask(Task(title = "Dọn phòng", categoryId = 6, track = Track.WEEK, dueDate = mon.plusDays(6)))
        r.saveTask(Task(title = "Xem lại ghi chú giải tích", categoryId = 2, track = Track.WEEK, dueDate = mon.plusDays(6), status = ItemStatus.DONE, doneAt = System.currentTimeMillis()))
        val p = r.saveProject(Project(title = "Đồ án web bán sách", categoryId = 3, startDate = today.minusDays(8), dueDate = today.plusDays(22), note = "Nộp code và báo cáo cho nhóm."))
        listOf("Chốt đề tài" to -6L, "Vẽ sơ đồ dữ liệu" to -2L, "Làm trang đăng nhập" to 2L, "Giỏ hàng và thanh toán" to 9L, "Viết báo cáo" to 17L, "Tập thuyết trình" to 21L).forEachIndexed { i, (t, d) ->
            r.saveTask(Task(title = t, categoryId = 3, projectId = p, dueDate = today.plusDays(d), dueMin = if (i == 2) 1080 else null, status = if (i < 2) ItemStatus.DONE else ItemStatus.OPEN, doneAt = if (i < 2) 1L else null))
        }
        var id = 0
        for ((d, cat, m) in listOf(Triple(0, 3L, 50), Triple(0, 2L, 25), Triple(1, 4L, 50), Triple(2, 2L, 50), Triple(2, 3L, 50), Triple(2, 1L, 25), Triple(3, 3L, 50), Triple(3, 2L, 50), Triple(4, 1L, 50), Triple(6, 5L, 50), Triple(5, 6L, 12)))
            r.saveFocus(FocusSession(categoryId = cat, title = "x${id++}", date = mon.plusDays(d.toLong()), startedAt = id.toLong(), endedAt = 1, plannedMin = if (m == 12) 25 else m, focusedMs = m * 60_000L, status = if (m == 12) FocusStatus.ENDED_EARLY else FocusStatus.COMPLETED))
    }

    private fun tour(tag: String) {
        launch(); waitText("Còn", true); shot("01-hom-nay$tag")
        tab("Lịch"); shot("02-lich-3-ngay$tag"); rule.onNodeWithText("Tuần").performClick(); rule.waitForIdle(); shot("02-lich-tuan$tag")
        rule.onNodeWithText("Tháng").performClick(); rule.waitForIdle(); shot("02-lich-thang$tag"); rule.onNodeWithText("Ngày").performClick(); rule.waitForIdle(); shot("02-lich-ngay$tag")
        tab("Tập trung"); shot("07-khu-vuon$tag")
        tab("Deadline"); shot("04-deadline$tag")
        for ((i, x) in listOf("Ngày", "Tuần", "Dự án").withIndex()) { rule.onNodeWithText(x).performClick(); shot("08-$i-$x$tag".replace("Ngày", "ngay").replace("Tuần", "tuan").replace("Dự án", "du-an")) }
        rule.onNodeWithText("Đồ án web bán sách").performClick(); waitText("Thời gian đã qua"); shot("08-3-chi-tiet$tag")
        act!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        tab("Tổng kết"); shot("10-tong-ket$tag")
    }

    @Test fun anhSang() { demo(); tour("") }
    @Test fun anhToi() { demo(); runBlocking { c.prefs.update { it.copy(theme = 2) } }; tour("-toi") }
    @Test fun anhChuTo() {
        ins.uiAutomation.executeShellCommand("settings put system font_scale 1.3").close(); Thread.sleep(1500)
        try { demo(); tour("-chu-to") } finally { ins.uiAutomation.executeShellCommand("settings put system font_scale 1.0").close(); Thread.sleep(1000) }
    }

    @Test fun xepLichVaCaiDat() {
        demo(); launch(); waitText("Còn", true)
        tab("Deadline"); rule.onNodeWithText("Xếp lại lịch").performScrollTo().performClick(); waitText("Áp dụng"); shot("11-xep-lich")
        rule.onNodeWithText("Áp dụng").performScrollTo().performClick()
        rule.waitUntil(5_000) { snap().sessions.isNotEmpty() }
        tab("Hôm nay"); rule.onNodeWithContentDescription("Cài đặt").performClick(); waitText("Giờ cố định"); shot("12-cai-dat")
        rule.onNodeWithText("Kiểm tra thông báo").performClick(); waitText("Quyền thông báo"); shot("13-kiem-tra")
    }

    @Test fun moLanDau() {
        runBlocking { c.prefs.update { it.copy(onboarded = false) } }
        launch(); waitText("Giờ ngủ và giờ ăn"); shot("00-lan-dau")
        rule.onNodeWithText("Lưu và tiếp tục").performClick(); waitText("Thông báo đang bật"); rule.onNodeWithText("Tiếp tục").performClick()
        waitText("Gõ thử một câu"); rule.onNodeWithText("Vào app").performClick(); waitText("Hôm nay trống")
        assertEquals(3, snap().events.count { it.kind == EventKind.ROUTINE })
    }
}
