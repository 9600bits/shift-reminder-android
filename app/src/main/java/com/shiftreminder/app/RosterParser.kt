package com.shiftreminder.app

import java.text.Normalizer
import java.time.YearMonth
import kotlin.math.abs

// All positions refer to the selected screenshot, not to the screen displaying the review.
internal data class ScanWord(
    val text: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
) {
    val left
        get() = x - w / 2

    val right
        get() = x + w / 2

    fun transpose() = ScanWord(text, y, x, h, w)

    fun part(value: String, from: Int, to: Int): ScanWord {
        val unit = w / text.length
        return copy(text = value, x = left + unit * (from + to) / 2, w = unit * (to - from))
    }
}

internal enum class RosterFormat(val label: String) {
    ROW("每人一行"),
    COLUMN("每人一列"),
    NAMES("按姓名找值班"),
    GRID_NAMES("多人月历"),
    CALENDAR("个人月历"),
    LIST("日期清单"),
    SEQUENCE("无日期班序"),
}

internal data class PersonSchedule(
    val name: String,
    val source: String,
    val codes: Map<Int, String>,
    val uncertain: Set<Int> = emptySet(),
)

internal data class ScanTable(
    val month: YearMonth?,
    val options: Map<RosterFormat, List<PersonSchedule>>,
)

private val aliases =
    mapOf(
        "白" to "DAY",
        "白班" to "DAY",
        "日" to "DAY",
        "日班" to "DAY",
        "D" to "DAY",
        "DAY" to "DAY",
        "夜" to "NIGHT",
        "夜班" to "NIGHT",
        "N" to "NIGHT",
        "NIGHT" to "NIGHT",
        "早" to "EARLY",
        "早班" to "EARLY",
        "E" to "EARLY",
        "中" to "MID",
        "中班" to "MID",
        "M" to "MID",
        "行政" to "ADMIN",
        "行政班" to "ADMIN",
        "行" to "ADMIN",
        "常白班" to "ADMIN",
        "休" to REST,
        "休息" to REST,
        "公休" to REST,
        "轮休" to REST,
        "休一" to REST,
        "休二" to REST,
        "OFF" to REST,
    )

internal fun dutyCode(s: String, board: Board): String? {
    val exact = board.duties.filter { it.short == s || it.name == s }.distinctBy { it.id }
    return when (exact.size) {
        1 -> exact.first().id
        0 -> aliases[s.uppercase()]
        else -> null
    }
}

private val dayPattern =
    Regex(
        """^(?:(?:\d{4}[-./年])?(\d{1,2})[-./月])?(\d{1,2})(?:日|号)?(?:[（(]?[周星]期?[一二三四五六日天][）)]?)?$"""
    )
private val monthPattern = Regex("""(20\d\d)\s*[-./年]\s*(1[012]|0?[1-9])(?!\d)""")
private val shiftPattern = Regex("常白班|行政班?|白班?|夜班?|日班|早班?|中班?|休[息一二]?|公休|轮休|OFF|[A-Z]")
private val ignore =
    Regex("^(日期|班次|值班表|姓名|星期|人员|工号|备注|员工|周[一二三四五六日天]|星期[一二三四五六日天]|[一二三四五六日天]|班表|班|[:：|,，、])$")
private val codePattern = Regex("""[\p{L}\d+\-★○×√/]{1,8}""")

private fun code(text: String) = codePattern.matches(text) && !ignore.matches(text)

private fun dateNumber(s: String, month: Int?): Int? {
    val m = dayPattern.matchEntire(s) ?: return null
    val mm = m.groupValues[1].toIntOrNull()
    if (mm != null && month != null && mm != month) return null
    return m.groupValues[2].toIntOrNull()?.takeIf { it in 1..31 }
}

private typealias LineWords = List<ScanWord>

private fun lines(words: LineWords): List<LineWords> {
    val result = mutableListOf<MutableList<ScanWord>>()
    for (word in words.sortedBy { it.y }) {
        val line = result.lastOrNull()
        if (line == null || abs(line.first().y - word.y) > minOf(line.first().h, word.h) * .62f)
            result.add(mutableListOf(word))
        else line.add(word)
    }
    return result.map { it.sortedBy(ScanWord::x) }
}

