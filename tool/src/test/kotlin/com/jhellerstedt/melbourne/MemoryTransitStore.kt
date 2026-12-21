package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.GtfsService
import com.jhellerstedt.melbourne.gtfs.PatternTrip
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitRoute
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.TransitStore
import java.time.LocalDate

class MemoryTransitStore(
    override val flinders: LatLon,
    override val flindersStopIdx: Int,
    private val stops: List<TransitStop>,
    private val routes: List<TransitRoute>,
    private val services: List<GtfsService>,
    private val trips: List<PatternTrip>,
) : TransitStore {
    override fun boardableStops(mode: TransitMode): List<TransitStop> =
        stops.filter { it.mode == mode && it.boardable }

    override fun stop(stopIdx: Int): TransitStop = stops.first { it.stopIdx == stopIdx }

    override fun routes(mode: TransitMode): List<TransitRoute> = routes.filter { it.mode == mode }

    override fun route(routeIdx: Int): TransitRoute = routes.first { it.routeIdx == routeIdx }

    override fun service(serviceIdx: Int): GtfsService = services.first { it.serviceIdx == serviceIdx }

    override fun tripsServing(stopIdx: Int): List<PatternTrip> =
        trips.filter { stopIdx in it.stopIdxs }

    override fun stopsForRoute(routeIdx: Int): Set<Int> =
        trips.filter { it.routeIdx == routeIdx }.flatMap { it.stopIdxs.toList() }.toSet()

    override fun routesForStation(stopIdx: Int): Set<Int> =
        tripsServing(stopIdx).map { it.routeIdx }.toSet()
}

fun weekdayService(idx: Int = 1): GtfsService = GtfsService(
    serviceIdx = idx,
    monday = true,
    tuesday = true,
    wednesday = true,
    thursday = true,
    friday = true,
    saturday = true,
    sunday = true,
    startDate = LocalDate.of(2026, 1, 1),
    endDate = LocalDate.of(2027, 12, 31),
)
