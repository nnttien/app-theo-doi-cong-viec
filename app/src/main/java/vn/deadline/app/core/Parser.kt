package vn.deadline.app.core

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime

enum class SpanKind { TITLE, TIME, DATE }
data class Span(val start: Int, val end: Int, val kind: SpanKind)
enum class Field { TITLE, DATE, TIME }
enum class Warning(val text: String) {
    DEFAULT_DURATION("Thời lượng mặc định 1 giờ"),
    NO_END("Lặp không có ngày kết thúc"),
    DEFAULT_DUE("Hạn mặc định 23:59"),
    PAST("Thời điểm này đã qua"),
}

data class Draft(
    val title: String = "",
    val isTask: Boolean = false,
    val track: Track = Track.DEADLINE,
    val kind: EventKind = EventKind.FIXED,
    /** Nhiều ngày nghĩa là nhiều việc riêng. */
    val dates: List<LocalDate> = emptyList(),
    val startMin: Int? = null,
    val durationMin: Int = 60,
    val allDay: Boolean = false,
    val freq: Freq = Freq.NONE,
    val byDays: Int = 0,
    val until: LocalDate? = null,
    /** Dành cho task: giờ hạn nằm ở startMin. */
    val estimateMin: Int? = null,
) {
    val count: Int? get() = when {
        dates.isEmpty() -> 0
        freq == Freq.NONE -> dates.size
        else -> OccurrenceExpander.count(freq, byDays, dates.first(), until)
    }
}

sealed interface ParseResult {
    val draft: Draft
    val spans: List<Span>
    data class Ready(override val draft: Draft, override val spans: List<Span>, val warnings: List<Warning>) : ParseResult
    data class NeedsInput(override val draft: Draft, override val spans: List<Span>, val missing: Set<Field>, val question: String) : ParseResult
}

/** Câu gốc kèm bản thường và bản bỏ dấu dài bằng nhau, giữ ánh xạ vị trí về câu gốc. */
class NormText(input: String) {
    val nfc: String
    val lower: String
    val plain: String
    private val map: IntArray

    init {
        val sb = StringBuilder()
        val pos = ArrayList<Int>()
        var i = 0
        while (i < input.length) {
            var j = i + 1
            while (j < input.length && Character.getType(input[j]) == Character.NON_SPACING_MARK.toInt()) j++
            for (c in Normalizer.normalize(input.substring(i, j), Normalizer.Form.NFC)) { sb.append(c); pos += i }
            i = j
        }
        pos += input.length
        nfc = sb.toString()
        map = pos.toIntArray()
        lower = String(CharArray(nfc.length) { nfc[it].lowercaseChar() })
        plain = String(CharArray(nfc.length) { strip(lower[it]) })
    }

    val accented = lower != plain
    fun origin(i: Int) = map[i]

    companion object {
        private fun strip(c: Char): Char = when {
            c == 'đ' -> 'd'
            c.code < 128 -> c
            c.isLetter() -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0]
            c.isWhitespace() || c == '\u00a0' -> ' '
            else -> c
        }
        fun key(s: String) = NormText(s).lower.trim().replace(Regex("\\s+"), " ")
        fun plain(s: String) = NormText(s).plain.trim().replace(Regex("\\s+"), " ")
    }
}

object SentenceParser {
    private const val PERIOD = "(?:sang|trua|chieu|toi|dem|khuya)"
    private const val E = "(?![a-z0-9])"
    private const val TM = "(?:\\d{1,2}(?::\\d{2}|\\s?gio(?![a-z])(?:\\s\\d{2}(?![\\d/]))?|\\s?[hg](?:\\d{2})?$E)(?:\\s+(?:ruoi|kem\\s+\\d{1,2}(?:\\s?p(?:hut)?)?)$E)?(?:\\s+$PERIOD$E)?)"
    private const val SEP = "\\s*(?:->|→|–|—|-|~|\\bden\\b|\\btoi\\b)\\s*"
    private const val D = "(?:(?:ngay\\s+)?(?:\\d{1,2}\\s?/\\s?\\d{1,2}(?:\\s?/\\s?(?:\\d{4}|\\d{2}))?(?![\\d/])|\\d{1,2}-\\d{1,2}-\\d{4}(?!\\d)|\\d{1,2}\\s+thang\\s+\\d{1,2}(?:\\s+nam\\s+\\d{4})?(?!\\d)))"
    private const val WD = "(?:thu\\s?(?:[2-7](?![\\d/:]|\\s?[hg]$E)|(?:hai|ba|tu|nam|sau|bay)$E)|\\bt[2-7]$E|\\bcn$E|chu\\s+nhat$E)"
    private const val WD2 = "(?:$WD|[2-7](?![\\d/:]|\\s?(?:h|g|gio|tieng|phut|p)(?![a-z])))"

