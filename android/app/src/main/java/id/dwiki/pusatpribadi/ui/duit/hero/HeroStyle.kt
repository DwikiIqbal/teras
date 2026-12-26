package id.dwiki.pusatpribadi.ui.duit.hero

import id.dwiki.pusatpribadi.data.remote.DayDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import kotlin.math.roundToInt

/** Top-of-Duit styles chosen in Kustomisasi (spec 2026-12-12 §7). J keeps the Plan 2c Keluar/Masuk card. */
enum class HeroStyle(val id: String, val label: String) {
    A("A", "Pita kategori"),
    B("B", "Kalender titik"),
    C("C", "Busur budget"),
    D("D", "Garis laju"),
    E("E", "Cincin batas"),
    F("F", "Ubin kategori"),
    G("G", "Bar harian"),
    H("H", "Amplop sisa"),
    I("I", "Teras & matahari"),
    J("J", "Arus keluar/masuk");

    val needsLimitGoal: Boolean get() = this == E || this == H

    companion object {
        fun fromId(id: String?): HeroStyle = entries.firstOrNull { it.id == id } ?: C
    }
}

fun effectiveStyle(style: HeroStyle, goals: List<GoalDto>): HeroStyle =
    if (style.needsLimitGoal && goals.none { it.type == "limit" && !it.archived }) HeroStyle.C else style

/** End-of-month guess: average daily spending so far × days in the month. */
fun projection(days: List<DayDto>, daysInMonth: Int): Long {
    if (days.isEmpty()) return 0
    return days.sumOf { it.spent } * daysInMonth / days.size
}

fun paceText(pace: String?, usedPct: Double?, elapsedPct: Double): String {
    if (pace == null || usedPct == null) return "Atur budget bulanan"
    val word = when (pace) { "aman" -> "aman"; "agak_ngebut" -> "agak ngebut"; else -> "kebablasan" }
    return "Waktu ${elapsedPct.roundToInt()}% · pengeluaran ${usedPct.roundToInt()}% → $word"
}

fun paceCompactText(pace: String?, usedPct: Double?, elapsedPct: Double): String {
    if (pace == null || usedPct == null) return "Atur budget bulanan"
    val word = when (pace) { "aman" -> "aman"; "agak_ngebut" -> "agak ngebut"; else -> "kebablasan" }
    return "Waktu ${elapsedPct.roundToInt()}% · $word"
}
