package com.sixcy.randooomirc.nostr

/**
 * Abstraksi penandatangan event.
 * Implementasi rIRC memakai signer lokal (kunci lokal terenkripsi di perangkat).
 *
 * PENTING: jangan pernah log nsec atau material kunci privat.
 */
interface NostrSigner {
    suspend fun getPublicKeyHex(): String
    suspend fun signUnsignedEvent(unsignedEvent: UnsignedNostrEvent): NostrEvent
}

data class UnsignedNostrEvent(
    val pubkey: String,
    val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>>,
    val content: String,
)