// ML Kit sometimes groups adjacent single-character shifts and numerals into a single element.
private fun expand(word: ScanWord): LineWords {
    val s = word.text
    if (s.any { it.isWhitespace() })
        return Regex("""\S+""")
            .findAll(s)
            .flatMap { expand(word.part(it.value, it.range.first, it.range.last + 1)) }
            .toList()
    if (
        s.length < 2 ||
            aliases.containsKey(s) ||
            dayPattern.matches(s) ||
            s.all { it.isUpperCase() } && s.length > 2 && s.any { it !in "DNME" }
    )
        return listOf(word)
    if (s.all { it.isDigit() } && s.length in 3..54) {
        for (i in 1..29) {
            var at = 0
            val digits = mutableListOf<ScanWord>()
            for (n in i..31) {
                val d = n.toString()
                if (!s.startsWith(d, at)) break
                digits += word.part(d, at, at + d.length)
                at += d.length
            }
            if (at == s.length && digits.size >= 3) return digits
        }
    }
    val pair = Regex("""^(\d{1,2}[日号]?)([白早夜中休行][班息]?|[A-Z])$""").matchEntire(s)
    if (pair != null) {
        val k = pair.groupValues[1].length
        return listOf(word.part(s.take(k), 0, k), word.part(s.drop(k), k, s.length))
    }
    val dated = Regex("""^(\d{1,2}月\d{1,2}日?|\d{1,2}日)(.+)$""").matchEntire(s)
    if (dated != null) {
        val k = dated.groupValues[1].length
        return listOf(word.part(s.take(k), 0, k)) + expand(word.part(s.drop(k), k, s.length))
    }
    val pieces = shiftPattern.findAll(s).toList()
    if (pieces.size >= 2 && pieces.joinToString("") { it.value } == s)
        return pieces.map { word.part(it.value, it.range.first, it.range.last + 1) }
    if (
        pieces.size >= 2 &&
            pieces.first().range.first in 2..5 &&
            pieces.joinToString("") { it.value } == s.drop(pieces.first().range.first)
    ) {
        val n = pieces.first().range.first
        return listOf(word.part(s.take(n), 0, n)) +
            pieces.map { word.part(it.value, it.range.first, it.range.last + 1) }
    }
    return listOf(word)
}

private fun clean(words: LineWords): List<LineWords> {
    val raw =
        words.mapNotNull { w ->
            val t = Normalizer.normalize(w.text, Normalizer.Form.NFKC).trim().trim('|', '丨')
            if (t.isEmpty() || w.w <= 0 || w.h <= 0) null else w.copy(text = t)
        }
    return lines(raw).map { row ->
        val merged = mutableListOf<ScanWord>()
        for (w in row) {
            val last = merged.lastOrNull()
            val combined = last?.text.orEmpty() + w.text
            val gap = if (last != null) w.left - last.right else Float.MAX_VALUE
            val join =
                last != null &&
                    gap in (-.2f * w.h)..(.34f * w.h) &&
                    (combined in aliases ||
                        dayPattern.matches(combined) && !last.text.last().isDigit() ||
                        (last.text !in aliases &&
                            w.text !in aliases &&
                            combined.length <= 4 &&
                            combined.all { it in '一'..'龥' }))
            if (join)
                merged[merged.lastIndex] =
                    last.copy(
                        text = combined,
                        x = (last.left + w.right) / 2,
                        w = w.right - last.left,
                    )
            else merged += w
        }
        merged.flatMap(::expand)
    }
}

private data class DayMark(val day: Int, val pos: ScanWord)

private fun marks(row: LineWords, month: Int?): List<DayMark> {
    val dates = row.mapNotNull { w -> dateNumber(w.text, month)?.let { DayMark(it, w) } }
    // Ignore leading row numbers or previous-month dates when the sequence restarts at 1.
    val start = dates.indexOfFirst { it.day == 1 }.takeIf { it >= 0 } ?: 0
    val increasing = mutableListOf<DayMark>()
    for (d in dates.drop(start)) if (d.day > (increasing.lastOrNull()?.day ?: 0)) increasing += d
    return increasing
}

private fun spacing(dates: List<DayMark>): Float {
    val gaps = dates.zipWithNext { a, b -> (b.pos.x - a.pos.x) / (b.day - a.day) }.sorted()
    return gaps.getOrNull(gaps.size / 2) ?: (dates.first().pos.h * 2.5f)
}

