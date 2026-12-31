package vn.deadline.app

import org.junit.Assert.*
import org.junit.Test
import vn.deadline.app.core.*
import java.time.LocalDate
import java.time.LocalDateTime

class ParserTest {
    private val now = LocalDateTime.parse("2026-12-31T10:00")
    private fun d(s: String) = LocalDate.parse(s)
    private fun p(s: String) = SentenceParser.parse(s, now)
    private fun ok(s: String): ParseResult.Ready = p(s).let { it as? ParseResult.Ready ?: throw AssertionError("$s -> $it") }
    private fun ask(s: String, f: Field) = p(s).let { r ->
        assertTrue("$s -> $r", r is ParseResult.NeedsInput)
        assertTrue("$s -> $r", f in (r as ParseResult.NeedsInput).missing)
    }
    private fun check(s: String, date: String, start: Int?, len: Int = 60, title: String? = null): Draft {
        val r = ok(s).draft
        assertEquals("$s: ngày", d(date), r.dates.first())
        assertEquals("$s: giờ", start, r.startMin)
        if (!r.isTask && start != null) assertEquals("$s: dài", len, r.durationMin)
        if (title != null) assertEquals(title, r.title)
        return r
    }
    private fun h(h: Int, m: Int = 0) = h * 60 + m

    @Test fun cauMauDaily() {
        for ((s, t) in listOf(
            "học tiếng anh từ 21h-22h, từ ngày 6/1 -> 9/1" to "Học tiếng anh",
            "hoc tieng anh tu 21h-22h, tu ngay 6/1 -> 9/1" to "Hoc tieng anh",
            "HỌC TIẾNG ANH  từ 21H - 22H,  từ ngày 6/1 → 9/1" to "HỌC TIẾNG ANH",
        )) {
            val r = check(s, "2027-01-06", h(21), 60, t)
            assertEquals(Freq.DAILY, r.freq); assertEquals(d("2027-01-09"), r.until); assertEquals(4, r.count); assertFalse(r.isTask)
        }
    }

    @Test fun lapTuan() {
        for (s in listOf("học giải tích 7h-9h30 thứ 2, 4 hàng tuần đến 30/5", "hoc giai tich 7h-9h30 thu 2, 4 hang tuan den 30/5")) {
            val r = check(s, "2027-01-04", h(7), 150)
            assertEquals(Freq.WEEKLY, r.freq); assertEquals(0b101, r.byDays); assertEquals(42, r.count)
            val e = Event(title = r.title, categoryId = 1, startDate = r.dates[0], startMin = r.startMin, freq = r.freq, byDays = r.byDays, untilDate = r.until)
            assertEquals(d("2027-05-26"), OccurrenceExpander.expand(e, emptyList(), r.dates[0], d("2027-12-31")).last().date)
        }
        assertEquals(listOf(Warning.NO_END), ok("yoga 18h-19h thứ 3, 5").warnings)
    }

    @Test fun deadline() {
        val r = check("nộp tiểu luận 23h59 ngày 15/1, cần 6 tiếng", "2027-01-15", h(23, 59), title = "Nộp tiểu luận")
        assertTrue(r.isTask); assertEquals(360, r.estimateMin)
        assertEquals(360, check("nop tieu luan 23h59 ngay 15/1, can 6 tieng", "2027-01-15", h(23, 59), title = "Nop tieu luan").estimateMin)
        assertEquals(listOf(Warning.DEFAULT_DUE), ok("nộp slide 8/1").warnings)
        assertEquals(h(23, 59), ok("nộp slide 8/1").draft.startMin)
        assertEquals("Slide", ok("deadline slide 17h 8/1").draft.title)
    }

