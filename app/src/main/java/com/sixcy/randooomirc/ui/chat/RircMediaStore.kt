package com.sixcy.randooomirc.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

object RircMediaStore {
    const val MAX_CHAT_IMAGE_SIDE = 1280

    fun mediaDir(context: Context, uid: String): File {
        val safe = uid.ifBlank { "anon" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(context.filesDir, "chat_media/$safe")
    }

    fun importChatImage(context: Context, uid: String, sourceUri: Uri): RircImportedMedia? {
        val dir = mediaDir(context, uid)
        if (!dir.exists()) dir.mkdirs()

        val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() } ?: return null
        if (bytes.isEmpty() || bytes.size > 8_000_000) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_CHAT_IMAGE_SIDE, MAX_CHAT_IMAGE_SIDE)
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scaled = scaleToMaxSide(decoded, MAX_CHAT_IMAGE_SIDE)
        val mediaId = sha256Hex(bytes).take(12)
        val file = File(dir, "$mediaId.jpg")
        FileOutputStream(file).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 82, out) }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        return RircImportedMedia(mediaId = mediaId, localPath = file.absolutePath, mimeType = "image/jpeg")
    }

    fun resolveLocalPath(context: Context, uid: String, mediaId: String): String? {
        val safeId = mediaId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        if (safeId.isBlank()) return null
        val file = File(mediaDir(context, uid), "$safeId.jpg")
        return if (file.exists()) file.absolutePath else null
    }

    fun importBitmap(context: Context, uid: String, bitmap: Bitmap): RircImportedMedia? {
        val dir = mediaDir(context, uid)
        if (!dir.exists()) dir.mkdirs()
        val scaled = scaleToMaxSide(bitmap, MAX_CHAT_IMAGE_SIDE)
        val bytes = java.io.ByteArrayOutputStream().use { baos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            baos.toByteArray()
        }
        if (bytes.isEmpty()) return null
        val mediaId = sha256Hex(bytes).take(12)
        val file = File(dir, "$mediaId.jpg")
        FileOutputStream(file).use { it.write(bytes) }
        if (scaled !== bitmap) scaled.recycle()
        return RircImportedMedia(mediaId = mediaId, localPath = file.absolutePath, mimeType = "image/jpeg")
    }

    fun scaleToMaxSide(src: Bitmap, maxSide: Int): Bitmap {
        val (nw, nh) = computeScaledSize(src.width, src.height, maxSide)
        if (nw == src.width && nh == src.height) return src
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }

    fun computeScaledSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val maxDim = maxOf(width, height)
        if (maxDim <= maxSide) return width to height
        val ratio = maxSide.toFloat() / maxDim.toFloat()
        val nw = (width * ratio).toInt().coerceAtLeast(1)
        val nh = (height * ratio).toInt().coerceAtLeast(1)
        return nw to nh
    }

    internal fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        var h = height
        var w = width
        while (h / inSampleSize > reqHeight || w / inSampleSize > reqWidth) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

data class RircImportedMedia(
    val mediaId: String,
    val localPath: String,
    val mimeType: String,
)