private class Picks {
    private val codes = sortedMapOf<Int, String>()
    private val conflicts = mutableSetOf<Int>()

    fun add(day: Int, token: String) {
        if (day !in 1..31 || !code(token) || day in conflicts) return
        if (day in codes && codes[day] != token) {
            codes.remove(day)
            conflicts += day
        } else codes[day] = token
    }

    fun build(label: String, source: String) =
        PersonSchedule(label, source, codes.toMap(), conflicts.toSet())
}

private fun tableRows(rows: List<LineWords>, month: Int?, vertical: Boolean): List<PersonSchedule> {
    val result = mutableListOf<PersonSchedule>()
    var header = emptyList<DayMark>()
    var step = 0f
    for ((index, row) in rows.withIndex()) {
        val dates = marks(row, month)
        if (
            dates.size >= 2 &&
                dates.size >= row.size / 2 &&
                (dates.size >= 3 || row.none { it.text in aliases })
        ) {
            header = dates
            step = spacing(header)
            continue
        }
        if (header.isEmpty()) continue
        val edge = header.first().pos.x - step * .48f
        val name =
            row.filter { it.x < edge && !ignore.matches(it.text) }
                .joinToString("") { it.text }
                .take(20)
        val found = Picks()
        for (w in row.filter { it.x >= edge && code(it.text) }) {
            val d = header.minBy { abs(it.pos.x - w.x) }
            if (abs(w.x - d.pos.x) < step * .47f) found.add(d.day, w.text)
        }
        val loc = "第${index+1}" + if (vertical) "列" else "行"
        val pick = found.build(name.ifBlank { loc }, loc)
        if (pick.codes.isNotEmpty()) result += pick
    }
    return result
}

private fun cleanNames(text: String) =
    text.split(Regex("""[\s、,，/;；+&]+""")).filter {
        it.length in 2..18 &&
            !ignore.matches(it) &&
            it !in aliases &&
            it.any(Char::isLetter) &&
            it.none(Char::isDigit) &&
            !it.endsWith("班") &&
            !it.endsWith("表")
    }

private fun namedRoster(rows: List<LineWords>, month: Int?): List<PersonSchedule> {
    val result = linkedMapOf<String, Picks>()
    fun add(name: String, day: Int, shift: String) {
        result.getOrPut(name) { Picks() }.add(day, shift)
    }
    var headers = emptyList<ScanWord>()
    var days = emptyList<DayMark>()
    for (row in rows) {
        val dates = marks(row, month)
        if (dates.size >= 2) {
            days = dates
            continue
        }
        val first = row.first()
        if (dates.isEmpty()) {
            if (
                days.isNotEmpty() &&
                    (first.text in aliases ||
                        first.text.endsWith("班") ||
                        first.text == "值班人员" ||
                        first.text == "值班人")
            ) {
                for (w in row.drop(1)) {
                    val d = days.minBy { abs(it.pos.x - w.x) }
                    if (abs(w.x - d.pos.x) < spacing(days) * .48f)
                        cleanNames(w.text).forEach { add(it, d.day, first.text) }
                }
            }
            val roles =
                row.filter {
                    it.text in aliases || it.text.endsWith("班") || it.text in listOf("值班人", "值班人员")
                }
            if (roles.isNotEmpty()) headers = roles
            continue
        }
        val d = dates.first()
        val other = row.filter { it != d.pos && !ignore.matches(it.text) }
        val explicit =
            other.singleOrNull {
                it.text in aliases || it.text.endsWith("班") || it.text.matches(Regex("[A-Z]"))
            }
        for (w in other) {
            val role = headers.minByOrNull { abs(w.x - it.x) }
            val label =
                explicit?.text
                    ?: role?.text?.takeIf { abs(w.x - role.x) < maxOf(role.w, w.w) * 1.2f }
                    ?: "值班"
            if (w != explicit && w.text !in listOf("值班人员", "值班人", "白班人员", "夜班人员"))
                cleanNames(w.text).forEach { add(it, d.day, label) }
        }
    }
    return result
        .map { (name, picks) -> picks.build(name, "值班人员") }
        .filter { it.codes.isNotEmpty() }
}

