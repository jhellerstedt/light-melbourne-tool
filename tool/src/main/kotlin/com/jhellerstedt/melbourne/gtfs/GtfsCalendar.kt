package com.jhellerstedt.melbourne.gtfs

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val GTFS_DATE = DateTimeFormatter.BASIC_ISO_DATE

data class GtfsService(
    val serviceIdx: Int,
    val monday: Boolean,
    val tuesday: Boolean,
    val wednesday: Boolean,
    val thursday: Boolean,
    val friday: Boolean,
    val saturday: Boolean,
    val sunday: Boolean,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val exceptions: Map<LocalDate, Int> = emptyMap(),
)

fun parseGtfsDate(value: String): LocalDate = LocalDate.parse(value, GTFS_DATE)

fun GtfsService.isActiveOn(date: LocalDate): Boolean {
    exceptions[date]?.let { exception ->
        return exception == 1
    }
    if (date.isBefore(startDate) || date.isAfter(endDate)) return false
    return when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> monday
        DayOfWeek.TUESDAY -> tuesday
        DayOfWeek.WEDNESDAY -> wednesday
        DayOfWeek.THURSDAY -> thursday
        DayOfWeek.FRIDAY -> friday
        DayOfWeek.SATURDAY -> saturday
        DayOfWeek.SUNDAY -> sunday
    }
}

fun parseGtfsTimeSeconds(value: String): Int {
    val parts = value.split(":")
    require(parts.size == 3) { "bad GTFS time $value" }
    return parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toInt()
}
