package com.sixcy.randooomirc.ui.chat

import java.security.MessageDigest

object RircServerAlias {
    private const val PREFIX = "rirc://srv/"

    private val known = linkedMapOf(
        "wss://relay.damus.io" to "damus",
        "wss://nos.lol" to "nos",
        "wss://nostr.band" to "band",
    )

    fun displayFor(endpoint: String): String {
        val normalized = endpoint.trim()
        val alias = known[normalized] ?: fallbackAlias(normalized)
        return PREFIX + alias
    }

    fun isServerAlias(value: String): Boolean = value.startsWith(PREFIX)

    private fun fallbackAlias(endpoint: String): String {
        val source = endpoint.ifBlank { "unknown" }
        val hash = sha256Hex(source).take(4)
        return "edge-$hash"
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
