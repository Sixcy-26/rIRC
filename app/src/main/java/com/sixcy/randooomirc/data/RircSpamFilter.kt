package com.sixcy.randooomirc.data

import kotlin.math.abs

/**
 * Filter anti-spam client-side (tanpa logging sensitif).
 * Tujuan: menahan flood hashtag/URL/burst sebelum masuk bucket room.
 */
object RircSpamFilter {
    data class Decision(val blocked: Boolean, val reason: String = "")

    fun isSpam(
        content: String,
        createdAtEpochSec: Long,
        authorPubKey: String,
        recentAuthorEvents: MutableList<Pair<Long, String>>,
        nowEpochSec: Long = System.currentTimeMillis() / 1000,
    ): Decision {
        val text = content.trim()
        if (text.isBlank()) return Decision(true, "kosong")

        val lower = text.lowercase()
        val hashtagCount = Regex("(^|\\s)#([a-z0-9_]{2,32})").findAll(lower).count()
        val urlMatches = Regex("https?://\\S+", RegexOption.IGNORE_CASE).findAll(text).toList()
        val urlCount = urlMatches.size
        val hasTrackingQuery = urlMatches.any { it.value.contains('?') && it.value.contains('=') }

        // Pola spam kuat (hashtag/URL massal) tetap diblokir.
        if (hashtagCount >= 4) return Decision(true, "hashtag")
        if (urlCount >= 2 && (hasTrackingQuery || hashtagCount >= 2)) return Decision(true, "url-massal")
        if (urlCount >= 3) return Decision(true, "url-massal")

        val isSimpleShort = text.length <= 80 && urlCount == 0 && hashtagCount <= 1
        val isCuyPing = lower == "cuy!!" || lower == "cuy" || lower == "cuy!"
        if (isSimpleShort || isCuyPing) {
            // Jangan blokir pesan tes normal / CUY / burst wajar.
            rememberRecent(recentAuthorEvents, createdAtEpochSec, normalize(text), nowEpochSec)
            return Decision(false)
        }

        // Burst/duplikat hanya untuk pesan mencurigakan (bukan pesan pendek biasa).
        val normalized = normalize(text)
        val windowSec = 45L
        recentAuthorEvents.removeAll { nowEpochSec - it.first > windowSec || abs(createdAtEpochSec - it.first) > windowSec }
        val duplicateCount = recentAuthorEvents.count { it.second == normalized }
        if (duplicateCount >= 2 && (urlCount >= 1 || hashtagCount >= 2 || text.length > 120)) {
            rememberRecent(recentAuthorEvents, createdAtEpochSec, normalized, nowEpochSec)
            return Decision(true, "duplikat")
        }
        val burstCount = recentAuthorEvents.count { abs(createdAtEpochSec - it.first) <= 10L }
        if (burstCount >= 8 && (urlCount >= 1 || hashtagCount >= 2)) {
            rememberRecent(recentAuthorEvents, createdAtEpochSec, normalized, nowEpochSec)
            return Decision(true, "burst")
        }

        rememberRecent(recentAuthorEvents, createdAtEpochSec, normalized, nowEpochSec)
        return Decision(false)
    }

    private fun rememberRecent(
        recent: MutableList<Pair<Long, String>>,
        createdAtEpochSec: Long,
        normalized: String,
        nowEpochSec: Long,
    ) {
        val windowSec = 45L
        recent.removeAll { nowEpochSec - it.first > windowSec || abs(createdAtEpochSec - it.first) > windowSec }
        recent += createdAtEpochSec to normalized
        trimRecent(recent)
    }

    fun shouldDropForStatus(eventKind: Int, hasPublicChannelShape: Boolean): Boolean {
        // Status hanya log sistem lokal; event publik kind 1 tidak boleh masuk.
        return eventKind == 1 && hasPublicChannelShape
    }

    fun looksLikeSpamContent(content: String): Boolean {
        val text = content.trim()
        if (text.isBlank()) return false
        val lower = text.lowercase()
        val isCuyPing = lower == "cuy!!" || lower == "cuy" || lower == "cuy!"
        if (isCuyPing) return false
        val hashtagCount = Regex("(^|\\s)#([a-z0-9_]{2,32})").findAll(lower).count()
        val urlMatches = Regex("https?://\\S+", RegexOption.IGNORE_CASE).findAll(text).toList()
        val urlCount = urlMatches.size
        val hasTrackingQuery = urlMatches.any { it.value.contains('?') && it.value.contains('=') }
        if (hashtagCount >= 4) return true
        if (urlCount >= 2 && (hasTrackingQuery || hashtagCount >= 2)) return true
        if (urlCount >= 3) return true
        return false
    }

    private fun normalize(text: String): String {
        return text.lowercase()
            .replace(Regex("https?://\\S+"), " <u> ")
            .replace(Regex("#[a-z0-9_]{2,32}"), " <t> ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(180)
    }

    private fun trimRecent(list: MutableList<Pair<Long, String>>) {
        while (list.size > 20) list.removeAt(0)
    }
}
