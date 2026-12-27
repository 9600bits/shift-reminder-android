package com.shiftreminder.app

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.LocalDate
import org.json.JSONObject

data class HolidaySyncResult(val holidays: Map<LocalDate, HolidayInfo>, val message: String)

class HolidayRepository(private val context: Context) {
    private val store = HolidayStore(context)

    fun cachedYear(year: Int): Map<LocalDate, HolidayInfo> {
        return store.holidays(year) + bundled(year)
    }

    private fun bundled(year: Int): Map<LocalDate, HolidayInfo> =
        runCatching {
                context.assets.open("$year.json").bufferedReader().use { parseDays(it.readText()) }
            }
            .getOrDefault(emptyMap())

    private fun parseDays(body: String): Map<LocalDate, HolidayInfo> {
        val items = JSONObject(body).getJSONArray("days")
        return (0 until items.length()).associate { i ->
            val row = items.getJSONObject(i)
            val date = LocalDate.parse(row.getString("date"))
            date to HolidayInfo(date, row.getString("name"), row.getBoolean("isOffDay"))
        }
    }

    fun refreshYear(year: Int): HolidaySyncResult {
        val failures = mutableListOf<String>()
        holidaySources(year).forEach { source ->
            val result = runCatching {
                val body = fetchJson(source.url)
                val holidays = source.parse(body)
                if (holidays.isEmpty()) error("empty response")
                holidays
            }
            result
                .onSuccess { holidays ->
                    store.setHolidays(year, holidays)
                    return HolidaySyncResult(holidays + bundled(year), "节假日已更新（${source.name}）")
                }
                .onFailure { error ->
                    failures += "${source.name}: ${error.message ?: error::class.java.simpleName}"
                }
        }
        throw IllegalStateException("全部节假日源失败：${failures.joinToString("；")}")
    }

    private fun holidaySources(year: Int): List<HolidaySource> {
        return listOf(
            HolidaySource(
                name = "holiday-cn",
                url = "https://raw.githubusercontent.com/NateScarlet/holiday-cn/master/$year.json",
                parse = { parseDays(it) },
            ),
            HolidaySource(
                name = "Timor",
                url = "https://timor.tech/api/holiday/year/$year/?type=Y&week=N",
                parse = { parseTimorResponse(year, it) },
            ),
            HolidaySource(
                name = "JieJiaRi",
                url = "https://api.jiejiariapi.com/v1/holidays/$year",
                parse = { parseJieJiaRiResponse(it) },
            ),
        )
    }

    private fun fetchJson(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 4500
        connection.readTimeout = 4500
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "ShiftReminderAndroid/1.0")

        return connection.use {
            if (responseCode !in 200..299) {
                val errorBody =
                    errorStream
                        ?.bufferedReader(StandardCharsets.UTF_8)
                        ?.use { it.readText() }
                        .orEmpty()
                throw IllegalStateException("HTTP $responseCode ${errorBody.take(80)}".trim())
            }
            inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader -> reader.readText() }
        }
    }

    private fun parseTimorResponse(year: Int, body: String): Map<LocalDate, HolidayInfo> {
        val root = JSONObject(body)
        val holidayObject = root.optJSONObject("holiday") ?: return emptyMap()
        val result = linkedMapOf<LocalDate, HolidayInfo>()
        holidayObject.keys().forEach { key ->
            val item = holidayObject.optJSONObject(key) ?: return@forEach
            val dateText = item.optString("date").ifBlank { "$year-$key" }
            val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return@forEach
            val name = item.optString("name", "节假日")
            val isHoliday = item.optBoolean("holiday", false)
            result[date] = HolidayInfo(date, name, isHoliday)
        }
        return result
    }

    private fun parseJieJiaRiResponse(body: String): Map<LocalDate, HolidayInfo> {
        val root = JSONObject(body)
        val result = linkedMapOf<LocalDate, HolidayInfo>()
        root.keys().forEach { key ->
            val item = root.optJSONObject(key) ?: return@forEach
            val date =
                runCatching { LocalDate.parse(item.optString("date", key)) }.getOrNull()
                    ?: return@forEach
            val isHoliday = item.optBoolean("isOffDay", false)
            val isWeekend =
                date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
            if (isHoliday || isWeekend) {
                result[date] = HolidayInfo(date, item.optString("name", "节假日"), isHoliday)
            }
        }
        return result
    }

    private data class HolidaySource(
        val name: String,
        val url: String,
        val parse: (String) -> Map<LocalDate, HolidayInfo>,
    )
}

private class HolidayStore(context: Context) {
    private val prefs = context.getSharedPreferences("holiday_store", Context.MODE_PRIVATE)

    fun holidays(year: Int): Map<LocalDate, HolidayInfo> {
        val saved = prefs.getString("holidays_$year", null).orEmpty()
        if (saved.isBlank()) return emptyMap()
        return saved
            .split("|")
            .mapNotNull { item ->
                val parts = item.split("~")
                if (parts.size != 3) return@mapNotNull null
                val date =
                    runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return@mapNotNull null
                val name = decode(parts[1])
                val isHoliday = parts[2] == "1"
                date to HolidayInfo(date, name, isHoliday)
            }
            .toMap()
    }

    fun setHolidays(year: Int, holidays: Map<LocalDate, HolidayInfo>) {
        val saved =
            holidays.values
                .sortedBy { it.date }
                .joinToString("|") { info ->
                    "${info.date}~${encode(info.name)}~${if (info.isHoliday) "1" else "0"}"
                }
        prefs.edit().putString("holidays_$year", saved).apply()
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }

    private fun decode(value: String): String {
        return URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }
}

private inline fun <T : HttpURLConnection, R> T.use(block: T.() -> R): R {
    return try {
        block()
    } finally {
        disconnect()
    }
}
