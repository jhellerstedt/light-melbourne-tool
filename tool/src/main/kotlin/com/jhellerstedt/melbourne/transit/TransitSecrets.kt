package com.jhellerstedt.melbourne.transit

object TransitSecrets {
    fun load(localProperties: String?, transitProperties: String?): String {
        property(transitProperties, "transitApiKey")?.let { return it }
        property(localProperties, "transitApiKey")?.let { return it }
        return ""
    }

    fun redact(text: String, key: String): String {
        if (key.isBlank()) return text
        return text.replace(key, "[redacted]")
    }

    private fun property(body: String?, name: String): String? {
        if (body.isNullOrBlank()) return null
        return body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
            .map { line ->
                val index = line.indexOf('=')
                line.substring(0, index).trim() to line.substring(index + 1).trim()
            }
            .firstOrNull { it.first == name }
            ?.second
            ?.takeIf { it.isNotEmpty() }
    }
}
