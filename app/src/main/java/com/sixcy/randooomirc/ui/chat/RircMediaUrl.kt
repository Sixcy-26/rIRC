package com.sixcy.randooomirc.ui.chat

object RircMediaUrl {
    private const val PREFIX = "rirc://media/"

    fun build(scope: String, mediaId: String): String {
        val safeScope = scope.lowercase().replace(Regex("[^a-z0-9_-]"), "-")
        val safeId = mediaId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        return "$PREFIX$safeScope/$safeId"
    }

    fun parse(url: String): Parsed? {
        if (!url.startsWith(PREFIX)) return null
        val rest = url.removePrefix(PREFIX)
        val parts = rest.split("/")
        if (parts.size != 2) return null
        val scope = parts[0]
        val id = parts[1]
        if (scope.isBlank() || id.isBlank()) return null
        if (!scope.matches(Regex("[a-z0-9_-]+"))) return null
        if (!id.matches(Regex("[a-zA-Z0-9_-]+"))) return null
        return Parsed(scope = scope, mediaId = id)
    }

    data class Parsed(val scope: String, val mediaId: String)
}
