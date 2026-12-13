package com.anhemmadrid.hydratracker

import com.anhemmadrid.hydratracker.data.Entry
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToLong

// Rules from docs/design/Hydra-Tracker-Dac-Ta-Trien-Khai.md (ported from demo/demo.js).

enum class Kind(val label: String) {
    WATER("Nước"), MILK("Sữa"), SUPPLEMENT("Thuốc bổ");

    val lower get() = label.lowercase()
}

const val GOAL_MIN = 50
const val GOAL_MAX = 10_000
const val CUP_MIN = 50
const val CUP_MAX = 2_000

fun dateKey(date: LocalDate = LocalDate.now()): String = date.toString() // yyyy-MM-dd

private val weekdays = listOf("Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật")

fun formatDate(date: LocalDate): String = "${weekdays[date.dayOfWeek.value - 1]}, ${date.dayOfMonth} tháng ${date.monthValue}"

fun formatTime(t: LocalDateTime): String = "%02d:%02d".format(t.hour, t.minute)

/** 1500 -> "1.500" */
fun formatInt(n: Int): String = n.toString().reversed().chunked(3).joinToString(".").reversed()

/** Cups with max 3 decimals and a comma: 1500/200 -> "7,5". */
fun formatCups(ml: Int, cup: Int): String {
    val thousandths = (ml.toDouble() / cup * 1000).roundToLong()
    val whole = thousandths / 1000
    val frac = (thousandths % 1000).toString().padStart(3, '0').trimEnd('0')
    return if (frac.isEmpty()) "$whole" else "$whole,$frac"
}

/** "7,5" or "7.5" (max 3 decimals) -> ml, or null if invalid / out of goal range. */
fun cupsToMl(text: String, cup: Int): Int? {
    val t = text.trim()
    if (!Regex("^[0-9]{1,6}(?:[.,][0-9]{1,3})?$").matches(t)) return null
    val ml = (t.replace(',', '.').toDouble() * cup).roundToLong()
    return if (ml in GOAL_MIN..GOAL_MAX) ml.toInt() else null
}

fun parseIntIn(text: String, range: IntRange): Int? =
    text.trim().takeIf { Regex("^[0-9]{1,6}$").matches(it) }?.toInt()?.takeIf { it in range }

data class Amount(val cups: Int = 0, val ml: Int = 0)
data class Totals(val water: Amount, val milk: Amount, val supplement: Int)

fun totalsFor(entries: List<Entry>, day: String = dateKey()): Totals {
    var water = Amount()
    var milk = Amount()
    var supplement = 0
    for (e in entries) {
        if (e.day != day) continue
        when (e.kind) {
            Kind.SUPPLEMENT -> supplement++
            Kind.WATER -> water = Amount(water.cups + e.cups, water.ml + e.cups * e.cup)
            Kind.MILK -> milk = Amount(milk.cups + e.cups, milk.ml + e.cups * e.cup)
        }
    }
    return Totals(water, milk, supplement)
}

fun hasMixedCups(entries: List<Entry>, cup: Int, day: String = dateKey()) =
    entries.any { it.kind == Kind.WATER && it.day == day && it.cup != cup }

/** 0..1, capped at full while the real total stays. */
fun levelFraction(waterMl: Int, goalMl: Int): Float = if (goalMl > 0) min(1f, waterMl.toFloat() / goalMl) else 0f

/** Celebrate once a day, only when a new water entry lifts the total across the goal. */
fun justReachedGoal(beforeMl: Int, afterMl: Int, goalMl: Int, celebratedDay: String, day: String = dateKey()) =
    beforeMl < goalMl && afterMl >= goalMl && celebratedDay != day

private val digits = listOf("không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín")

/** Vietnamese number words: 1500 -> "một nghìn năm trăm". */
fun words(n: Int, leadingHundreds: Boolean = false): String {
    if (n >= 1_000_000) {
        val rest = n % 1_000_000
        return words(n / 1_000_000) + " triệu" + if (rest > 0) " " + words(rest, rest < 1000) else ""
    }
    if (n >= 1000) {
        val rest = n % 1000
        return words(n / 1000) + " nghìn" + if (rest > 0) " " + words(rest, rest < 100) else ""
    }
    if (n >= 100 || leadingHundreds) {
        val rest = n % 100
        return digits[n / 100] + " trăm" + when {
            rest == 0 -> ""
            rest < 10 -> " lẻ " + words(rest)
            else -> " " + words(rest)
        }
    }
    if (n < 10) return digits[n]
    val tens = n / 10
    val unit = n % 10
    val ending = when {
        unit == 1 && tens > 1 -> "mốt"
        unit == 5 -> "lăm"
        unit == 4 && tens > 1 -> "tư"
        else -> digits[unit]
    }
    return (if (tens == 1) "mười" else digits[tens] + " mươi") + if (unit > 0) " $ending" else ""
}

fun spokenAmount(kind: Kind, cups: Int) = "${words(cups)} ly ${kind.lower}"

fun spokenGoal(cups: Double): String = when {
    cups == floor(cups) -> words(cups.toInt()) + " ly nước"
    cups == 0.5 -> "nửa ly nước"
    cups - 0.5 == floor(cups) -> words(floor(cups).toInt()) + " ly rưỡi nước"
    else -> ""
}

fun spokenToday(entries: List<Entry>, day: String = dateKey()): String {
    val t = totalsFor(entries, day)
    val parts = buildList {
        if (t.water.cups > 0) add(spokenAmount(Kind.WATER, t.water.cups))
        if (t.milk.cups > 0) add(spokenAmount(Kind.MILK, t.milk.cups))
        if (t.supplement > 0) add("thuốc bổ, ${words(t.supplement)} lần")
    }
    if (parts.isEmpty()) return "Hôm nay chưa có mục nào được ghi."
    return "Hôm nay đã ghi " + parts.mapIndexed { i, p -> if (i > 0) p.replaceFirstChar { it.uppercase() } else p }.joinToString(". ") + "."
}

fun validTime(text: String) = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$").matches(text.trim())