    private val timeParts = Regex("(\\d{1,2})(?::(\\d{2})|\\s?gio(?:\\s(\\d{2}))?|\\s?[hg](\\d{2})?)(?:\\s+(ruoi)|\\s+kem\\s+(\\d{1,2})(?:\\s?p(?:hut)?)?)?(?:\\s+($PERIOD))?")
    private val rxPreDur = Regex("\\b(can|trong|mat|khoang)\\s+(?:khoang\\s+)?(?:(\\d{1,3})\\s?(?:tieng|gio|h)(?![a-z])\\s?(?:(ruoi)$E|(\\d{1,2})(?:\\s?(?:phut|p))?$E)?|(\\d{1,3})\\s?(?:phut|p)$E|(nua)\\s+(?:tieng|gio)$E)")
    private val rxDur = Regex("(?<![\\d/:])(?:(\\d{1,2})\\s?tieng$E(?:\\s?(ruoi)$E|\\s?(\\d{1,2})\\s?(?:phut|p)$E)?|(\\d{1,3})\\s?(?:phut|p)$E|(nua)\\s+tieng$E)")
    private val rxTimeRange = Regex("(?<![\\d/:])($TM)$SEP($TM)")
    private val rxBareRange = Regex("(?<![\\d/:-])(\\d{1,2})\\s*(?:-|–|den|toi)\\s*($TM)")
    private val rxTime = Regex("(?<![\\d/:])$TM")
    private val rxPeriodDay = Regex("\\b($PERIOD)\\s+(nay|mai|mot|kia)$E")
    private val rxDateRange = Regex("(?<![\\d/])($D)\\s*(?:->|→|–|—|-|~|\\bden\\b(?:\\s+het)?|\\btoi\\b)\\s*($D)")
    private val rxShortRange = Regex("(?<![\\d/])(?:ngay\\s+)?(\\d{1,2})\\s*(?:->|→|–|—|-|den|toi)\\s*($D)")
    private val rxDateList = Regex("(?<![\\d/])$D(?:\\s*(?:,|;|\\bva\\b)\\s*$D)+")
    private val rxUntil = Regex("\\b(?:cho\\s+)?(?:den|toi)\\s+(?:het\\s+)?($D)")
    private val rxDate = Regex("(?<![\\d/])$D")
    private val rxDayOnly = Regex("\\bngay\\s+(\\d{1,2})(?![\\d/:-]|\\s?[hg]$E)$E")
    private val rxRelative = Regex("\\b(hom nay|ngay mai|ngay mot|ngay kia|mai|mot)$E")
    private val rxWdRange = Regex("\\b($WD)\\s*(?:-|–|\\bden\\b)\\s*($WD2)")
    private val rxWdList = Regex("\\b$WD(?:\\s*(?:,|\\bva\\b|&)\\s*$WD2|\\s+$WD)*")
    private val rxWeek = Regex("\\b(?:trong\\s+)?tuan\\s+(nay|sau|toi)$E")
    private val rxRepeat = Regex("\\b(?:(moi ngay|hang ngay)|(hang tuan|moi tuan)|(moi)\\s+($PERIOD)|(moi)\\s+(?=$WD))(?![a-z0-9])")
    private val rxRepeatWd = Regex("\\b(moi|cac)\\s+(?=$WD)")
    private val rxTask = Regex("\\b(nop|han chot|han|deadline|truoc ngay|truoc)$E")
    private val rxTiny = Regex("\\d+")

    private data class T(val min: Int, val period: String?, val hour: Int)
    private class BadDate(val text: String) : Exception()
    private class BadTime : Exception()

