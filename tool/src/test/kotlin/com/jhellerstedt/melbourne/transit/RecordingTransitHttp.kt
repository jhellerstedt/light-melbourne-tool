package com.jhellerstedt.melbourne.transit

class RecordingTransitHttp(
    private val nearbyBody: String,
    private val departuresBody: String,
    private val status: Int = 200,
) : TransitHttp {
    val paths = mutableListOf<String>()
    val queries = mutableListOf<Map<String, String>>()
    val headers = mutableListOf<Map<String, String>>()
    val urls = mutableListOf<String>()

    override suspend fun get(
        url: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
    ): TransitHttpResponse {
        this.urls += url
        this.paths += path
        this.queries += query
        this.headers += headers
        val body = if (path.endsWith("nearby_stops")) nearbyBody else departuresBody
        return TransitHttpResponse(status, body)
    }
}
