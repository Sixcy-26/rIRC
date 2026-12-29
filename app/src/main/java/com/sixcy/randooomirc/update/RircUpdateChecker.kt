package com.sixcy.randooomirc.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import java.net.HttpURLConnection
import java.net.URL

object RircUpdateChecker {
    const val RELEASES_API = "https://api.github.com/repos/Sixcy-26/rIRC/releases/latest"
    const val RELEASES_PAGE = "https://github.com/Sixcy-26/rIRC/releases"
    private const val PREFS = "rirc_update_prefs"
    private const val KEY_LAST_NOTIFIED_TAG = "last_notified_tag"
    private const val KEY_LAST_CHECKED_AT = "last_checked_at"

    data class UpdateInfo(
        val hasUpdate: Boolean,
        val latestTag: String,
        val latestVersionName: String,
        val releaseNotes: String,
        val releaseUrl: String,
        val apkSha256: String?,
        val apkDownloadUrl: String = "",
        val checkError: String? = null,
    )

    fun getCurrentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }
    }

    fun getCurrentVersionCode(context: Context): Long {
        return try {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode.toLong()
        } catch (_: Exception) {
            0L
        }
    }

    suspend fun checkForUpdate(currentVersionName: String): UpdateInfo = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "rIRC-update-check")
                connectTimeout = 10000
                readTimeout = 10000
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }
                    .orEmpty()
                if (code !in 200..299) {
                    val msg = when (code) {
                        404 -> "Rilis belum ditemukan."
                        403 -> "Akses cek pembaruan dibatasi (HTTP 403)."
                        else -> "Gagal cek pembaruan (HTTP $code)."
                    }
                    return@withContext UpdateInfo(false, "", currentVersionName, "", RELEASES_PAGE, null, checkError = msg)
                }
                if (body.isBlank()) {
                    return@withContext UpdateInfo(false, "", currentVersionName, "", RELEASES_PAGE, null, checkError = "Respons pembaruan kosong.")
                }
                parseReleaseJson(body, currentVersionName)
            } finally {
                try { conn.disconnect() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
            // Offline / timeout / parse error: jangan blokir, tapi beri info error untuk UI.
            UpdateInfo(false, "", currentVersionName, "", RELEASES_PAGE, null, checkError = "Tidak bisa terhubung ke server pembaruan.")
        }
    }

    fun parseReleaseJson(jsonStr: String, currentVersionName: String): UpdateInfo {
        val tag = extractJsonString(jsonStr, "tag_name").trim()
        val body = extractJsonString(jsonStr, "body").trim()
        val htmlUrl = extractJsonString(jsonStr, "html_url").ifBlank { RELEASES_PAGE }
        val latestName = normalizeVersion(tag)
        val hasNewer = isVersionNewer(currentVersionName, latestName)
        val sha = extractSha256(body)
        val apkUrl = extractApkDownloadUrl(jsonStr).ifBlank { htmlUrl }
        return UpdateInfo(
            hasUpdate = hasNewer && latestName.isNotBlank(),
            latestTag = tag,
            latestVersionName = latestName,
            releaseNotes = body,
            releaseUrl = htmlUrl,
            apkSha256 = sha,
            apkDownloadUrl = apkUrl,
        )
    }

    internal fun extractJsonString(json: String, key: String): String {
        // Parser minimal untuk field string top-level JSON GitHub Releases.
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        val raw = pattern.find(json)?.groupValues?.getOrNull(1) ?: return ""
        return raw
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    internal fun extractApkDownloadUrl(json: String): String {
        // Cari URL download APK dari asset release (tanpa parser JSON penuh).
        // GitHub API bisa menyertakan objek nested (mis. uploader), jadi jangan andalkan blok asset tunggal.
        val urlRegex = Regex(""""browser_download_url"\s*:\s*"((?:\\.|[^"\\])*(?:\\.apk))"""", RegexOption.IGNORE_CASE)
        val raw = urlRegex.find(json)?.groupValues?.getOrNull(1).orEmpty()
        if (raw.isNotBlank()) return raw.replace("\\/", "/")

        // Fallback: ambil URL apk dari field apa pun.
        val loose = Regex(""""((?:https?:\\?/\\?/[^"\\\s]+?\\.apk))"""", RegexOption.IGNORE_CASE)
        return loose.find(json)?.groupValues?.getOrNull(1).orEmpty().replace("\\/", "/")
    }

    fun downloadApk(context: Context, url: String, onProgress: (Int) -> Unit): java.io.File {
        val updatesDir = java.io.File(context.cacheDir, "updates").apply { mkdirs() }
        val outFile = java.io.File(updatesDir, "rirc-update.apk")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
        }
        try {
            conn.connect()
            val total = conn.contentLength
            conn.inputStream.use { input ->
                outFile.outputStream().use { output ->
                    val buf = ByteArray(8192)
                    var read: Int
                    var downloaded = 0
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                    }
                    output.flush()
                }
            }
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
        return outFile
    }

    fun installDownloadedApk(context: Context, file: java.io.File): String? {
        val canInstall = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
        if (!canInstall) {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}")
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return "Izinkan pemasangan dari sumber ini, lalu tekan Pasang lagi."
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return null
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    fun extractSha256(text: String): String? {
        // Cari hash SHA-256 hex 64 char (mis. di tabel release notes).
        val regex = Regex("\\b([A-Fa-f0-9]{64})\\b")
        return regex.find(text)?.groupValues?.getOrNull(1)?.uppercase()
    }

    fun isVersionNewer(current: String, latest: String): Boolean {
        val cur = parseVersionNumbers(current)
        val lat = parseVersionNumbers(latest)
        if (cur.isEmpty() || lat.isEmpty()) return false
        val size = maxOf(cur.size, lat.size)
        for (i in 0 until size) {
            val c = cur.getOrNull(i) ?: 0
            val l = lat.getOrNull(i) ?: 0
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    internal fun parseVersionNumbers(raw: String): List<Int> {
        val clean = normalizeVersion(raw)
            .substringBefore('-') // buang suffix seperti -rirc
            .trim()
        if (clean.isBlank()) return emptyList()
        val parts = clean.split('.')
        if (parts.isEmpty()) return emptyList()
        val nums = parts.map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: return emptyList() }
        return nums
    }

    fun shouldNotify(context: Context, latestTag: String): Boolean {
        if (latestTag.isBlank()) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_NOTIFIED_TAG, "") != latestTag
    }

    fun markNotified(context: Context, latestTag: String) {
        if (latestTag.isBlank()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_NOTIFIED_TAG, latestTag)
            .apply()
    }

    fun shouldCheckNow(context: Context, minIntervalMs: Long): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
        return System.currentTimeMillis() - last >= minIntervalMs
    }

    fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECKED_AT, System.currentTimeMillis())
            .apply()
    }

    fun clearLocalState(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
