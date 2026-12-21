package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.gtfs.ensureGtfsUnpacked
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GtfsUnpackTest {
    @Test
    fun unpacksGzipStreamWithoutKeepingCompressedBytes() {
        val payload = ByteArray(64 * 1024) { index -> (index % 251).toByte() }
        val gzipped = gzip(payload)
        val dir = Files.createTempDirectory("melbourne-gtfs").toFile()
        val dbFile = File(dir, "melbourne-metro.db")
        try {
            ensureGtfsUnpacked({ ByteArrayInputStream(gzipped) }, dbFile)
            assertTrue(dbFile.isFile)
            assertContentEquals(payload, dbFile.readBytes())
            assertFalse(File(dir, "melbourne-metro.db.tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun gzip(payload: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(payload) }
        return out.toByteArray()
    }
}
