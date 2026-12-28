package com.sixcy.randooomirc.nostr

import com.sixcy.randooomirc.nostr.crypto.Bip340

/**
 * Signer Nostr lokal (kunci privat di memori proses saja).
 * Jangan log kunci privat / nsec.
 */
class LocalNostrSigner(
    privateKeyBytes: ByteArray,
) : NostrSigner {

    private val privateKey: ByteArray = privateKeyBytes.copyOf()
    val publicKeyHex: String = Bip340.publicKeyXOnly(privateKey)

    override suspend fun getPublicKeyHex(): String = publicKeyHex

    override suspend fun signUnsignedEvent(unsignedEvent: UnsignedNostrEvent): NostrEvent {
        val base = NostrEvent(
            id = "",
            pubkey = publicKeyHex,
            createdAt = unsignedEvent.createdAt,
            kind = unsignedEvent.kind,
            tags = unsignedEvent.tags,
            content = unsignedEvent.content,
            sig = "",
        )
        val id = NostrEventValidator.computeEventId(base)
        val sig = Bip340.sign(messageHashHex = id, privateKey32 = privateKey)
        return base.copy(id = id, sig = sig)
    }

    fun exportPrivateKeyHex(): String = privateKey.joinToString("") { "%02x".format(it) }

    fun clearMemory() {
        privateKey.fill(0)
    }

    companion object {
        fun generate(): LocalNostrSigner = LocalNostrSigner(Bip340.generatePrivateKey())

        fun fromPrivateKeyHex(hex: String): LocalNostrSigner {
            val clean = hex.trim().lowercase()
            require(clean.length == 64 && clean.all { it in '0'..'9' || it in 'a'..'f' }) { "Kunci lokal tidak valid." }
            val bytes = ByteArray(32) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            return try {
                LocalNostrSigner(bytes)
            } finally {
                bytes.fill(0)
            }
        }
    }
}