    @Test fun motBuoi() {
        val r = ok("mai 14h họp nhóm")
        assertEquals(listOf(Warning.DEFAULT_DURATION), r.warnings)
        check("mai 14h họp nhóm", "2027-01-01", h(14), title = "Họp nhóm")
        check("họp 2h chiều thứ 6", "2027-01-01", h(14), title = "Họp")
        check("họp 9h thứ 6 tuần sau", "2027-01-08", h(9), title = "Họp")
        check("họp 9h thứ sáu tuần sau", "2027-01-08", h(9), title = "Họp")
        check("tối mai 8h xem phim", "2027-01-01", h(20), title = "Xem phim")
        check("khám răng 9h kém 15 ngày 6 tháng 1", "2027-01-06", h(8, 45), title = "Khám răng")
        check("gym 7h rưỡi 06/01/2027", "2027-01-06", h(7, 30))
        check("gym 21:30 6-1-2027", "2027-01-06", h(21, 30))
        check("gặp Mai 9h tối ngày kia", "2027-01-02", h(21), title = "Gặp Mai")
        check("tự học 7h tới 9h30 cn", "2027-01-03", h(7), 150, "Tự học")
        check("học toán 14h chiều mai trong 1h30p", "2027-01-01", h(14), 90, "Học toán")
        check("ngủ 12h đêm mai", "2027-01-02", 0)
        check("ăn cưới 9h-11h tối 5/1", "2027-01-05", h(21), 120)
        check("sinh nhật Lan 14/2", "2027-02-14", null, title = "Sinh nhật Lan")
        assertTrue(ok("sinh nhật Lan 14/2").draft.allDay)
    }

    @Test fun nhieuNgay() {
        val r = ok("ôn thi 20h-22h 5/1, 7/1 và 9/1").draft
        assertEquals(listOf(d("2027-01-05"), d("2027-01-07"), d("2027-01-09")), r.dates)
        assertEquals("Ôn thi", r.title); assertEquals(3, r.count)
        assertEquals(4, ok("tập 6h 6-9/1").draft.count)
        val x = ok("trực 8h-9h 28/12 -> 3/1").draft
        assertEquals(d("2026-12-28"), x.dates[0]); assertEquals(d("2027-01-03"), x.until)
    }

    @Test fun thoiQuen() {
        val r = ok("ngủ 23h-6h mỗi ngày").draft
        assertEquals(EventKind.ROUTINE, r.kind); assertEquals(Freq.DAILY, r.freq); assertEquals(420, r.durationMin); assertEquals("Ngủ", r.title)
    }

    @Test fun viecTrongTuan() {
        val r = ok("đọc chương 3 tuần này").draft
        assertTrue(r.isTask); assertEquals(Track.WEEK, r.track); assertEquals(d("2027-01-03"), r.dates[0]); assertEquals("Đọc chương 3", r.title)
    }

    @Test fun hoiLai() {
        ask("đọc sách 30 phút mỗi ngày", Field.TIME)
        assertEquals(30, p("đọc sách 30 phút mỗi ngày").draft.durationMin)
        ask("họp nhóm 14h", Field.DATE)
        ask("học 30/2 lúc 9h", Field.DATE)
        assertTrue((p("học 30/2 lúc 9h") as ParseResult.NeedsInput).question.contains("30/2"))
        ask("9h mai", Field.TITLE)
        ask("họp 25h mai", Field.TIME)
        ask("trực 9h-7h mai", Field.TIME)
    }

    @Test fun khongCrash() {
        for (s in listOf("", "   ", "😀🎉", "a".repeat(500), "9h ".repeat(160), "1/1 ".repeat(120), "thứ ".repeat(100), "0/0", "ngày 99", "-", "->", "24h mai x", "tháng 13")) p(s)
        val t = System.nanoTime()
        repeat(200) { p("học giải tích 7h-9h30 thứ 2, 4 hàng tuần đến 30/5") }
        assertTrue((System.nanoTime() - t) / 200 < 20_000_000)
    }

    @Test fun viTriToMau() {
        val s = "học tiếng anh từ 21h-22h, từ ngày 6/1 -> 9/1"
        for (x in listOf(s, java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD))) {
            val m = p(x).spans.associate { it.kind to java.text.Normalizer.normalize(x.substring(it.start, it.end), java.text.Normalizer.Form.NFC) }
            assertEquals("học tiếng anh", m[SpanKind.TITLE]); assertEquals("21h-22h", m[SpanKind.TIME]); assertTrue(m[SpanKind.DATE]!!.endsWith("6/1 -> 9/1"))
        }
    }

    @Test fun phanLoai() {
        val c = vn.deadline.app.data.Defaults.categories.mapIndexed { i, x -> x.copy(id = i + 1L) }
        fun k(t: String) = Classifier.pick(t, c, listOf(CategoryMemory("chơi cờ", 5)))!!.colorKey
        assertEquals("study", k("Học tiếng Anh")); assertEquals("study", k("hoc tieng anh")); assertEquals("project", k("Nộp tiểu luận"))
        assertEquals("work", k("Họp nhóm")); assertEquals("health", k("Chơi cờ")); assertEquals("personal", k("abc"))
    }
}
