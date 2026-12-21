#!/usr/bin/env python3
"""Build a compact metro train/tram/bus SQLite subset from PTV GTFS folders 2, 3, and 4."""

from __future__ import annotations

import csv
import gzip
import io
import os
import sqlite3
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_ZIP = Path("/tmp/melbourne-gtfs/gtfs.zip")
ASSET_DB = ROOT / "tool/src/main/assets/gtfs/melbourne-metro.db"
ASSET_GZ = ROOT / "tool/src/main/assets/gtfs/melbourne-metro.bin"

MODE_TRAIN = 2
MODE_TRAM = 3
MODE_BUS = 4

# Greater Melbourne, used to drop regional town buses from folder 4.
MEL_LAT_MIN, MEL_LAT_MAX = -38.55, -37.35
MEL_LON_MIN, MEL_LON_MAX = 144.35, 145.85


def open_gtfs_table(zf: zipfile.ZipFile, folder: str, name: str):
    inner_name = f"{folder}/google_transit.zip"
    with zf.open(inner_name) as inner_bytes:
        inner = zipfile.ZipFile(io.BytesIO(inner_bytes.read()))
        raw = inner.open(name)
        text = io.TextIOWrapper(raw, encoding="utf-8-sig", newline="")
        return inner, text, csv.DictReader(text)


def parse_gtfs_time(value: str) -> int:
    parts = value.strip().split(":")
    if len(parts) != 3:
        return -1
    hours, minutes, seconds = (int(p) for p in parts)
    return hours * 3600 + minutes * 60 + seconds


def in_melbourne(lat: float, lon: float) -> bool:
    return MEL_LAT_MIN <= lat <= MEL_LAT_MAX and MEL_LON_MIN <= lon <= MEL_LON_MAX


def load_mode(zf: zipfile.ZipFile, folder: str, mode: int, melbourne_only: bool):
    stops = {}
    inner, text, reader = open_gtfs_table(zf, folder, "stops.txt")
    try:
        for row in reader:
            stop_id = row["stop_id"]
            lat = float(row["stop_lat"])
            lon = float(row["stop_lon"])
            stops[stop_id] = {
                "stop_id": stop_id,
                "name": row["stop_name"],
                "lat": lat,
                "lon": lon,
                "location_type": int(row["location_type"] or 0),
                "parent": row.get("parent_station") or "",
                "mode": mode,
            }
    finally:
        text.close()
        inner.close()

    routes = {}
    inner, text, reader = open_gtfs_table(zf, folder, "routes.txt")
    try:
        for row in reader:
            routes[row["route_id"]] = {
                "route_id": row["route_id"],
                "short_name": row.get("route_short_name") or "",
                "long_name": row.get("route_long_name") or "",
                "mode": mode,
            }
    finally:
        text.close()
        inner.close()

    trips = {}
    inner, text, reader = open_gtfs_table(zf, folder, "trips.txt")
    try:
        for row in reader:
            trips[row["trip_id"]] = {
                "trip_id": row["trip_id"],
                "route_id": row["route_id"],
                "service_id": row["service_id"],
                "headsign": row.get("trip_headsign") or "",
                "mode": mode,
            }
    finally:
        text.close()
        inner.close()

    calendar = []
    inner, text, reader = open_gtfs_table(zf, folder, "calendar.txt")
    try:
        for row in reader:
            calendar.append(
                {
                    "service_id": row["service_id"],
                    "monday": int(row["monday"]),
                    "tuesday": int(row["tuesday"]),
                    "wednesday": int(row["wednesday"]),
                    "thursday": int(row["thursday"]),
                    "friday": int(row["friday"]),
                    "saturday": int(row["saturday"]),
                    "sunday": int(row["sunday"]),
                    "start_date": row["start_date"],
                    "end_date": row["end_date"],
                    "mode": mode,
                }
            )
    finally:
        text.close()
        inner.close()

    calendar_dates = []
    inner, text, reader = open_gtfs_table(zf, folder, "calendar_dates.txt")
    try:
        for row in reader:
            calendar_dates.append(
                {
                    "service_id": row["service_id"],
                    "date": row["date"],
                    "exception_type": int(row["exception_type"]),
                    "mode": mode,
                }
            )
    finally:
        text.close()
        inner.close()

    trip_stops: dict[str, list[tuple[int, str, int]]] = defaultdict(list)
    inner, text, reader = open_gtfs_table(zf, folder, "stop_times.txt")
    try:
        for row in reader:
            trip_id = row["trip_id"]
            if trip_id not in trips:
                continue
            dep = parse_gtfs_time(row["departure_time"] or row["arrival_time"])
            if dep < 0:
                continue
            trip_stops[trip_id].append(
                (int(row["stop_sequence"]), row["stop_id"], dep)
            )
    finally:
        text.close()
        inner.close()

    if melbourne_only:
        keep_stops = {
            stop_id
            for stop_id, stop in stops.items()
            if in_melbourne(stop["lat"], stop["lon"])
        }
        keep_trips = set()
        for trip_id, rows in trip_stops.items():
            if any(stop_id in keep_stops for _, stop_id, _ in rows):
                keep_trips.add(trip_id)
        trip_stops = {tid: rows for tid, rows in trip_stops.items() if tid in keep_trips}
        trips = {tid: trip for tid, trip in trips.items() if tid in keep_trips}
        used_stops = {stop_id for rows in trip_stops.values() for _, stop_id, _ in rows}
        # Keep parents of used stops so station grouping still works.
        extra = set()
        for stop_id in list(used_stops):
            parent = stops.get(stop_id, {}).get("parent") or ""
            if parent:
                extra.add(parent)
        used_stops |= extra
        stops = {sid: stop for sid, stop in stops.items() if sid in used_stops or sid in keep_stops}
        used_routes = {trip["route_id"] for trip in trips.values()}
        routes = {rid: route for rid, route in routes.items() if rid in used_routes}
        used_services = {trip["service_id"] for trip in trips.values()}
        calendar = [row for row in calendar if row["service_id"] in used_services]
        calendar_dates = [row for row in calendar_dates if row["service_id"] in used_services]

    return stops, routes, trips, calendar, calendar_dates, trip_stops


