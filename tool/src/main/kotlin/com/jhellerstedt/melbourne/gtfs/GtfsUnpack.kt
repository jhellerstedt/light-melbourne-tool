package com.jhellerstedt.melbourne.gtfs

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

fun ensureGtfsUnpacked(openGzip: () -> InputStream, dbFile: File) {
    if (dbFile.isFile && dbFile.length() > 0L) return
    dbFile.parentFile?.mkdirs()
    val tmp = File(dbFile.path + ".tmp")
    openGzip().use { compressed ->
        GZIPInputStream(compressed).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
    }
    if (dbFile.exists()) dbFile.delete()
    check(tmp.renameTo(dbFile)) { "Could not unpack GTFS database" }
}
