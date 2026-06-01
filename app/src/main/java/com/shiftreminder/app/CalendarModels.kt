package com.shiftreminder.app

import java.time.LocalDate

data class CalendarEventRef(
    val id: Long,
    val date: LocalDate
)
