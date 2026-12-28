package com.sixcy.randooomirc

import com.sixcy.randooomirc.auth.RircBackupCodec
import com.sixcy.randooomirc.nostr.LocalNostrSigner
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.UnsignedNostrEvent
import com.sixcy.randooomirc.nostr.crypto.Bip340SchnorrVerifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNostrSignerTest {

    @Test
    fun `backup codec round trip restore ke local signer lalu sign dan verifikasi BIP340`() = runBlocking {
        val original = LocalNostrSigner.generate()
        val pubkey = original.publicKeyHex
        val privHex = original.exportPrivateKeyHex()

        val payload = """{"v":2,"uid":"$pubkey","nick":"budi","privkeyHex":"$privHex"}"""
        val pass = "pin-aman-123".toCharArray()
        val backupCode = RircBackupCodec.encryptSecret(payload, pass)

        val decrypted = RircBackupCodec.decryptSecret(backupCode, "pin-aman-123".toCharArray())
        // parse minimal (hindari ketergantungan Android JSON di test)
        val restoredPriv = Regex("\"privkeyHex\":\"([0-9a-f]+)\"").find(decrypted)?.groupValues?.get(1)
            ?: error("privkey tidak ditemukan")
        val restored = LocalNostrSigner.fromPrivateKeyHex(restoredPriv)

        assertEquals(pubkey, restored.publicKeyHex)

        val unsigned = UnsignedNostrEvent(
            pubkey = restored.publicKeyHex,
            createdAt = 1_700_000_000L,
            kind = 1,
            tags = listOf(listOf("t", "indonesia")),
            content = "halo dari signer lokal",
        )
        val signed = restored.signUnsignedEvent(unsigned)

        val validator = NostrEventValidator(Bip340SchnorrVerifier())
        assertTrue(validator.isIdValid(signed))
        assertTrue(validator.isSignatureValid(signed))
        assertTrue(validator.isValid(signed))

        original.clearMemory()
        restored.clearMemory()
    }
}
