# Melbourne

A Light Phone tool for Melbourne weather and the nearest metro train, tram, and bus.

The tool id is `com.jhellerstedt.melbourne`.

## What it does

The home page shows current temperature and wind, next-hour temperature and wind, the current 3-hourly rain chance, and UV. The current-time row uses ARPANSA’s Melbourne reading when that feed is current and ok, otherwise BOM clear-sky UV. The three-hour row stays on BOM clear-sky UV unless ARPANSA publishes a later value. Below that, inbound or outbound scheduled departures for the nearest train station, tram stop, and bus stop. Train shows the station, the line of the next matching train, and that line’s direction. Tram and bus show the route, destination, and stop or intersection.

Inbound means toward Flinders Street Station. Outbound means away from it. Refresh takes a fresh GPS fix, then reloads weather and departures. If a fresh fix is not available, the tool says location is unavailable.

Settings holds metric or imperial units, a home train station, a home tram route, and a home bus route. A home-route stop is preferred when it is at most 400 m farther than the true nearest stop.

## What leaves the phone

Weather comes from the Bureau of Meteorology JSON API for the current GPS point. Current UV comes from ARPANSA’s Melbourne detector when that reading is available. The phone does not download timetables. Metro train, tram, and bus schedules are bundled from Transport Victoria GTFS Schedule folders 2, 3, and 4, CC BY 4.0. There is no analytics.

## Building

```bash
scripts/sideload.sh
```

Rebuild the bundled subset after downloading a new GTFS zip:

```bash
python3 scripts/build-gtfs-subset.py /path/to/gtfs.zip
```

Keep `sdkVersion` in `gradle.properties` aligned with the SDK the portal will use.
