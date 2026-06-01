package com.shiftreminder.app

import java.time.LocalTime

data class AlarmItem(
    val id: String,
    val title: String,
    val time: LocalTime
)
