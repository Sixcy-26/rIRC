package com.sixcy.randooomirc.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object RircAvatarStore {
    const val MAX_AVATAR_SIZE = 512

    fun avatarsDir(context: Context, uid: String): File {
        val safe = uid.ifBlank { "anon" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(context.filesDir, "avatars/$safe")
    }

    fun copyAvatarForUid(context: Context, uid: String, sourceUri: Uri): String? {
        val dir = avatarsDir(context, uid)
        if (!dir.exists()) dir.mkdirs()
        // bersihkan avatar lama milik UID ini
        dir.listFiles()?.forEach { runCatching { it.delete() } }

        val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() } ?: return null
        // batas ukuran wajar (3MB input)
        if (bytes.isEmpty() || bytes.size > 3_000_000) return null

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null

        val sample = calculateInSampleSize(options.outWidth, options.outHeight, MAX_AVATAR_SIZE, MAX_AVATAR_SIZE)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        val cropped = centerCropSquare(decoded)
        val scaled = if (cropped.width != MAX_AVATAR_SIZE || cropped.height != MAX_AVATAR_SIZE) {
            Bitmap.createScaledBitmap(cropped, MAX_AVATAR_SIZE, MAX_AVATAR_SIZE, true)
        } else cropped

        val name = "avatar_${System.currentTimeMillis()}.jpg"
        val outFile = File(dir, name)
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        if (scaled !== cropped) scaled.recycle()
        if (cropped !== decoded) cropped.recycle()
        decoded.recycle()
        return outFile.absolutePath
    }

    fun clearUidCache(context: Context, uid: String) {
        // Cache gambar Compose dikelola oleh layer UI; folder per-UID menjaga isolasi.
        // Tidak menghapus file UID lain.
        val dir = avatarsDir(context, uid)
        if (dir.exists()) {
            // keep files; only caller decides. no-op to avoid cross-uid risk.
        }
    }

    fun isAvatarForUid(context: Context, uid: String, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        val dir = avatarsDir(context, uid)
        return file.exists() && file.absolutePath.startsWith(dir.absolutePath)
    }

    fun centerCropSquare(src: Bitmap): Bitmap {
        val rect = computeCenterCropRect(src.width, src.height)
        return Bitmap.createBitmap(src, rect[0], rect[1], rect[2], rect[3])
    }

    fun computeCenterCropRect(width: Int, height: Int): IntArray {
        val size = minOf(width, height)
        val left = ((width - size) / 2).coerceAtLeast(0)
        val top = ((height - size) / 2).coerceAtLeast(0)
        return intArrayOf(left, top, size, size)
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
}