    fun parse(input: String, now: LocalDateTime): ParseResult = Run(NormText(input), now).go()

    private class Run(val n: NormText, val now: LocalDateTime) {
        val buf = StringBuilder(n.plain)
        val used = BooleanArray(n.plain.length)
        val spans = ArrayList<Span>()
        val today: LocalDate = now.toLocalDate()

        /** Câu có dấu thì chữ phải đúng dấu; câu không dấu thì so bản bỏ dấu. */
        fun said(r: IntRange, vararg forms: String): Boolean =
            !n.accented || n.lower.substring(r).trim().replace(Regex("\\s+"), " ") in forms

        fun wordOk(r: IntRange, plain: String, vararg forms: String): Boolean {
            if (!n.accented) return true
            for (m in Regex("\\b$plain\\b").findAll(n.plain.substring(r))) {
                val a = r.first + m.range.first
                if (n.lower.substring(a, a + plain.length) !in forms) return false
            }
            return true
        }

        fun periodOk(r: IntRange): Boolean {
            if (!n.accented) return true
            val tail = Regex("$PERIOD$").find(n.plain.substring(r)) ?: return true
            val a = r.first + tail.range.first
            return n.lower.substring(a, r.last + 1) in setOf("sáng", "trưa", "chiều", "tối", "đêm", "khuya")
        }

        fun take(r: IntRange, kind: SpanKind) {
            var a = r.first
            var b = r.last
            while (a <= b && n.plain[a] == ' ') a++
            while (b >= a && n.plain[b] == ' ') b--
            if (b < a) return
            for (i in r) { used[i] = true; buf.setCharAt(i, '\u0001') }
            spans += Span(n.origin(a), n.origin(b + 1), kind)
        }

        fun find(rx: Regex, ok: (MatchResult) -> Boolean = { true }) = rx.findAll(buf.toString()).firstOrNull(ok)
        fun MatchResult.r(i: Int) = groups[i]?.range
        fun MatchResult.g(i: Int) = groups[i]?.value

        fun time(s: String): T {
            val m = timeParts.matchEntire(s.trim()) ?: throw BadTime()
            val h = m.g(1)!!.toInt()
            var mm = (m.g(2) ?: m.g(3) ?: m.g(4))?.toInt() ?: 0
            if (m.g(5) != null) mm = 30
            if (h > 24 || mm > 59) throw BadTime()
            val total = h * 60 + mm - (m.g(6)?.toInt() ?: 0)
            if (total !in 0..1440) throw BadTime()
            return T(total, m.g(7), h)
        }

        fun T.adjust(p: String? = period): Int = when {
            p == null || hour !in 1..12 -> min
            p == "sang" -> if (hour == 12) min - 720 else min
            p == "trua" -> if (hour <= 3) min + 720 else min
            p == "chieu" -> if (hour < 12) min + 720 else min
            p == "toi" -> if (hour == 12) min + 720 else min + 720
            else -> if (hour in 6..12) min + 720 else min
        }

        fun ymd(y: Int, m: Int, d: Int): LocalDate? = try { LocalDate.of(y, m, d) } catch (_: Exception) { null }

        /** ngày, tháng, năm (nếu có) */
        inner class Dmy(val text: String) {
            private val nums = rxTiny.findAll(text).map { it.value.toInt() }.toList()
            val d = nums[0]
            val m = nums[1]
            val y = nums.getOrNull(2)?.let { if (it < 100) 2000 + it else it }
            fun at(year: Int) = ymd(year, m, d)
            private val label = text.replace("ngay", "").trim()
            fun bad(): Nothing = throw BadDate(label)
            fun onOrAfter(from: LocalDate): LocalDate {
                y?.let { return at(it) ?: bad() }
                for (k in 0..8) at(from.year + k)?.let { if (it >= from) return it }
                bad()
            }
        }

