package com.sixcy.randooomirc.auth

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object RircBackupCodec {
    private const val PREFIX = "RIRC_BK1:"
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val KEY_LEN_BITS = 256
    private const val ITERATIONS = 120_000
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun encryptSecret(secretPlainText: String, passwordOrPin: CharArray): String {
        require(passwordOrPin.isNotEmpty()) { "Password/PIN wajib diisi." }
        val salt = ByteArray(SALT_LEN).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { secureRandom.nextBytes(it) }
        val secretBytes = secretPlainText.toByteArray(Charsets.UTF_8)
        var keyBytes: ByteArray? = null
        try {
            keyBytes = deriveKey(passwordOrPin, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val cipherText = cipher.doFinal(secretBytes)
            val payload = ByteArray(salt.size + iv.size + cipherText.size)
            System.arraycopy(salt, 0, payload, 0, salt.size)
            System.arraycopy(iv, 0, payload, salt.size, iv.size)
            System.arraycopy(cipherText, 0, payload, salt.size + iv.size, cipherText.size)
            val encoded = encodeBase64Url(payload)
            return PREFIX + encoded
        } finally {
            secretBytes.fill(0)
            salt.fill(0)
            iv.fill(0)
            keyBytes?.fill(0)
        }
    }

    fun decryptSecret(backupCode: String, passwordOrPin: CharArray): String {
        require(passwordOrPin.isNotEmpty()) { "Password/PIN wajib diisi." }
        val trimmed = backupCode.trim()
        require(trimmed.startsWith(PREFIX)) { "Kode cadangan tidak dikenali." }
        val payload = try {
            decodeBase64Url(trimmed.removePrefix(PREFIX))
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Kode cadangan tidak valid.")
        }
        require(payload.size > SALT_LEN + IV_LEN + 16) { "Kode cadangan rusak." }

        val salt = payload.copyOfRange(0, SALT_LEN)
        val iv = payload.copyOfRange(SALT_LEN, SALT_LEN + IV_LEN)
        val cipherText = payload.copyOfRange(SALT_LEN + IV_LEN, payload.size)
        var keyBytes: ByteArray? = null
        var plain: ByteArray? = null
        try {
            keyBytes = deriveKey(passwordOrPin, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            plain = cipher.doFinal(cipherText)
            return String(plain, Charsets.UTF_8)
        } catch (_: Exception) {
            // Jangan bocorkan detail kripto.
            throw IllegalArgumentException("Password/PIN atau kode cadangan salah.")
        } finally {
            salt.fill(0)
            iv.fill(0)
            cipherText.fill(0)
            keyBytes?.fill(0)
            plain?.fill(0)
        }
    }

    fun isBackupCode(value: String): Boolean = value.trim().startsWith(PREFIX)

    private fun deriveKey(passwordOrPin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passwordOrPin, salt, ITERATIONS, KEY_LEN_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encodeBase64Url(bytes: ByteArray): String {
        return try {
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } catch (_: Throwable) {
            android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        }
    }

    private fun decodeBase64Url(value: String): ByteArray {
        return try {
            java.util.Base64.getUrlDecoder().decode(value)
        } catch (_: Throwable) {
            android.util.Base64.decode(value, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        }
    }
}