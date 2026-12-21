package com.jhellerstedt.melbourne.settings

import androidx.datastore.preferences.core.stringPreferencesKey

object MelbournePreferences {
    val UNITS = stringPreferencesKey("units")
    val HOME_TRAIN_STATION = stringPreferencesKey("home_train_station")
    val HOME_TRAM_ROUTE = stringPreferencesKey("home_tram_route")
    val HOME_BUS_ROUTE = stringPreferencesKey("home_bus_route")
    val DIRECTION = stringPreferencesKey("direction")
    val TRANSIT_CACHE = stringPreferencesKey("transit_cache")
}