        fun range(a: Dmy, b: Dmy): Pair<LocalDate, LocalDate> {
            if (a.y != null || b.y != null) {
                val end0 = b.y?.let { b.at(it) ?: b.bad() }
                val start = a.y?.let { a.at(it) ?: a.bad() }
                    ?: (a.at(end0!!.year)?.takeIf { it <= end0 } ?: a.at(end0.year - 1) ?: a.bad())
                val end = end0 ?: b.onOrAfter(start)
                return if (end < start) start to (b.at(end.year + 1) ?: b.bad()) else start to end
            }
            for (k in -1..8) {
                val s = a.at(today.year + k) ?: continue
                val e = b.onOrAfter(s)
                if (e >= today) return s to e
            }
            a.bad()
        }

        fun weekday(s: String): Int = s.trim().let {
            when {
                it.startsWith("cn") || it.startsWith("chu") -> 6
                it.last().isDigit() -> it.last() - '2'
                it.endsWith("hai") -> 0
                it.endsWith("ba") -> 1
                it.endsWith("tu") -> 2
                it.endsWith("nam") -> 3
                it.endsWith("sau") -> 4
                else -> 5
            }
        }

        val wdItem = Regex(WD2)

        var start: Int? = null
        var end: Int? = null
        var duration: Int? = null
        var from: LocalDate? = null
        var to: LocalDate? = null
        var list: List<LocalDate> = emptyList()
        var until: LocalDate? = null
        var days = 0
        var week = 0 // 1: tuần này, 2: tuần sau
        var weekly = false
        var daily = false
        var isTask = false
        var task = false

        fun go(): ParseResult {
            for (m in rxTask.findAll(n.plain)) {
                if (said(m.range, "nộp", "hạn chót", "hạn", "deadline", "trước ngày", "trước")) task = true
            }
            isTask = task
            var problem: Pair<Field, String>? = null
            try { durations(); times() } catch (_: BadTime) { problem = Field.TIME to "Giờ này không đúng. Bạn muốn mấy giờ?" }
            try { dates() } catch (e: BadDate) {
                problem = Field.DATE to "Không có ngày ${e.text}. Bạn muốn ngày nào?"
                rxDate.findAll(buf.toString()).forEach { take(it.range, SpanKind.DATE) }
            }
            return build(problem)
        }

        fun durations() {
            find(rxPreDur) { m -> wordOk(m.r(1)!!, "can", "cần") && wordOk(m.r(1)!!, "mat", "mất") }?.let { m ->
                duration = m.g(5)?.toInt() ?: if (m.g(6) != null) 30 else m.g(2)!!.toInt() * 60 + if (m.g(3) != null) 30 else m.g(4)?.toInt() ?: 0
                take(m.range, SpanKind.TIME)
            } ?: find(rxDur) { m -> wordOk(m.range, "tieng", "tiếng") && !buf.substring(0, m.range.first).endsWith("kem ") }?.let { m ->
                // "7h30p" là giờ, không phải thời lượng
                duration = m.g(4)?.toInt() ?: if (m.g(5) != null) 30 else m.g(1)!!.toInt() * 60 + if (m.g(2) != null) 30 else m.g(3)?.toInt() ?: 0
                take(m.range, SpanKind.TIME)
            }
            if (duration == 0) duration = null
        }