// Only the first row can start with trailing dates of the previous month. Once
// the current month has begun, stop at the next rollover, preserving the last week.
private fun calendarHeaders(rows: List<LineWords>, month: Int?): List<Pair<Int, List<DayMark>>> {
    val weeks = mutableListOf<Pair<Int, List<DayMark>>>()
    for ((index, row) in rows.withIndex()) {
        val dates = row.mapNotNull { w -> dateNumber(w.text, month)?.let { DayMark(it, w) } }
        if (dates.isEmpty()) continue
        if (weeks.isNotEmpty()) {
            val rollover = dates.indexOfFirst { it.day == 1 }
            if (
                rollover >= 0 &&
                    (dates.take(rollover).any { it.day >= 22 } ||
                        weeks.last().second.lastOrNull()?.day?.let { it >= 22 } == true)
            ) {
                val tail = dates.take(rollover)
                if (tail.isNotEmpty() && tail.zipWithNext().all { (a, b) -> a.day < b.day })
                    weeks += index to tail
                // Include an empty boundary so the last day's shift cannot come from another week.
                if (tail.isEmpty()) weeks += index to emptyList<DayMark>()
                break
            }
        }
        weeks += index to marks(row, month)
    }
    return weeks
}

private fun calendar(rows: List<LineWords>, month: Int?): PersonSchedule {
    val out = Picks()
    val header = calendarHeaders(rows, month)
    val pitch =
        header.map { it.second }.filter { it.size in 2..7 }.maxByOrNull { it.size }?.let(::spacing)
    for ((i, item) in header.withIndex()) {
        val (index, dates) = item
        if (dates.size !in 1..7) continue
        val next = header.getOrNull(i + 1)?.first ?: rows.size
        val step = if (dates.size == 1 && pitch != null) pitch else spacing(dates)
        for (line in rows.subList(index + 1, next)) {
            for (w in
                line.filter {
                    it.text in aliases || it.text.length == 1 && it.text.first() in 'A'..'Z'
                }) {
                val d = dates.minBy { abs(it.pos.x - w.x) }
                if (abs(w.x - d.pos.x) < step * .48f && w.y - d.pos.y < step * 1.6f)
                    out.add(d.day, w.text)
            }
        }
    }
    return out.build("个人月历", "按日期位置匹配")
}

private fun calendarNames(rows: List<LineWords>, month: Int?): List<PersonSchedule> {
    val names = linkedMapOf<String, Picks>()
    val headers = calendarHeaders(rows, month)
    val weeks = headers.filter { it.second.size in 1..7 }
    if (
        weeks.size < 2 ||
            weeks.zipWithNext().any { (a, b) -> a.second.last().day >= b.second.first().day }
    )
        return emptyList()
    val pitch = weeks.maxBy { it.second.size }.second.let(::spacing)
    for ((i, week) in weeks.withIndex()) {
        val (index, dates) = week
        val end =
            weeks.getOrNull(i + 1)?.first
                ?: headers.lastOrNull { it.second.isEmpty() }?.first
                ?: rows.size
        for (row in rows.subList(index + 1, end)) {
            for (d in dates) {
                val tokens =
                    row.filter {
                            abs(it.x - d.pos.x) < pitch * .5f && it.y - d.pos.y < pitch * 1.8f
                        }
                        .map { it.text }
                val label = tokens.singleOrNull { it in aliases } ?: "值班"
                for (token in tokens) {
                    val match = Regex("""^(白班?|夜班?|中班?|早班?|值班)[:：](.+)$""").matchEntire(token)
                    val role = match?.groupValues?.get(1) ?: label
                    val value = match?.groupValues?.get(2) ?: token
                    if (value.matches(Regex("初.|十.|廿.|三十|[正冬腊一二三四五六七八九十]月|春节|元旦|清明|冬至|夏至|小寒|大寒")))
                        continue
                    cleanNames(value).forEach { names.getOrPut(it) { Picks() }.add(d.day, role) }
                }
            }
        }
    }
    return names
        .map { (name, picks) -> picks.build(name, "月历值班人员") }
        .filter { it.codes.isNotEmpty() }
}

