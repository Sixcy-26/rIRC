package com.sixcy.randooomirc

import com.sixcy.randooomirc.auth.RircBackupCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RircBackupCodecTest {

    @Test
    fun `round trip backup code berhasil dengan password benar`() {
        val secret = "nsec1contohrahasiauntuktest"
        val pass = "PinRahasia123".toCharArray()
        val code = RircBackupCodec.encryptSecret(secret, pass)

        assertTrue(code.startsWith("RIRC_BK1:"))
        val decrypted = RircBackupCodec.decryptSecret(code, "PinRahasia123".toCharArray())
        assertEquals(secret, decrypted)
    }

    @Test
    fun `password salah ditolak`() {
        val code = RircBackupCodec.encryptSecret("rahasia", "benar".toCharArray())
        val error = runCatching {
            RircBackupCodec.decryptSecret(code, "salah".toCharArray())
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `kode cadangan yang diubah satu karakter ditolak`() {
        val code = RircBackupCodec.encryptSecret("rahasia", "pin123".toCharArray())
        val prefix = "RIRC_BK1:"
        val payload = code.removePrefix(prefix)
        val idx = payload.length / 2
        val replacement = if (payload[idx] == 'A') 'B' else 'A'
        val tampered = prefix + payload.substring(0, idx) + replacement + payload.substring(idx + 1)

        assertNotEquals(code, tampered)
        val error = runCatching {
            RircBackupCodec.decryptSecret(tampered, "pin123".toCharArray())
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `round trip json payload backup dengan karakter khusus berhasil`() {
        val privHex = "0123456789abcdef".repeat(4)
        val nick = "budi \"rIRC\" \\ ok"
        val json = com.sixcy.randooomirc.auth.RircAuthStore.encodeBackupPayload(nick = nick, privateKeyHex = privHex)
        val code = RircBackupCodec.encryptSecret(json, "pin4321".toCharArray())
        val decrypted = RircBackupCodec.decryptSecret(code, "pin4321".toCharArray())
        val parsed = com.sixcy.randooomirc.auth.RircAuthStore.decodeBackupPayload(decrypted)

        assertEquals(nick, parsed.nick)
        assertEquals(privHex, parsed.privateKeyHex)
    }
}