        fun times() {
            var dayPeriod: String? = null
            find(rxPeriodDay) { m -> periodOk(m.r(1)!!) && wordOk(m.r(2)!!, "mot", "mốt") && (n.accented || m.g(2) != "mot") }?.let { m ->
                dayPeriod = m.g(1)
                from = today.plusDays(when (m.g(2)) { "nay" -> 0L; "mai" -> 1L; else -> 2L })
                // "14h chiều mai": chừa buổi lại cho phần đọc giờ
                val before = buf.substring(0, m.range.first).trimEnd()
                take(if (before.endsWith("h") || before.lastOrNull()?.isDigit() == true || before.endsWith("ruoi")) m.r(2)!! else m.range, SpanKind.DATE)
            }
            val r = find(rxTimeRange) { m -> sepOk(m) && periodOk(m.r(2)!!) && (periodOk(m.r(1)!!)) }
            if (r != null) {
                var a = time(r.g(1)!!)
                var b = time(r.g(2)!!)
                if (a.period == null && b.period != null && T(a.min, b.period, a.hour).adjust() < b.adjust()) a = a.copy(period = b.period)
                if (a.period == null && b.period == null && dayPeriod != null) { a = a.copy(period = dayPeriod); b = b.copy(period = dayPeriod) }
                start = a.adjust()
                var e = b.adjust()
                if (a.period != null && b.period == null && e <= start!! && e + 720 > start!! && b.hour <= 12) e += 720
                end = e
                take(r.range, SpanKind.TIME)
                return
            }
            find(rxBareRange) { m -> sepOk(m) && m.g(1)!!.toInt() <= 24 && periodOk(m.r(2)!!) }?.let { m ->
                val b = time(m.g(2)!!).let { if (it.period == null && dayPeriod != null) it.copy(period = dayPeriod) else it }
                val h = m.g(1)!!.toInt()
                val a = T(h * 60, null, h)
                val shifted = a.copy(period = b.period).adjust()
                start = if (b.period != null && shifted < b.adjust()) shifted else a.min
                end = b.adjust()
                take(m.range, SpanKind.TIME)
                return
            }
            find(rxTime)?.let { m ->
                var rg = m.range
                if (!periodOk(rg)) {
                    // "9h sang nhà Lan", "7h tới...": chữ cuối không phải buổi
                    val cut = Regex("\\s+$PERIOD$").find(m.value)!!
                    rg = rg.first..(rg.first + cut.range.first - 1)
                }
                var t = time(n.plain.substring(rg))
                if (t.period == null && dayPeriod != null) t = t.copy(period = dayPeriod)
                start = t.adjust()
                take(rg, SpanKind.TIME)
            }
            if (start == null && dayPeriod != null && !isTask) defaultPeriod = dayPeriod
        }

        var defaultPeriod: String? = null

        fun sepOk(m: MatchResult): Boolean {
            if (!n.accented) return true
            val a = m.r(1)!!.last + 1
            val b = m.r(2)!!.first - 1
            if (b < a) return true
            val w = n.lower.substring(a, b + 1).trim()
            return w.none { it.isLetter() } || w == "đến" || w == "tới"
        }

        fun dates() {
            find(rxRepeat) { m -> wordOk(m.range, "moi", "mỗi", "mọi") && wordOk(m.range, "hang", "hàng", "hằng") }?.let { m ->
                when {
                    m.g(1) != null -> daily = true
                    m.g(2) != null -> weekly = true
                    m.g(3) != null && periodOk(m.r(4)!!) -> {
                        daily = true
                        val p = m.g(4)!!
                        start?.let { s -> if (s < 720) start = T(s, p, s / 60).adjust().also { ns -> end = end?.let { e -> if (e < 720) e + ns - s else e } } }
                    }
                    else -> return@let
                }
                take(m.range, SpanKind.DATE)
            }
            find(rxRepeatWd) { m -> wordOk(m.range, "moi", "mỗi", "mọi") && wordOk(m.range, "cac", "các") }?.let { weekly = true; take(it.range, SpanKind.DATE) }

            find(rxWdRange) { m -> wdOk(m.range) }?.let { m ->
                val a = weekday(m.g(1)!!)
                val b = weekday(m.g(2)!!)
                if (a < b) {
                    for (i in a..b) days = days or (1 shl i)
                    take(m.range, SpanKind.DATE)
                }
            }
            for (m in rxWdList.findAll(buf.toString()).toList()) {
                if (!wdOk(m.range)) continue
                for (x in wdItem.findAll(m.value)) days = days or (1 shl weekday(x.value))
                take(m.range, SpanKind.DATE)
            }

            val range = find(rxDateRange) { m -> sepOkDate(m) }
            if (range != null) {
                val (a, b) = range(Dmy(range.g(1)!!), Dmy(range.g(2)!!))
                from = a; to = b
                take(range.range, SpanKind.DATE)
            } else find(rxDateList)?.let { m ->
                list = rxDate.findAll(m.value).map { Dmy(it.value).onOrAfter(today) }.distinct().sorted().toList()
                take(m.range, SpanKind.DATE)
            } ?: find(rxShortRange) { m -> sepOkDate(m) }?.let { m ->
                val b = Dmy(m.g(2)!!)
                val a = Dmy("${m.g(1)}/${b.m}" + (b.y?.let { "/$it" } ?: ""))
                val (x, y) = range(a, b)
                from = x; to = y
                take(m.range, SpanKind.DATE)
            } ?: find(rxUntil) { m -> !isTask && said(m.range.first..(m.r(1)!!.first - 1), "đến", "tới", "đến hết", "cho đến", "cho tới", "cho đến hết", "tới hết") }?.let { m ->
                until = Dmy(m.g(1)!!).onOrAfter(today)
                take(m.range, SpanKind.DATE)
            }
            if (from == null && list.isEmpty()) find(rxDate)?.let { m ->
                from = Dmy(m.value).onOrAfter(today)
                take(m.range, SpanKind.DATE)
            }

            find(rxWeek) { m -> wordOk(m.range, "tuan", "tuần") }?.let { m ->
                week = if (m.g(1) == "nay") 1 else 2
                take(m.range, SpanKind.DATE)
            }
            find(rxRelative) { m -> from == null && list.isEmpty() && !isName(m.range.first) && (m.value == "mai" || n.accented || m.value != "mot") &&
                said(m.range, "hôm nay", "ngày mai", "ngày mốt", "ngày kia", "mai", "mốt") }?.let { m ->
                from = today.plusDays(when { m.value == "hom nay" -> 0L; m.value.endsWith("mai") -> 1L; else -> 2L })
                take(m.range, SpanKind.DATE)
            }
            if (from == null && list.isEmpty() && days == 0) find(rxDayOnly) { m -> wordOk(m.range, "ngay", "ngày") }?.let { m ->
                val d = m.g(1)!!.toInt()
                if (d !in 1..31) throw BadDate("$d")
                var c = today.withDayOfMonth(1)
                while (d > c.lengthOfMonth() || c.withDayOfMonth(d) < today) c = c.plusMonths(1)
                from = c.withDayOfMonth(d)
                take(m.range, SpanKind.DATE)
            }
        }

