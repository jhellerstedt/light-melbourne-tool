package com.jhellerstedt.melbourne.transit

import java.time.Instant
import java.time.ZoneId

private val MELBOURNE = ZoneId.of("Australia/Melbourne")
const val TRANSIT_CALLS_PER_MINUTE = 5
const val TRANSIT_CALLS_PER_MONTH = 1_500
private const val MINUTE_MS = 60_000L

interface QuotaStore {
    var monthKey: String
    var monthCount: Int
}

class MemoryQuotaStore(
    override var monthKey: String = "",
    override var monthCount: Int = 0,
) : QuotaStore

fun encodeQuota(store: QuotaStore): String = "${store.monthKey}|${store.monthCount}"

fun decodeQuota(body: String?): MemoryQuotaStore {
    if (body.isNullOrBlank()) return MemoryQuotaStore()
    val parts = body.split("|")
    val count = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return MemoryQuotaStore(parts.getOrNull(0).orEmpty(), count)
}

class TransitQuota(
    private val store: QuotaStore,
) {
    private val recent = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(now: Instant): Boolean {
        val month = monthKey(now)
        if (store.monthKey != month) {
            store.monthKey = month
            store.monthCount = 0
        }
        val nowMs = now.toEpochMilli()
        while (recent.isNotEmpty() && nowMs - recent.first() >= MINUTE_MS) {
            recent.removeFirst()
        }
        if (recent.size >= TRANSIT_CALLS_PER_MINUTE) return false
        if (store.monthCount >= TRANSIT_CALLS_PER_MONTH) return false
        recent.addLast(nowMs)
        store.monthCount += 1
        return true
    }

    companion object {
        fun monthKey(now: Instant): String {
            val local = now.atZone(MELBOURNE)
            return "%04d-%02d".format(local.year, local.monthValue)
        }
    }
}
