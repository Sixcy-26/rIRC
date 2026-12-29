package com.sixcy.randooomirc.data

import android.util.Base64
import com.sixcy.randooomirc.nostr.NostrSigner
import com.sixcy.randooomirc.nostr.UnsignedNostrEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object RircMediaUploader {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private val defaultServers = listOf(
        "https://blossom.primal.net/upload",
        "https://nostr.build/api/v2/upload/files",
    )

    suspend fun uploadImage(file: File, mimeType: String, signer: NostrSigner): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = file.readBytes()
            require(bytes.isNotEmpty()) { "File kosong." }
            val sha256 = sha256Hex(bytes)

            // Try Blossom first
            val blossomErr = runCatching { uploadBlossom(bytes, mimeType, sha256, signer) }
            if (blossomErr.isSuccess) return@runCatching blossomErr.getOrThrow()

            // Fallback: nostr.build (multipart, may work without auth)
            val nostrBuildErr = runCatching { uploadNostrBuild(bytes, file.name, mimeType) }
            if (nostrBuildErr.isSuccess) return@runCatching nostrBuildErr.getOrThrow()

            throw IllegalStateException("Upload gagal: ${blossomErr.exceptionOrNull()?.message ?: "-"}")
        }
    }

    private suspend fun uploadBlossom(bytes: ByteArray, mimeType: String, sha256: String, signer: NostrSigner): String {
        val now = System.currentTimeMillis() / 1000
        val authEvent = signer.signUnsignedEvent(
            UnsignedNostrEvent(
                pubkey = signer.getPublicKeyHex(),
                createdAt = now,
                kind = 24242,
                tags = listOf(
                    listOf("t", "upload"),
                    listOf("x", sha256),
                    listOf("size", bytes.size.toString()),
                    listOf("expiration", (now + 300).toString()),
                ),
                content = "Upload image",
            )
        )
        val authJson = JSONObject()
            .put("id", authEvent.id)
            .put("pubkey", authEvent.pubkey)
            .put("created_at", authEvent.createdAt)
            .put("kind", authEvent.kind)
            .put("tags", org.json.JSONArray(authEvent.tags.map { org.json.JSONArray(it) }))
            .put("content", authEvent.content)
            .put("sig", authEvent.sig)
            .toString()
        val authHeader = "Nostr " + Base64.encodeToString(authJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        val req = Request.Builder()
            .url(defaultServers[0])
            .put(bytes.toRequestBody(mimeType.toMediaType()))
            .header("Authorization", authHeader)
            .header("Content-Type", mimeType)
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Blossom HTTP ${resp.code}: ${body.take(120)}")
            val json = JSONObject(body)
            val url = json.optString("url").ifBlank {
                json.optJSONObject("nip94")?.optJSONArray("tags")
                    ?.let { tags ->
                        (0 until tags.length()).mapNotNull { tags.optJSONArray(it) }
                            .firstOrNull { it.optString(0) == "url" }?.optString(1)
                    }.orEmpty()
            }
            return url.ifBlank { error("Respons Blossom tidak berisi URL.") }
        }
    }

    private fun uploadNostrBuild(bytes: ByteArray, fileName: String, mimeType: String): String {
        val boundary = "----rIRC${System.currentTimeMillis()}"
        val body = buildMultipart(bytes, fileName, mimeType, boundary)
        val req = Request.Builder()
            .url(defaultServers[1])
            .post(body.toRequestBody("multipart/form-data; boundary=$boundary".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("nostr.build HTTP ${resp.code}: ${text.take(120)}")
            val json = JSONObject(text)
            val data = json.optJSONArray("data")?.optJSONObject(0)
            val url = data?.optString("url").orEmpty()
            return url.ifBlank { error("Respons nostr.build tidak berisi URL.") }
        }
    }

    private fun buildMultipart(bytes: ByteArray, fileName: String, mimeType: String, boundary: String): ByteArray {
        val prefix = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n" +
                "Content-Type: $mimeType\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        val suffix = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        return prefix + bytes + suffix
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