def station_key(stop: dict, stops: dict) -> str:
    parent = stop.get("parent") or ""
    if stop["mode"] == MODE_TRAIN and parent:
        return parent
    if stop["location_type"] == 1:
        return stop["stop_id"]
    return stop["stop_id"]


def main() -> int:
    zip_path = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_ZIP
    if not zip_path.is_file():
        print(f"missing GTFS zip: {zip_path}", file=sys.stderr)
        return 1

    ASSET_DB.parent.mkdir(parents=True, exist_ok=True)
    if ASSET_DB.exists():
        ASSET_DB.unlink()

    conn = sqlite3.connect(ASSET_DB)
    conn.execute("PRAGMA journal_mode=OFF")
    conn.execute("PRAGMA synchronous=OFF")
    conn.executescript(
        """
        CREATE TABLE meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
        CREATE TABLE stops (
            stop_idx INTEGER PRIMARY KEY,
            stop_id TEXT NOT NULL,
            name TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            mode INTEGER NOT NULL,
            location_type INTEGER NOT NULL,
            parent_id TEXT NOT NULL,
            station_id TEXT NOT NULL,
            boardable INTEGER NOT NULL
        );
        CREATE TABLE routes (
            route_idx INTEGER PRIMARY KEY,
            route_id TEXT NOT NULL,
            short_name TEXT NOT NULL,
            long_name TEXT NOT NULL,
            mode INTEGER NOT NULL
        );
        CREATE TABLE services (
            service_idx INTEGER PRIMARY KEY,
            service_id TEXT NOT NULL,
            mode INTEGER NOT NULL,
            monday INTEGER NOT NULL,
            tuesday INTEGER NOT NULL,
            wednesday INTEGER NOT NULL,
            thursday INTEGER NOT NULL,
            friday INTEGER NOT NULL,
            saturday INTEGER NOT NULL,
            sunday INTEGER NOT NULL,
            start_date TEXT NOT NULL,
            end_date TEXT NOT NULL
        );
        CREATE TABLE calendar_dates (
            service_idx INTEGER NOT NULL,
            date TEXT NOT NULL,
            exception_type INTEGER NOT NULL
        );
        CREATE TABLE patterns (
            pattern_idx INTEGER PRIMARY KEY,
            mode INTEGER NOT NULL,
            stop_idxs BLOB NOT NULL
        );
        CREATE TABLE pattern_stops (
            pattern_idx INTEGER NOT NULL,
            seq INTEGER NOT NULL,
            stop_idx INTEGER NOT NULL
        );
        CREATE TABLE trips (
            trip_idx INTEGER PRIMARY KEY,
            trip_id TEXT NOT NULL,
            route_idx INTEGER NOT NULL,
            service_idx INTEGER NOT NULL,
            pattern_idx INTEGER NOT NULL,
            headsign TEXT NOT NULL,
            mode INTEGER NOT NULL,
            departures BLOB NOT NULL
        );
        """
    )

    stop_index: dict[tuple[int, str], int] = {}
    route_index: dict[tuple[int, str], int] = {}
    service_index: dict[tuple[int, str], int] = {}
    next_stop = 0
    next_route = 0
    next_service = 0
    next_pattern = 0
    next_trip = 0

    flinders = None

    with zipfile.ZipFile(zip_path) as zf:
        for folder, mode, melbourne_only in (
            ("2", MODE_TRAIN, False),
            ("3", MODE_TRAM, False),
            ("4", MODE_BUS, True),
        ):
            print(f"loading folder {folder}")
            stops, routes, trips, calendar, calendar_dates, trip_stops = load_mode(
                zf, folder, mode, melbourne_only
            )

            for stop in stops.values():
                idx = next_stop
                next_stop += 1
                stop_index[(mode, stop["stop_id"])] = idx
                station_id = station_key(stop, stops)
                boardable = 0
                if mode == MODE_TRAIN:
                    boardable = 1 if stop["location_type"] == 1 else 0
                elif stop["location_type"] == 0:
                    boardable = 1
                conn.execute(
                    """
                    INSERT INTO stops(
                        stop_idx, stop_id, name, lat, lon, mode, location_type,
                        parent_id, station_id, boardable
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        idx,
                        stop["stop_id"],
                        stop["name"],
                        stop["lat"],
                        stop["lon"],
                        mode,
                        stop["location_type"],
                        stop["parent"],
                        station_id,
                        boardable,
                    ),
                )
                if stop["stop_id"] == "vic:rail:FSS":
                    flinders = stop

            for route in routes.values():
                idx = next_route
                next_route += 1
                route_index[(mode, route["route_id"])] = idx
                conn.execute(
                    "INSERT INTO routes(route_idx, route_id, short_name, long_name, mode) VALUES (?, ?, ?, ?, ?)",
                    (idx, route["route_id"], route["short_name"], route["long_name"], mode),
                )

            calendar_by_id = {row["service_id"]: row for row in calendar}
            extras_by_id: dict[str, list] = defaultdict(list)
            for row in calendar_dates:
                extras_by_id[row["service_id"]].append(row)
            service_ids = set(calendar_by_id) | set(extras_by_id) | {
                trip["service_id"] for trip in trips.values()
            }
            for service_id in sorted(service_ids):
                idx = next_service
                next_service += 1
                service_index[(mode, service_id)] = idx
                row = calendar_by_id.get(service_id)
                if row is None:
                    conn.execute(
                        """
                        INSERT INTO services(
                            service_idx, service_id, mode, monday, tuesday, wednesday,
                            thursday, friday, saturday, sunday, start_date, end_date
                        ) VALUES (?, ?, ?, 0, 0, 0, 0, 0, 0, 0, '19700101', '19700101')
                        """,
                        (idx, service_id, mode),
                    )
                else:
                    conn.execute(
                        """
                        INSERT INTO services(
                            service_idx, service_id, mode, monday, tuesday, wednesday,
                            thursday, friday, saturday, sunday, start_date, end_date
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        (
                            idx,
                            service_id,
                            mode,
                            row["monday"],
                            row["tuesday"],
                            row["wednesday"],
                            row["thursday"],
                            row["friday"],
                            row["saturday"],
                            row["sunday"],
                            row["start_date"],
                            row["end_date"],
                        ),
                    )
                for extra in extras_by_id.get(service_id, []):
                    conn.execute(
                        "INSERT INTO calendar_dates(service_idx, date, exception_type) VALUES (?, ?, ?)",
                        (idx, extra["date"], extra["exception_type"]),
                    )

            pattern_index: dict[tuple[int, ...], int] = {}
            inserted_trips = 0
            for trip_id, rows in trip_stops.items():
                trip = trips.get(trip_id)
                if trip is None:
                    continue
                rows = sorted(rows, key=lambda item: item[0])
                stop_idxs = []
                departures = []
                skip = False
                for _, stop_id, dep in rows:
                    resolved_id = stop_id
                    if mode == MODE_TRAIN:
                        parent = stops.get(stop_id, {}).get("parent") or ""
                        if parent:
                            resolved_id = parent
                    key = (mode, resolved_id)
                    if key not in stop_index:
                        skip = True
                        break
                    stop_idx = stop_index[key]
                    if stop_idxs and stop_idxs[-1] == stop_idx:
                        departures[-1] = dep
                        continue
                    stop_idxs.append(stop_idx)
                    departures.append(dep)
                if skip or len(stop_idxs) < 2:
                    continue
                pattern_key = tuple(stop_idxs)
                pattern_idx = pattern_index.get(pattern_key)
                if pattern_idx is None:
                    pattern_idx = next_pattern
                    next_pattern += 1
                    pattern_index[pattern_key] = pattern_idx
                    blob = b"".join(int(s).to_bytes(4, "little") for s in stop_idxs)
                    conn.execute(
                        "INSERT INTO patterns(pattern_idx, mode, stop_idxs) VALUES (?, ?, ?)",
                        (pattern_idx, mode, blob),
                    )
                    conn.executemany(
                        "INSERT INTO pattern_stops(pattern_idx, seq, stop_idx) VALUES (?, ?, ?)",
                        [(pattern_idx, seq, stop_idx) for seq, stop_idx in enumerate(stop_idxs)],
                    )
                route_idx = route_index.get((mode, trip["route_id"]))
                service_idx = service_index.get((mode, trip["service_id"]))
                if route_idx is None or service_idx is None:
                    continue
                dep_blob = b"".join(int(d).to_bytes(4, "little", signed=True) for d in departures)
                conn.execute(
                    """
                    INSERT INTO trips(
                        trip_idx, trip_id, route_idx, service_idx, pattern_idx,
                        headsign, mode, departures
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        next_trip,
                        trip_id,
                        route_idx,
                        service_idx,
                        pattern_idx,
                        trip["headsign"],
                        mode,
                        dep_blob,
                    ),
                )
                next_trip += 1
                inserted_trips += 1
            print(f"folder {folder}: {inserted_trips} trips, {len(pattern_index)} patterns")
            conn.commit()

    if flinders is None:
        print("Flinders Street parent station vic:rail:FSS not found", file=sys.stderr)
        return 1

    conn.execute(
        "INSERT INTO meta(key, value) VALUES (?, ?)",
        ("flinders_stop_id", flinders["stop_id"]),
    )
    conn.execute(
        "INSERT INTO meta(key, value) VALUES (?, ?)",
        ("flinders_name", flinders["name"]),
    )
    conn.execute(
        "INSERT INTO meta(key, value) VALUES (?, ?)",
        ("flinders_lat", str(flinders["lat"])),
    )
    conn.execute(
        "INSERT INTO meta(key, value) VALUES (?, ?)",
        ("flinders_lon", str(flinders["lon"])),
    )
    conn.execute(
        "INSERT INTO meta(key, value) VALUES (?, ?)",
        ("source", "Transport Victoria GTFS Schedule folders 2, 3, 4"),
    )
    conn.executescript(
        """
        CREATE INDEX idx_stops_mode_boardable ON stops(mode, boardable);
        CREATE INDEX idx_stops_station ON stops(station_id);
        CREATE INDEX idx_pattern_stops_stop ON pattern_stops(stop_idx);
        CREATE INDEX idx_trips_pattern ON trips(pattern_idx);
        CREATE INDEX idx_trips_route ON trips(route_idx);
        CREATE INDEX idx_calendar_dates_service ON calendar_dates(service_idx, date);
        CREATE INDEX idx_routes_mode ON routes(mode);
        """
    )
    conn.commit()
    conn.execute("VACUUM")
    conn.close()

    with open(ASSET_DB, "rb") as src, gzip.open(ASSET_GZ, "wb", compresslevel=9) as dst:
        dst.write(src.read())

    print(f"wrote {ASSET_DB} ({ASSET_DB.stat().st_size} bytes)")
    print(f"wrote {ASSET_GZ} ({ASSET_GZ.stat().st_size} bytes)")
    ASSET_DB.unlink()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
