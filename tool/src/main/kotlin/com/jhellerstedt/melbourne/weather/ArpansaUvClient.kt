package com.jhellerstedt.melbourne.weather

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

private const val ARPANSA_UV_URL = "https://uvdata.arpansa.gov.au/xml/uvvalues.xml"
private const val USER_AGENT = "light-melbourne-tool/1.0"

class ArpansaUvClient {
    private val client = HttpClient(OkHttp)

    suspend fun fetchMelbourne(): ArpansaReading? {
        val response = client.get(ARPANSA_UV_URL) {
            header("User-Agent", USER_AGENT)
            header("Accept", "application/xml,text/xml")
        }
        if (!response.status.isSuccess()) return null
        return parseArpansaMelbourne(response.bodyAsText())
    }

    fun close() {
        client.close()
    }
}
