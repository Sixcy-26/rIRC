package com.sixcy.randooomirc.auth

import android.content.Context

class RircAuthStore(context: Context) {
    private val prefs = context.getSharedPreferences("rirc_auth", Context.MODE_PRIVATE)

    fun getUid(): String? = prefs.getString(KEY_UID, null)
    fun getNickname(): String = prefs.getString(KEY_NICK, "") ?: ""
    fun isLoggedIn(): Boolean = !getUid().isNullOrBlank() && getNickname().isNotBlank()
    fun isBackupDone(): Boolean = prefs.getBoolean(KEY_BACKUP_DONE, false)
    fun getNick(): String = getNickname()
    fun setBackupDone(done: Boolean) = markBackupDone(done)

    fun saveLocalAccount(uid: String, nick: String, backupDone: Boolean) {
        prefs.edit()
            .putString(KEY_UID, uid)
            .putString(KEY_NICK, nick)
            .putBoolean(KEY_BACKUP_DONE, backupDone)
            .remove(KEY_LOCAL_SECRET_LEGACY)
            .apply()
    }

    fun exportBackupPayload(privateKeyHex: String): String {
        val nick = getNickname()
        return encodeBackupPayload(nick = nick, privateKeyHex = privateKeyHex)
    }

    fun importBackupPayload(payload: String): RircBackupPayload = decodeBackupPayload(payload)

    companion object {
        private const val KEY_UID = "uid"
        private const val KEY_NICK = "nick"
        private const val KEY_BACKUP_DONE = "backup_done"
        private const val KEY_LOCAL_SECRET_LEGACY = "local_secret"

        fun encodeBackupPayload(nick: String, privateKeyHex: String): String {
            // Format JSON sederhana; tidak menyertakan secret lain.
            return "{\"v\":1,\"nick\":\"${escapeJson(nick)}\",\"priv\":\"${escapeJson(privateKeyHex)}\"}"
        }

        fun decodeBackupPayload(payload: String): RircBackupPayload {
            val nick = extractJsonString(payload, "nick").ifBlank { "tamu" }
            val priv = extractJsonString(payload, "priv")
            require(priv.isNotBlank()) { "Kode cadangan tidak valid." }
            return RircBackupPayload(nick = nick, privateKeyHex = priv)
        }

        internal fun escapeJson(value: String): String {
            val sb = StringBuilder(value.length + 8)
            value.forEach { ch ->
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '"' -> sb.append("\\\"")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun extractJsonString(json: String, key: String): String {
            val needle = "\"$key\":\""
            val start = json.indexOf(needle)
            if (start < 0) return ""
            val from = start + needle.length
            val sb = StringBuilder()
            var i = from
            while (i < json.length) {
                val ch = json[i]
                if ((ch == '\\') && (i + 1 < json.length)) {
                    val next = json[i + 1]
                    when (next) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> sb.append(next)
                    }
                    i += 2
                    continue
                }
                if (ch == '"') break
                sb.append(ch)
                i++
            }
            return sb.toString()
        }
    }

    fun setSession(uid: String, nickname: String) {
        prefs.edit()
            .putString(KEY_UID, uid)
            .putString(KEY_NICK, nickname)
            .putBoolean(KEY_BACKUP_DONE, false)
            .remove(KEY_LOCAL_SECRET_LEGACY)
            .apply()
    }

    fun markBackupDone(done: Boolean) {
        prefs.edit().putBoolean(KEY_BACKUP_DONE, done).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    fun saveProfile(uid: String, nick: String, location: String, avatarPath: String?) {
        prefs.edit()
            .putString("profile_nick_$uid", nick)
            .putString("profile_location_$uid", location)
            .putString("profile_avatar_$uid", avatarPath)
            .apply()
    }

    fun loadProfile(uid: String): Triple<String, String, String?> {
        val nick = prefs.getString("profile_nick_$uid", "") ?: ""
        val location = prefs.getString("profile_location_$uid", "") ?: ""
        val avatar = prefs.getString("profile_avatar_$uid", null)
        return Triple(nick, location, avatar)
    }

    fun saveNotificationPrefs(uid: String, enabled: Boolean, sound: Boolean, vibrate: Boolean, cuyVibrate: Boolean) {
        prefs.edit()
            .putBoolean("notif_enabled_$uid", enabled)
            .putBoolean("notif_sound_$uid", sound)
            .putBoolean("notif_vibrate_$uid", vibrate)
            .putBoolean("notif_cuy_vibrate_$uid", cuyVibrate)
            .apply()
    }

    fun loadNotificationPrefs(uid: String): RircNotificationPrefs {
        return RircNotificationPrefs(
            enabled = prefs.getBoolean("notif_enabled_$uid", true),
            soundEnabled = prefs.getBoolean("notif_sound_$uid", true),
            vibrateEnabled = prefs.getBoolean("notif_vibrate_$uid", true),
            cuyVibrateEnabled = prefs.getBoolean("notif_cuy_vibrate_$uid", true),
        )
    }
}

data class RircNotificationPrefs(
    val enabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val cuyVibrateEnabled: Boolean = true,
)

data class RircBackupPayload(
    val nick: String,
    val privateKeyHex: String,
)
