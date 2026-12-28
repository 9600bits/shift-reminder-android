package com.shiftreminder.app

import com.google.gson.TypeAdapter
import com.google.gson.annotations.JsonAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import java.time.LocalDate

@ConsistentCopyVisibility
@JsonAdapter(WorkplaceAdapter::class)
data class Workplace private constructor(val label: String) {
    companion object {
        val SITE = Workplace("现场上班")
        val HOME = Workplace("居家上班")
        val TRIP = Workplace("出差")
        val defaults = listOf(SITE, HOME)
        val builtIn = defaults + TRIP

        fun custom(label: String): Workplace {
            require(label == label.trim() && label.isNotEmpty() && label.length <= 16)
            require(
                label.none { it.isISOControl() } &&
                    label != "自动" &&
                    builtIn.none { it.label == label }
            )
            return Workplace(label)
        }
    }
}

// Existing single-day overrides are enum names. Rules used four booleans through v3.2.1.
open class WorkplaceAdapter : TypeAdapter<Workplace>() {
    override fun read(input: JsonReader): Workplace {
        require(input.peek() == JsonToken.STRING)
        return when (val key = input.nextString()) {
            "SITE" -> Workplace.SITE
            "HOME" -> Workplace.HOME
            "TRIP" -> Workplace.TRIP
            else -> {
                require(key.startsWith("custom:"))
                Workplace.custom(key.removePrefix("custom:"))
            }
        }
    }

    override fun write(output: JsonWriter, value: Workplace) {
        output.value(
            when (value) {
                Workplace.SITE -> "SITE"
                Workplace.HOME -> "HOME"
                Workplace.TRIP -> "TRIP"
                else -> "custom:" + value.label
            }
        )
    }
}

class RulePlaceAdapter : WorkplaceAdapter() {
    override fun read(input: JsonReader): Workplace =
        if (input.peek() == JsonToken.BOOLEAN) {
            if (input.nextBoolean()) Workplace.HOME else Workplace.SITE
        } else super.read(input).also { require(it != Workplace.TRIP) }

    override fun write(output: JsonWriter, value: Workplace) {
        if (value in Workplace.defaults) output.value(value == Workplace.HOME)
        else super.write(output, value)
    }
}

enum class WorkDay(val title: String) {
    REGULAR("普通工作日"),
    WEEKEND("周六和周日"),
    HOLIDAY("节假日及放假期间"),
    MAKEUP("调休补班日"),
}

data class LocationRule(
    @field:JsonAdapter(RulePlaceAdapter::class) val regular: Workplace = Workplace.SITE,
    @field:JsonAdapter(RulePlaceAdapter::class) val weekend: Workplace = Workplace.SITE,
    @field:JsonAdapter(RulePlaceAdapter::class) val holiday: Workplace = Workplace.SITE,
    @field:JsonAdapter(RulePlaceAdapter::class) val makeup: Workplace = Workplace.SITE,
) {
    fun resolve(day: LocalDate, info: HolidayInfo?): Workplace =
        when {
            info != null -> if (info.isHoliday) holiday else makeup
            day.dayOfWeek.value >= 6 -> weekend
            else -> regular
        }

    operator fun get(key: WorkDay) =
        when (key) {
            WorkDay.REGULAR -> regular
            WorkDay.WEEKEND -> weekend
            WorkDay.HOLIDAY -> holiday
            WorkDay.MAKEUP -> makeup
        }

    fun assign(key: WorkDay, place: Workplace) =
        when (key) {
            WorkDay.REGULAR -> copy(regular = place)
            WorkDay.WEEKEND -> copy(weekend = place)
            WorkDay.HOLIDAY -> copy(holiday = place)
            WorkDay.MAKEUP -> copy(makeup = place)
        }

    companion object {
        fun all(place: Workplace) = LocationRule(place, place, place, place)
    }
}

val Board.locations
    get() = Workplace.defaults + customPlaces.orEmpty()

fun Board.addPlace(place: Workplace): Board {
    require(place !in Workplace.builtIn && locations.none { it.label.equals(place.label, true) })
    return copy(customPlaces = customPlaces.orEmpty() + place)
}

// Change every reference together, including snapshots used when canceling or repaying a trade.
fun Board.replacePlace(old: Workplace, replacement: Workplace?): Board {
    require(old in customPlaces.orEmpty() && old !in Workplace.builtIn)
    require(
        replacement == null ||
            (replacement !in Workplace.builtIn &&
                locations.none { it != old && it.label.equals(replacement.label, true) })
    )
    val target = replacement ?: Workplace.SITE
    fun update(duty: Duty): Duty {
        val rule =
            WorkDay.entries.fold(duty.rule) { r, key ->
                if (r[key] == old) r.assign(key, target) else r
            }
        return if (rule == duty.rule) duty else duty.copy(rule = rule)
    }
    fun change(c: Change) =
        c.copy(duty = update(c.duty), place = if (c.place == old) target else c.place)
    fun leg(l: Leg) = l.copy(before = change(l.before), after = change(l.after))
    return copy(
        customPlaces =
            customPlaces
                .orEmpty()
                .mapNotNull { if (it == old) replacement else it }
                .ifEmpty { null },
        duties = duties.map(::update),
        changes = changes.mapValues { change(it.value) },
        trades = trades.map { it.copy(first = leg(it.first), payback = it.payback?.let(::leg)) },
    )
}

// A rule share omits unused names and names that appear only in private trade history.
fun Board.withUsedPlaces(): Board {
    val used =
        duties.flatMap { d -> WorkDay.entries.map { d.rule[it] } }.toSet() +
            changes.values.mapNotNull { it.place }
    return copy(customPlaces = customPlaces?.filter { it in used }?.ifEmpty { null })
}

// A one-day time override may contain an old rule. Always preview today's current rule.
fun Board.editableDuty(saved: Change?, entry: ShiftEntry): Duty {
    if (saved == null || entry.trade != null) return entry.type
    val current = duty(saved.duty.id)
    return if (saved.followDuty) current else saved.duty.copy(rule = current.rule)
}

fun Board.updateTradePlace(day: LocalDate, place: Workplace?): Board {
    val active = requireNotNull(trade(day))
    require(place == null || place in locations)
    fun update(leg: Leg) =
        if (leg.date == day.toString() && !leg.after.duty.off)
            leg.copy(after = leg.after.copy(place = place))
        else leg
    return copy(
        trades =
            trades.map {
                if (it.id == active.id)
                    it.copy(first = update(it.first), payback = it.payback?.let(::update))
                else it
            }
    )
}
