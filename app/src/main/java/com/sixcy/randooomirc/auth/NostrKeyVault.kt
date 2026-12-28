package com.sixcy.randooomirc.auth

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class NostrKeyVault(context: Context) {
    private val appContext = context.applicationContext
    private val vaultRoot = File(appContext.filesDir, "nostr_vault")

    fun savePrivateKeyHex(uid: String, privateKeyHex: String) {
        val dir = userDir(uid)
        dir.mkdirs()
        val plain = privateKeyHex.toByteArray(Charsets.UTF_8)
        val encrypted = encrypt(plain)
        plain.fill(0)
        File(dir, KEY_FILE).writeBytes(encrypted)
    }

    fun loadPrivateKeyHex(uid: String): String? {
        val file = File(userDir(uid), KEY_FILE)
        if (!file.exists()) return null
        val encrypted = file.readBytes()
        val plain = decrypt(encrypted)
        val value = String(plain, Charsets.UTF_8)
        plain.fill(0)
        return value
    }

    fun clearUid(uid: String) {
        val dir = userDir(uid)
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }

    fun userDir(uid: String): File {
        val safe = uid.ifBlank { "anon" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(vaultRoot, safe)
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain)
        return byteArrayOf(VERSION.toByte()) + byteArrayOf(iv.size.toByte()) + iv + cipherText
    }

    private fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size > 2 + 12) { "Data vault tidak valid." }
        require(payload[0].toInt() == VERSION) { "Versi vault tidak didukung." }
        val ivLen = payload[1].toInt() and 0xFF
        require(payload.size > 2 + ivLen) { "Data vault rusak." }
        val iv = payload.copyOfRange(2, 2 + ivLen)
        val cipherText = payload.copyOfRange(2 + ivLen, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Tidak wajib; biarkan default aman.
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "rirc_local_signer_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_FILE = "signer.key"
        const val VERSION = 1
    }
}