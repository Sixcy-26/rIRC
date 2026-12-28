package com.sixcy.randooomirc.nostr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Model event Nostr minimal untuk rIRC.
 * Catatan: `sig` dan `pubkey` diverifikasi sebelum event diproses/ditampilkan.
 */
@Serializable
data class NostrEvent(
    val id: String,
    val pubkey: String,
    @SerialName("created_at")
    val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>> = emptyList(),
    val content: String,
    val sig: String,
)

@Serializable
data class NostrFilter(
    val ids: List<String>? = null,
    val authors: List<String>? = null,
    val kinds: List<Int>? = null,
    @SerialName("#e")
    val eTags: List<String>? = null,
    @SerialName("#p")
    val pTags: List<String>? = null,
    @SerialName("#t")
    val tTags: List<String>? = null,
    val since: Long? = null,
    val until: Long? = null,
    val limit: Int? = null,
)

sealed class RelayMessage {
    data class Event(val subscriptionId: String, val event: NostrEvent) : RelayMessage()
    data class Notice(val message: String) : RelayMessage()
    data class Ok(val eventId: String, val accepted: Boolean, val message: String) : RelayMessage()
    data class Eose(val subscriptionId: String) : RelayMessage()
    data class Closed(val subscriptionId: String, val message: String) : RelayMessage()
    data class Unknown(val raw: String) : RelayMessage()
}