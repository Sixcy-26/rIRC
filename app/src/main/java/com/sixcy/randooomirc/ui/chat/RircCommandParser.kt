package com.sixcy.randooomirc.ui.chat

data class RircParsedCommand(
    val name: String,
    val args: List<String> = emptyList(),
    val rawArgs: String = "",
)

object RircCommandParser {
    fun parse(input: String): RircParsedCommand? {
        val trimmed = input.trim()
        if (!trimmed.startsWith("/")) return null
        val parts = trimmed.split(Regex("\\s+"))
        val name = parts.first().removePrefix("/").lowercase()
        val args = if (parts.size > 1) parts.drop(1) else emptyList()
        val rawArgs = if (parts.size > 1) trimmed.substringAfter(" ").trim() else ""
        return RircParsedCommand(name = name, args = args, rawArgs = rawArgs)
    }

    fun normalizeChannelName(input: String): String? {
        val raw = input.trim().removePrefix("#").lowercase()
        if (raw.isBlank()) return null
        val cleaned = raw
            .replace(Regex("[^a-z0-9_-]"), "-")
            .replace(Regex("-+"), "-")
            .trim('-','_')
        if (cleaned.isBlank()) return null
        return cleaned.take(32)
    }
}
