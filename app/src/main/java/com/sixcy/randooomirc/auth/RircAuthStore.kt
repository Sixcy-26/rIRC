package com.sixcy.randooomirc.auth

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class RircAuthStore(context: Context) {
    private val prefs = context.getSharedPreferences("rirc_auth", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())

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

    fun updateNickname(nick: String) {
        val clean = nick.trim()
        if (clean.isBlank()) return
        prefs.edit().putString(KEY_NICK, clean).apply()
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

        fun isPlaceholderDisplayName(nick: String): Boolean {
            val clean = nick.trim()
            return clean.isBlank() || clean.startsWith("Pengguna-", ignoreCase = true)
        }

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

    /**
     * Menghapus sesi aktif saja tanpa menghapus data profil/room/chat lokal per-UID,
     * sehingga jika akun dipulihkan lagi data perangkatnya tetap bisa dikembalikan.
     */
    fun clearSession() {
        prefs.edit()
            .remove(KEY_UID)
            .remove(KEY_NICK)
            .remove(KEY_BACKUP_DONE)
            .remove(KEY_LOCAL_SECRET_LEGACY)
            .apply()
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

    fun saveJoinedChannels(uid: String, channels: Set<String>) {
        val clean = channels.mapNotNull { it.trim().lowercase().removePrefix("#").ifBlank { null } }.toSet()
        prefs.edit().putStringSet("joined_channels_$uid", clean).apply()
    }

    fun loadJoinedChannels(uid: String): Set<String> {
        return prefs.getStringSet("joined_channels_$uid", emptySet())
            ?.mapNotNull { it.trim().lowercase().removePrefix("#").ifBlank { null } }
            ?.toSet()
            ?: emptySet()
    }

    fun saveOpenTabs(uid: String, tabs: List<RircPersistedTab>) {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return
        val encoded = runCatching {
            json.encodeToString(kotlinx.serialization.builtins.ListSerializer(RircPersistedTab.serializer()), tabs)
        }.getOrNull() ?: return
        prefs.edit().putString("open_tabs_$safeUid", encoded).apply()
    }

    fun loadOpenTabs(uid: String): List<RircPersistedTab> {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return emptyList()
        val raw = prefs.getString("open_tabs_$safeUid", null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(RircPersistedTab.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun saveActiveTabId(uid: String, tabId: String) {
        val safeUid = uid.trim()
        if (safeUid.isBlank() || tabId.isBlank()) return
        prefs.edit().putString("active_tab_$safeUid", tabId).apply()
    }

    fun loadActiveTabId(uid: String): String? {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return null
        return prefs.getString("active_tab_$safeUid", null)?.takeIf { it.isNotBlank() }
    }

    fun saveDrafts(uid: String, drafts: Map<String, String>) {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return
        val clean = drafts.filterValues { it.isNotEmpty() }
        val encoded = runCatching { json.encodeToString(stringMapSerializer, clean) }.getOrNull() ?: return
        prefs.edit().putString("drafts_$safeUid", encoded).apply()
    }

    fun loadDrafts(uid: String): Map<String, String> {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return emptyMap()
        val raw = prefs.getString("drafts_$safeUid", null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching { json.decodeFromString(stringMapSerializer, raw) }.getOrDefault(emptyMap())
    }

    fun saveNickPubKeyMap(uid: String, map: Map<String, String>) {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return
        val clean = map.entries
            .mapNotNull { (k, v) ->
                val nk = k.trim().lowercase()
                val pk = v.trim().lowercase()
                if (nk.isBlank() || pk.isBlank()) null else nk to pk
            }
            .toMap()
        val encoded = runCatching { json.encodeToString(stringMapSerializer, clean) }.getOrNull() ?: return
        prefs.edit().putString("nick_pubkey_$safeUid", encoded).apply()
    }

    fun loadNickPubKeyMap(uid: String): Map<String, String> {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return emptyMap()
        val raw = prefs.getString("nick_pubkey_$safeUid", null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching { json.decodeFromString(stringMapSerializer, raw) }.getOrDefault(emptyMap())
    }

    fun saveKnownProfiles(uid: String, profiles: Map<String, String>) {
        // Simpan mapping pubkey->nick agar chat tidak fallback ke "Pengguna-xxxx" setelah restart.
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return
        val clean = profiles.entries
            .mapNotNull { (k, v) ->
                val pk = k.trim().lowercase()
                val nick = v.trim()
                if (pk.isBlank() || isPlaceholderDisplayName(nick)) null else pk to nick
            }
            .sortedBy { it.first }
            .take(1000)
            .associate { it.first to it.second }
        val encoded = runCatching { json.encodeToString(stringMapSerializer, clean) }.getOrNull() ?: return
        prefs.edit().putString("known_profiles_$safeUid", encoded).apply()
    }

    fun loadKnownProfiles(uid: String): Map<String, String> {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return emptyMap()
        val raw = prefs.getString("known_profiles_$safeUid", null).orEmpty()
        if (raw.isBlank() || raw == "{}") return emptyMap()
        val parsed = runCatching { json.decodeFromString(stringMapSerializer, raw) }.getOrElse {
            // Fallback kompatibilitas format JSON lama.
            val out = linkedMapOf<String, String>()
            val entryRegex = Regex(""""([^"\\]*(?:\\.[^"\\]*)*)"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
            entryRegex.findAll(raw).forEach { m ->
                val key = unescapeJson(m.groupValues[1]).trim().lowercase()
                val value = unescapeJson(m.groupValues[2]).trim()
                if (key.isNotBlank() && !isPlaceholderDisplayName(value)) out[key] = value
            }
            out
        }
        return parsed.entries
            .mapNotNull { (k, v) ->
                val pk = k.trim().lowercase()
                val nick = v.trim()
                if (pk.isBlank() || isPlaceholderDisplayName(nick)) null else pk to nick
            }
            .toMap()
    }

    fun saveUiPrefs(uid: String, fontScale: Float, emoteAnimationsEnabled: Boolean) {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return
        prefs.edit()
            .putFloat("ui_font_scale_$safeUid", fontScale.coerceIn(0.85f, 1.4f))
            .putBoolean("ui_emote_anim_$safeUid", emoteAnimationsEnabled)
            .apply()
    }

    fun loadUiPrefs(uid: String): Pair<Float, Boolean> {
        val safeUid = uid.trim()
        if (safeUid.isBlank()) return 1.0f to true
        val scale = prefs.getFloat("ui_font_scale_$safeUid", 1.0f).coerceIn(0.85f, 1.4f)
        val anim = prefs.getBoolean("ui_emote_anim_$safeUid", true)
        return scale to anim
    }

    fun saveRelays(relays: List<String>) {
        val clean = relays.map { it.trim() }.filter { it.startsWith("wss://") || it.startsWith("ws://") }.distinct()
        prefs.edit().putStringSet("relay_urls", clean.toSet()).apply()
        // Simpan juga urutan stabil
        prefs.edit().putString("relay_urls_ordered", clean.joinToString("\n")).apply()
    }

    fun loadRelays(defaults: List<String>): List<String> {
        val raw = prefs.getString("relay_urls_ordered", null)
        val list = raw?.lines()?.map { it.trim() }?.filter { it.startsWith("wss://") || it.startsWith("ws://") }?.distinct().orEmpty()
        return if (list.isNotEmpty()) list else defaults
    }

    private fun unescapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}

@Serializable
data class RircPersistedTab(
    val id: String,
    val label: String,
    val type: String,
    val peerKey: String = "",
    val isPubKey: Boolean = false,
)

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