        /** "gặp Mai 9h": chữ hoa giữa câu là tên người. */
        fun isName(i: Int) = i > 0 && n.nfc[i].isUpperCase() && !(i + 1 < n.nfc.length && n.nfc[i + 1].isUpperCase())

        fun sepOkDate(m: MatchResult): Boolean {
            if (!n.accented) return true
            val a = m.r(1)!!.last + 1
            val b = m.r(2)!!.first - 1
            if (b < a) return true
            val w = n.lower.substring(a, b + 1).trim()
            return w.none { it.isLetter() } || w.startsWith("đến") || w.startsWith("tới")
        }

        fun wdOk(r: IntRange) = wordOk(r, "thu", "thứ") && wordOk(r, "nhat", "nhật") && wordOk(r, "tu", "tư") && wordOk(r, "sau", "sáu")

        fun title(): String {
            val parts = ArrayList<String>()
            var i = 0
            var first = -1
            var last = -1
            while (i < used.size) {
                if (used[i]) { i++; continue }
                var j = i
                while (j < used.size && !used[j]) j++
                clean(i, j)?.let { (a, b) ->
                    parts += n.nfc.substring(a, b).replace(Regex("\\s+"), " ")
                    if (first < 0) first = a
                    if (parts.size == 1) last = b
                }
                i = j
            }
            if (first >= 0) spans += Span(n.origin(first), n.origin(last), SpanKind.TITLE)
            return parts.joinToString(" ").let { it.replaceFirstChar { c -> c.uppercaseChar() } }
        }

        /** Bỏ dấu câu và từ nối ở hai đầu một đoạn. */
        fun clean(from: Int, to: Int): Pair<Int, Int>? {
            var a = from
            var b = to
            var changed = true
            while (changed && a < b) {
                changed = false
                while (a < b && !keep(a)) { a++; changed = true }
                while (b > a && !keep(b - 1)) { b--; changed = true }
                if (a >= b) break
                val ws = n.plain.indexOf(' ', a).let { if (it < 0 || it > b) b else it }
                if (isLink(a, ws, true)) { a = ws; changed = true; continue }
                val we = n.plain.lastIndexOf(' ', b - 1).let { if (it < a) a else it + 1 }
                if (isLink(we, b, false)) { b = we; changed = true }
            }
            return if (a < b) a to b else null
        }