private fun dateList(rows: List<LineWords>, month: Int?): PersonSchedule {
    val result = Picks()
    for (row in rows) {
        val dates = marks(row, month)
        if (row.any { cleanNames(it.text).isNotEmpty() }) continue
        for ((i, d) in dates.withIndex()) {
            val words =
                row.filter {
                    it.x > d.pos.x &&
                        it.x < (dates.getOrNull(i + 1)?.pos?.x ?: Float.MAX_VALUE) &&
                        code(it.text) &&
                        dateNumber(it.text, month) == null
                }
            val shift = words.singleOrNull { it.text in aliases } ?: words.singleOrNull()
            if (shift != null && (shift.text in aliases || shift.text.length == 1))
                result.add(d.day, shift.text)
        }
    }
    return result.build("个人清单", "日期和班次在同一行")
}

internal fun parseRoster(words: List<ScanWord>): ScanTable {
    val rows = clean(words)
    val month =
        rows.firstNotNullOfOrNull { row ->
            monthPattern.find(row.joinToString("") { it.text })?.let {
                YearMonth.of(it.groupValues[1].toInt(), it.groupValues[2].toInt())
            }
        }
    val options = linkedMapOf<RosterFormat, List<PersonSchedule>>()
    fun put(f: RosterFormat, list: List<PersonSchedule>) {
        if (list.isNotEmpty()) options[f] = list
    }
    val names = namedRoster(rows, month?.monthValue)
    val horizontal = tableRows(rows, month?.monthValue, false)
    val vertical = tableRows(lines(rows.flatten().map { it.transpose() }), month?.monthValue, true)
    val cal = calendar(rows, month?.monthValue)
    val list = dateList(rows, month?.monthValue)
    if (
        names.isNotEmpty() &&
            rows.any { row ->
                row.any { it.text.endsWith("班") || it.text == "值班人" } &&
                    row.any { it.text in listOf("日期", "值班", "白班", "夜班") }
            }
    )
        put(RosterFormat.NAMES, names)
    val weeks = rows.count { marks(it, month?.monthValue).size in 3..7 }
    if (weeks >= 2) {
        val grid = calendarNames(rows, month?.monthValue)
        put(RosterFormat.GRID_NAMES, grid)
        if (cal.codes.size >= 4) put(RosterFormat.CALENDAR, listOf(cal))
    }
    put(RosterFormat.ROW, horizontal)
    put(RosterFormat.COLUMN, vertical)
    if (cal.codes.isNotEmpty() && horizontal.isEmpty() && vertical.isEmpty())
        put(RosterFormat.CALENDAR, listOf(cal))
    if (list.codes.isNotEmpty()) put(RosterFormat.LIST, listOf(list))
    put(RosterFormat.NAMES, names)
    val sequences =
        rows.mapIndexedNotNull { idx, row ->
            val first = row.indexOfFirst { it.text in aliases || it.text.matches(Regex("[A-Z]")) }
            if (first < 0 || row.size - first < 2 || marks(row, null).isNotEmpty())
                return@mapIndexedNotNull null
            val label = row.take(first).joinToString("") { it.text }.take(16)
            val seq = row.drop(first).take(31)
            if (seq.any { !code(it.text) }) return@mapIndexedNotNull null
            PersonSchedule(
                label.ifBlank { "第${idx+1}行" },
                "第${idx+1}行",
                seq.mapIndexed { i, w -> i + 1 to w.text }.toMap(),
            )
        }
    put(RosterFormat.SEQUENCE, sequences)
    return ScanTable(month, options)
}

internal fun makeScanDraft(
    base: Board,
    month: YearMonth,
    results: Map<Int, String>,
    mapping: Map<String, String?>,
    firstDay: Int,
): Board {
    val dates =
        results
            .mapNotNull { (day, token) ->
                val n = day + firstDay - 1
                if (n !in 1..month.lengthOfMonth()) return@mapNotNull null
                val duty =
                    base.duties.firstOrNull { it.id == mapping[token] } ?: return@mapNotNull null
                month.atDay(n).toString() to Change(duty, followDuty = true)
            }
            .toMap()
    return base.copy(changes = dates)
}

internal fun scanBase(current: Board?, month: YearMonth): Board {
    val blank = Template.MANUAL.create(month.atDay(1))
    val duties =
        (current?.duties ?: blank.duties).map {
            it.copy(
                wake = null,
                punch = null,
                alarms = emptyList(),
                previousAdvance = null,
                advance = 60,
            )
        }
    return blank
        .copy(
            name = "${month.year}年${month.monthValue}月排班",
            duties = duties,
            customPlaces = current?.customPlaces,
        )
        .withUsedPlaces()
}
