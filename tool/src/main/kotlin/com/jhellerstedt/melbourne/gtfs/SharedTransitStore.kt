package com.jhellerstedt.melbourne.gtfs

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object SharedTransitStore {
    private val mutex = Mutex()
    private var store: SqliteTransitStore? = null

    suspend fun open(
        filesDir: File,
        openAsset: (String) -> InputStream,
    ): SqliteTransitStore {
        store?.let { return it }
        return mutex.withLock {
            store?.let { return it }
            val dbFile = File(filesDir, "gtfs/melbourne-metro.db")
            ensureGtfsUnpacked({ openAsset(ASSET_PATH) }, dbFile)
            SqliteTransitStore.open(dbFile).also { store = it }
        }
    }

    private const val ASSET_PATH = "gtfs/melbourne-metro.bin"
}
