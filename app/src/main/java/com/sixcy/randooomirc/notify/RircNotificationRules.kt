package com.sixcy.randooomirc.notify

object RircNotificationRules {
    // Pola getar beritme CUY: diam, pendek, jeda, pendek, jeda, panjang, jeda, cepat
    val CUY_VIBRATION_PATTERN = longArrayOf(0, 120, 90, 120, 180, 260, 110, 140)
    val NORMAL_VIBRATION_PATTERN = longArrayOf(0, 180, 80, 180)

    fun isCuyTrigger(content: String): Boolean {
        val lower = content.lowercase()
        return lower.contains("cuy!!") || Regex("(^|\\s)cuy([!\\s.,?]|$)").containsMatchIn(lower)
    }

    fun roomGroupKey(uid: String, roomId: String): String = "rirc:$uid:$roomId"

    fun shouldNotifyIncoming(
        enabled: Boolean,
        isMine: Boolean,
        roomId: String,
        activeRoomId: String,
        alreadySeen: Boolean,
    ): Boolean {
        if (!enabled) return false
        if (isMine) return false
        if (alreadySeen) return false
        if (roomId == activeRoomId) return false
        return true
    }
}