        fun keep(i: Int) = n.nfc[i].let { it.isLetterOrDigit() || it.isSurrogate() || it in "()[]\"'!?%+#*" || it.code > 0x2100 }

        fun isLink(a: Int, b: Int, atStart: Boolean): Boolean {
            val w = if (n.accented) n.lower.substring(a, b) else n.plain.substring(a, b)
            val links = if (n.accented) setOf("từ", "vào", "lúc", "ngày", "đến", "tới", "trong", "cần", "và", "hạn", "deadline", "trước", "ở", "mất", "khoảng", "chót", "hết", "các", "mỗi")
            else setOf("tu", "vao", "luc", "ngay", "den", "trong", "can", "va", "han", "deadline", "truoc", "mat", "khoang", "chot")
            if (w !in links) return false
            // từ nối chỉ bỏ khi nằm sát phần đã hiểu, "deadline" ở đầu câu thì luôn bỏ
            val touch = if (atStart) used.take(a).any { it } || w == "deadline" || w == "hạn" else used.drop(b).any { it } || used.take(a).any { it }
            return touch
        }

        fun nextWeekday(mask: Int, base: LocalDate, st: Int?): LocalDate {
            var d = base
            while (mask and dayBit(d.dayOfWeek) == 0 || (d == today && st != null && d.atMin(st) <= now)) d = d.plusDays(1)
            return d
        }

        fun build(problem: Pair<Field, String>?): ParseResult {
            val name = title()
            val warnings = ArrayList<Warning>()
            var freq = Freq.NONE
            var dates: List<LocalDate> = emptyList()
            var lastDay: LocalDate? = null
            var track = Track.DEADLINE
            val st = start?.coerceAtMost(1440)
            val many = Integer.bitCount(days) > 1

            when {
                problem?.first == Field.DATE -> {}
                isTask -> dates = when {
                    list.isNotEmpty() -> list
                    to != null -> listOf(to!!)
                    from != null -> listOf(from!!)
                    days != 0 -> listOf(weekDate(st))
                    week != 0 -> { track = Track.WEEK; listOf(weekEnd()) }
                    else -> emptyList()
                }
                list.isNotEmpty() -> dates = list
                days != 0 && week != 0 && !weekly -> {
                    val mon = today.monday.plusWeeks((week - 1).toLong())
                    dates = (0L..6L).map { mon.plusDays(it) }.filter { days and dayBit(it.dayOfWeek) != 0 && it >= today }
                    if (dates.isEmpty()) dates = listOf(mon.plusDays(Integer.numberOfTrailingZeros(days).toLong()))
                }
                days != 0 && (weekly || many || until != null || to != null) -> {
                    freq = Freq.WEEKLY
                    lastDay = to ?: until
                    val base = from ?: if (week == 2) today.monday.plusWeeks(1) else today
                    dates = listOf(nextWeekday(days, base, st))
                }
                days != 0 -> dates = listOf(from ?: nextWeekday(days, today, st))
                to != null -> { freq = Freq.DAILY; dates = listOf(from!!); lastDay = to }
                daily || (until != null && from == null) -> {
                    freq = Freq.DAILY
                    lastDay = until
                    dates = listOf(from ?: if (st != null && today.atMin(st) <= now) today.plusDays(1) else today)
                }
                weekly -> {
                    freq = Freq.WEEKLY
                    val d = from ?: today
                    days = dayBit(d.dayOfWeek)
                    lastDay = until
                    dates = if (from != null) listOf(d) else emptyList()
                }
                from != null -> dates = listOf(from!!)
                week != 0 && st == null -> { isTask = true; track = Track.WEEK; dates = listOf(weekEnd()) }
            }

            var due = st
            var length = duration ?: 60
            var ask = problem
            var s = st
            if (isTask) {
                if (end != null) due = end
                if (due == null && track == Track.DEADLINE && dates.isNotEmpty()) { due = END_OF_DAY; warnings += Warning.DEFAULT_DUE }
                s = due
            } else if (st != null) {
                if (end != null) {
                    length = end!! - st
                    if (length < 0) {
                        length += 1440
                        if (length > 720 && ask == null) ask = Field.TIME to "Từ ${Fmt.time(st)} đến ${Fmt.time(end!!)} là qua đêm, dài ${Fmt.dur(length)}. Bạn muốn mấy giờ?"
                    }
                    if (length == 0) length = 60
                } else if (duration == null) warnings += Warning.DEFAULT_DURATION
            }
            if (s != null && s >= 1440) { // 12h đêm là 0:00 của ngày kế tiếp
                s -= 1440
                dates = dates.map { it.plusDays(1) }
                if (freq == Freq.WEEKLY) days = ((days shl 1) or (days shr 6)) and 127
                lastDay = lastDay?.plusDays(1)
            }
            if (freq != Freq.NONE && lastDay == null) warnings += Warning.NO_END
            if (lastDay != null && dates.isNotEmpty() && lastDay < dates.first() && ask == null) ask = Field.DATE to "Không có buổi nào trước ngày ${Fmt.dm(lastDay)}. Bạn muốn ngày nào?"
            val needTime = !isTask && s == null && (duration != null || freq == Freq.WEEKLY || (freq == Freq.DAILY && to == null) || defaultPeriod != null)
            val allDay = !isTask && s == null && !needTime
            val at = s
            if (freq == Freq.NONE && dates.isNotEmpty() && track == Track.DEADLINE &&
                dates.any { it < today || (at != null && it.atMin(at) < now) }) warnings += Warning.PAST

            val words = NormText.plain(name).split(' ')
            val routine = freq == Freq.DAILY && lastDay == null && ("ngu" in words || "an" in words) &&
                (!n.accented || NormText.key(name).split(' ').any { it == "ngủ" || it == "ăn" })
            val draft = Draft(
                title = name, isTask = isTask, track = track, kind = if (routine) EventKind.ROUTINE else EventKind.FIXED,
                dates = dates, startMin = s, durationMin = if (allDay) 1440 else length, allDay = allDay, freq = freq,
                byDays = if (freq == Freq.WEEKLY) days else 0, until = lastDay, estimateMin = if (isTask) duration else null,
            )
            val missing = LinkedHashSet<Field>()
            ask?.let { missing += it.first }
            if (name.none { it.isLetterOrDigit() }) missing += Field.TITLE
            if (dates.isEmpty()) missing += Field.DATE
            if (needTime) missing += Field.TIME
            if (missing.isEmpty()) return ParseResult.Ready(draft, sorted(), warnings)
            val q = ask?.second ?: when (missing.first()) {
                Field.TITLE -> "Việc này tên là gì?"
                Field.DATE -> if (isTask) "Hạn là ngày nào?" else "Bạn muốn làm việc này ngày nào?"
                Field.TIME -> "Bạn muốn bắt đầu lúc mấy giờ?"
            }
            return ParseResult.NeedsInput(draft, sorted(), missing, q)
        }

