package vn.deadline.app.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Fmt {
    private val DAYS = listOf("thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy", "Chủ nhật")
    private val SHORT = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")

    fun time(min: Int): String = (min % 1440).let { "%02d:%02d".format(it / 60, it % 60) }
    fun range(start: Int, len: Int) = "${time(start)}–${if (start + len == 1440) "24:00" else time(start + len)}"
    fun dayName(d: LocalDate) = DAYS[d.dayOfWeek.value - 1]
    fun dayShort(d: LocalDate) = SHORT[d.dayOfWeek.value - 1]
    fun dm(d: LocalDate) = "${d.dayOfMonth}/${d.monthValue}"
    fun dayDm(d: LocalDate) = "${dayName(d)} ${dm(d)}"
    fun full(d: LocalDate) = "${dayDm(d)}/${d.year}".cap()
    fun long(d: LocalDate) = "${dayName(d)}, ${d.dayOfMonth} tháng ${d.monthValue}".cap()
    fun due(d: LocalDate, min: Int?) = if (min == null) "Hạn ${dayDm(d)}" else "Hạn ${time(min)} ${dayDm(d)}"

    fun dur(min: Int): String = when {
        min >= 1440 && min % 1440 == 0 -> "${min / 1440} ngày"
        min >= 60 && min % 60 == 0 -> "${min / 60} giờ"
        min >= 60 -> "${min / 60} giờ ${min % 60} phút"
        else -> "$min phút"
    }

    fun daysLeft(today: LocalDate, due: LocalDate): String = when (val n = ChronoUnit.DAYS.between(today, due)) {
        0L -> "hôm nay"
        1L -> "ngày mai"
        else -> if (n < 0) "quá ${-n} ngày" else "còn $n ngày"
    }

    fun byDays(mask: Int) = (0..6).filter { mask and (1 shl it) != 0 }.joinToString(", ") { SHORT[it] }
    fun repeat(freq: Freq, byDays: Int) = when (freq) {
        Freq.NONE -> "Không lặp"
        Freq.DAILY -> "Mỗi ngày"
        Freq.WEEKLY -> "Hằng tuần, ${byDays(byDays)}"
    }
    fun remind(offsets: List<Int>) = if (offsets.isEmpty()) "Không nhắc" else offsets.sortedDescending().joinToString(", ") { if (it == 0) "đúng giờ" else "trước ${dur(it)}" }.cap()
    fun String.cap() = replaceFirstChar { it.uppercaseChar() }
}
