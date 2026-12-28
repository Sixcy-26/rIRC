package com.sixcy.randooomirc

import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.SchnorrVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrEventValidatorTest {

    private val alwaysValidSig = SchnorrVerifier { _, _, _ -> true }
    private val alwaysInvalidSig = SchnorrVerifier { _, _, _ -> false }

    @Test
    fun `event dengan id dan signature valid diterima`() {
        val validator = NostrEventValidator(alwaysValidSig)
        val event = signedLikeEvent(validator = validator)

        assertTrue(validator.isIdValid(event))
        assertTrue(validator.isSignatureValid(event))
        assertTrue(validator.isValid(event))
    }

    @Test
    fun `event dengan id salah ditolak`() {
        val validator = NostrEventValidator(alwaysValidSig)
        val good = signedLikeEvent(validator = validator)
        val bad = good.copy(id = "00".repeat(32))

        assertFalse(validator.isIdValid(bad))
        assertFalse(validator.isValid(bad))
    }

    @Test
    fun `event dengan signature salah ditolak`() {
        val validator = NostrEventValidator(alwaysInvalidSig)
        val event = signedLikeEvent(validator = NostrEventValidator(alwaysValidSig))

        assertFalse(validator.isSignatureValid(event))
        assertFalse(validator.isValid(event))
    }

    @Test
    fun `computeEventId sesuai hash sha256 canonical`() {
        val base = NostrEvent(
            id = "",
            pubkey = "a".repeat(64),
            createdAt = 1_700_000_000,
            kind = 1,
            tags = listOf(listOf("t", "indonesia")),
            content = "halo rirc",
            sig = "b".repeat(128),
        )
        val id = NostrEventValidator.computeEventId(base)
        val expected = NostrEventValidator.computeEventId(base.copy(id = "ignored"))

        assertEquals(64, id.length)
        assertEquals(id, expected)
        assertTrue(id.matches(Regex("[0-9a-f]{64}")))
    }

    private fun signedLikeEvent(validator: NostrEventValidator): NostrEvent {
        val base = NostrEvent(
            id = "",
            pubkey = "1".repeat(64),
            createdAt = 1_700_000_100,
            kind = 1,
            tags = listOf(listOf("t", "indonesia"), listOf("p", "2".repeat(64))),
            content = "pesan tes",
            sig = "3".repeat(128),
        )
        val id = NostrEventValidator.computeEventId(base)
        return base.copy(id = id)
    }
}