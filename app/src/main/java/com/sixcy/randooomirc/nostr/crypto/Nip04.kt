package com.sixcy.randooomirc.nostr.crypto

import android.util.Base64
import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * NIP-04 (legacy DM) - encrypt/decrypt kind 4 content.
 * Format: base64(ciphertext)?iv=base64(iv)
 */
object Nip04 {
    fun encrypt(plainText: String, senderPrivHex: String, recipientPubKeyHex: String): String {
        val shared = sharedSecret(senderPrivHex, recipientPubKeyHex)
        val iv = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(shared, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP) + "?iv=" + Base64.encodeToString(iv, Base64.NO_WRAP)
    }

    fun decrypt(payload: String, recipientPrivHex: String, senderPubKeyHex: String): String {
        val parts = payload.split("?iv=")
        require(parts.size == 2) { "Format NIP-04 tidak valid." }
        val cipherBytes = Base64.decode(parts[0], Base64.DEFAULT)
        val iv = Base64.decode(parts[1], Base64.DEFAULT)
        val shared = sharedSecret(recipientPrivHex, senderPubKeyHex)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(shared, "AES"), IvParameterSpec(iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    private fun sharedSecret(privHex: String, pubKeyHex: String): ByteArray {
        // Reuse secp256k1 math from Bip340 via reflection-free helper pattern:
        // shared point x-coordinate (32 bytes) from (priv * pubPoint)
        return Bip340.sharedSecretX(privHex, pubKeyHex)
    }
}