        fun sorted() = spans.sortedBy { it.start }
        fun weekEnd(): LocalDate = today.monday.plusDays(if (week == 2) 13 else 6)
        fun weekDate(st: Int?): LocalDate =
            if (week != 0) today.monday.plusDays((if (week == 2) 7L else 0L) + Integer.numberOfTrailingZeros(days)) else nextWeekday(days, today, st)
    }
}

object Classifier {
    /** Cặp người dùng đã sửa được ưu tiên, sau đó là từ khóa dài nhất, rồi thứ tự bảng. */
    fun pick(title: String, categories: List<Category>, memory: List<CategoryMemory>): Category? {
        val live = categories.filter { !it.archived }.sortedBy { it.sortOrder }
        val key = NormText.key(title)
        memory.firstOrNull { it.titleKey == key }?.let { m -> live.firstOrNull { it.id == m.categoryId }?.let { return it } }
        val t = NormText(title)
        val hay = " " + (if (t.accented) t.lower else t.plain).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
        var best: Category? = null
        var len = 0
        for (c in live) for (k in c.keywords.split(',')) {
            val w = k.trim().lowercase().let { if (t.accented) it else NormText.plain(it) }
            if (w.length > len && " $w " in hay) { best = c; len = w.length }
        }
        return best ?: live.firstOrNull { it.colorKey == "personal" } ?: live.firstOrNull()
    }
}
