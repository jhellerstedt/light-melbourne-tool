package com.jhellerstedt.melbourne.gtfs

import android.database.sqlite.SQLiteDatabase
import com.jhellerstedt.melbourne.geo.LatLon
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate

class SqliteTransitStore private constructor(
    private val db: SQLiteDatabase,
    override val flinders: LatLon,
    override val flindersStopIdx: Int,
) : TransitStore {
    private val stopsByIdx: Map<Int, TransitStop> = loadStops()
    private val routesByIdx: Map<Int, TransitRoute> = loadRoutes()
    private val servicesByIdx: Map<Int, GtfsService> = loadServices()
    private val patternStops = mutableMapOf<Int, IntArray>()
    private var cachedStopIdx: Int? = null
    private var cachedTrips: List<PatternTrip> = emptyList()
    private val routeStopsCache = mutableMapOf<Int, Set<Int>>()
    private val stationRoutesCache = mutableMapOf<Int, Set<Int>>()
    private val sharedStationsCache = mutableMapOf<Int, Set<Int>>()

    override fun boardableStops(mode: TransitMode): List<TransitStop> =
        stopsByIdx.values.filter { it.mode == mode && it.boardable }

    override fun stop(stopIdx: Int): TransitStop = stopsByIdx.getValue(stopIdx)

    override fun routes(mode: TransitMode): List<TransitRoute> =
        routesByIdx.values.filter { it.mode == mode }.sortedBy { it.shortName.ifBlank { it.longName } }

    override fun route(routeIdx: Int): TransitRoute = routesByIdx.getValue(routeIdx)

    override fun service(serviceIdx: Int): GtfsService = servicesByIdx.getValue(serviceIdx)

    override fun tripsServing(stopIdx: Int): List<PatternTrip> {
        if (cachedStopIdx == stopIdx) return cachedTrips
        val trips = queryTripsServing(stopIdx)
        cachedStopIdx = stopIdx
        cachedTrips = trips
        return trips
    }

    override fun stopsForRoute(routeIdx: Int): Set<Int> =
        routeStopsCache.getOrPut(routeIdx) { queryStopsForRoute(routeIdx) }

    override fun routesForStation(stopIdx: Int): Set<Int> =
        stationRoutesCache.getOrPut(stopIdx) { queryRoutesForStation(stopIdx) }

    override fun stationsOnSharedRoutes(stopIdx: Int): Set<Int> =
        sharedStationsCache.getOrPut(stopIdx) {
            routesForStation(stopIdx).flatMap { stopsForRoute(it) }.toSet()
        }

    fun close() {
        db.close()
    }

    private fun queryTripsServing(stopIdx: Int): List<PatternTrip> {
        val trips = mutableListOf<PatternTrip>()
        db.rawQuery(
            """
            SELECT t.trip_idx, t.route_idx, t.service_idx, t.pattern_idx, t.headsign, t.departures, p.stop_idxs
            FROM pattern_stops ps
            JOIN trips t ON t.pattern_idx = ps.pattern_idx
            JOIN patterns p ON p.pattern_idx = t.pattern_idx
            WHERE ps.stop_idx = ?
            """.trimIndent(),
            arrayOf(stopIdx.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val patternIdx = cursor.getInt(3)
                trips += PatternTrip(
                    tripIdx = cursor.getInt(0),
                    routeIdx = cursor.getInt(1),
                    serviceIdx = cursor.getInt(2),
                    patternIdx = patternIdx,
                    headsign = cursor.getString(4),
                    departures = unpackInts(cursor.getBlob(5)),
                    stopIdxs = patternStops.getOrPut(patternIdx) { unpackInts(cursor.getBlob(6)) },
                )
            }
        }
        return trips
    }

    private fun queryStopsForRoute(routeIdx: Int): Set<Int> {
        val stops = mutableSetOf<Int>()
        db.rawQuery(
            """
            SELECT DISTINCT stop_idx
            FROM pattern_stops
            WHERE pattern_idx IN (
                SELECT DISTINCT pattern_idx FROM trips WHERE route_idx = ?
            )
            """.trimIndent(),
            arrayOf(routeIdx.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                stops += cursor.getInt(0)
            }
        }
        return stops
    }

    private fun queryRoutesForStation(stopIdx: Int): Set<Int> {
        val routes = mutableSetOf<Int>()
        db.rawQuery(
            """
            SELECT DISTINCT t.route_idx
            FROM pattern_stops ps
            JOIN trips t ON t.pattern_idx = ps.pattern_idx
            WHERE ps.stop_idx = ?
            """.trimIndent(),
            arrayOf(stopIdx.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                routes += cursor.getInt(0)
            }
        }
        return routes
    }

    private fun loadStops(): Map<Int, TransitStop> {
        val stops = mutableMapOf<Int, TransitStop>()
        db.rawQuery(
            "SELECT stop_idx, stop_id, name, lat, lon, mode, boardable FROM stops",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val stop = TransitStop(
                    stopIdx = cursor.getInt(0),
                    stopId = cursor.getString(1),
                    name = cursor.getString(2),
                    latitude = cursor.getDouble(3),
                    longitude = cursor.getDouble(4),
                    mode = modeOf(cursor.getInt(5)),
                    boardable = cursor.getInt(6) == 1,
                )
                stops[stop.stopIdx] = stop
            }
        }
        return stops
    }

    private fun loadRoutes(): Map<Int, TransitRoute> {
        val routes = mutableMapOf<Int, TransitRoute>()
        db.rawQuery(
            "SELECT route_idx, route_id, short_name, long_name, mode FROM routes",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val route = TransitRoute(
                    routeIdx = cursor.getInt(0),
                    routeId = cursor.getString(1),
                    shortName = cursor.getString(2),
                    longName = cursor.getString(3),
                    mode = modeOf(cursor.getInt(4)),
                )
                routes[route.routeIdx] = route
            }
        }
        return routes
    }

    private fun loadServices(): Map<Int, GtfsService> {
        val exceptions = mutableMapOf<Int, MutableMap<LocalDate, Int>>()
        db.rawQuery("SELECT service_idx, date, exception_type FROM calendar_dates", null).use { cursor ->
            while (cursor.moveToNext()) {
                val serviceIdx = cursor.getInt(0)
                exceptions.getOrPut(serviceIdx) { mutableMapOf() }[parseGtfsDate(cursor.getString(1))] =
                    cursor.getInt(2)
            }
        }
        val services = mutableMapOf<Int, GtfsService>()
        db.rawQuery(
            """
            SELECT service_idx, monday, tuesday, wednesday, thursday, friday, saturday, sunday,
                   start_date, end_date
            FROM services
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val idx = cursor.getInt(0)
                services[idx] = GtfsService(
                    serviceIdx = idx,
                    monday = cursor.getInt(1) == 1,
                    tuesday = cursor.getInt(2) == 1,
                    wednesday = cursor.getInt(3) == 1,
                    thursday = cursor.getInt(4) == 1,
                    friday = cursor.getInt(5) == 1,
                    saturday = cursor.getInt(6) == 1,
                    sunday = cursor.getInt(7) == 1,
                    startDate = parseGtfsDate(cursor.getString(8)),
                    endDate = parseGtfsDate(cursor.getString(9)),
                    exceptions = exceptions[idx].orEmpty(),
                )
            }
        }
        return services
    }

    companion object {
        fun open(dbFile: File): SqliteTransitStore {
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            val meta = mutableMapOf<String, String>()
            db.rawQuery("SELECT key, value FROM meta", null).use { cursor ->
                while (cursor.moveToNext()) {
                    meta[cursor.getString(0)] = cursor.getString(1)
                }
            }
            val flindersId = meta.getValue("flinders_stop_id")
            var flindersIdx = -1
            db.rawQuery("SELECT stop_idx FROM stops WHERE stop_id = ?", arrayOf(flindersId)).use { cursor ->
                if (cursor.moveToFirst()) flindersIdx = cursor.getInt(0)
            }
            require(flindersIdx >= 0) { "Flinders Street missing from GTFS subset" }
            return SqliteTransitStore(
                db = db,
                flinders = LatLon(
                    latitude = meta.getValue("flinders_lat").toDouble(),
                    longitude = meta.getValue("flinders_lon").toDouble(),
                ),
                flindersStopIdx = flindersIdx,
            )
        }
    }
}

private fun modeOf(code: Int): TransitMode = TransitMode.entries.first { it.code == code }

private fun unpackInts(blob: ByteArray): IntArray {
    val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
    val values = IntArray(blob.size / 4)
    for (i in values.indices) {
        values[i] = buffer.int
    }
    return values
}
