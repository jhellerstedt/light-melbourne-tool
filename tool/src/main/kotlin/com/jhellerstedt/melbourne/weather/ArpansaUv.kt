package com.jhellerstedt.melbourne.weather

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val UTC_STAMP = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
private val MAX_AGE = Duration.ofMinutes(15)
private val MAX_SKEW = Duration.ofMinutes(2)

data class ArpansaReading(
    val index: Double,
    val observedAt: Instant,
    val status: String,
)

fun parseArpansaMelbourne(xml: String): ArpansaReading? {
    val block = melbourneBlock(xml) ?: return null
    val index = tag(block, "index")?.toDoubleOrNull() ?: return null
    val observedAt = tag(block, "utcdatetime")?.let(::parseUtcStamp) ?: return null
    val status = tag(block, "status") ?: return null
    return ArpansaReading(
        index = index,
        observedAt = observedAt,
        status = status,
    )
}

fun currentArpansaUv(reading: ArpansaReading?, now: Instant): Double? {
    if (reading == null) return null
    if (!reading.status.equals("ok", ignoreCase = true)) return null
    if (!reading.index.isFinite()) return null
    val age = Duration.between(reading.observedAt, now)
    if (age > MAX_AGE) return null
    if (age < MAX_SKEW.negated()) return null
    return reading.index
}

fun MelbourneWeather.withArpansaUv(reading: ArpansaReading?, now: Instant): MelbourneWeather {
    val current = currentArpansaUv(reading, now) ?: return this
    return copy(currentUvClearSky = current)
}

private fun melbourneBlock(xml: String): String? {
    val start = Regex(
        """<location\b[^>]*\bid\s*=\s*["']Melbourne["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    ).find(xml) ?: return null
    val end = xml.indexOf("</location>", start.range.last, ignoreCase = true)
    if (end < 0) return null
    return xml.substring(start.range.first, end)
}

private fun tag(block: String, name: String): String? {
    val match = Regex(
        """<$name\b[^>]*>([^<]*)</$name>""",
        setOf(RegexOption.IGNORE_CASE),
    ).find(block) ?: return null
    return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
}

private fun parseUtcStamp(value: String): Instant? {
    return runCatching {
        LocalDateTime.parse(value.trim(), UTC_STAMP).toInstant(ZoneOffset.UTC)
    }.getOrNull()
}
