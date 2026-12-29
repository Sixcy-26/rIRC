package com.sixcy.randooomirc.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sixcy.randooomirc.MainActivity
import com.sixcy.randooomirc.R

object RircNotifier {
    const val CHANNEL_CHAT = "rirc_chat_msg"
    const val CHANNEL_CUY = "rirc_cuy_alert"
    const val CHANNEL_SERVICE = "rirc_connection_service"

    val CUY_VIBRATION_PATTERN = RircNotificationRules.CUY_VIBRATION_PATTERN
    private val NORMAL_VIBRATION_PATTERN = RircNotificationRules.NORMAL_VIBRATION_PATTERN

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val chat = NotificationChannel(CHANNEL_CHAT, "Pesan Chat", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Notifikasi pesan chat masuk"
            enableVibration(true)
            vibrationPattern = NORMAL_VIBRATION_PATTERN
            setSound(soundUri, audioAttrs)
        }
        val cuy = NotificationChannel(CHANNEL_CUY, "Panggilan CUY", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Notifikasi panggilan CUY dengan getar beritme"
            enableVibration(true)
            vibrationPattern = CUY_VIBRATION_PATTERN
            setSound(soundUri, audioAttrs)
        }
        val service = NotificationChannel(CHANNEL_SERVICE, "Koneksi rIRC", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Menjaga koneksi chat tetap aktif"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(chat)
        nm.createNotificationChannel(cuy)
        nm.createNotificationChannel(service)
    }

    fun canPost(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyIncoming(
        context: Context,
        uid: String,
        roomId: String,
        roomLabel: String,
        senderLabel: String,
        message: String,
        isCuy: Boolean,
        soundEnabled: Boolean,
        vibrateEnabled: Boolean,
        cuyVibrateEnabled: Boolean,
    ) {
        if (!canPost(context)) return
        ensureChannels(context)

        val channelId = if (isCuy) CHANNEL_CUY else CHANNEL_CHAT
        val groupKey = "rirc:$uid:$roomId"
        val notifId = notificationId(uid, roomId, message)
        val summaryId = summaryId(uid)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(context, roomId.hashCode(), intent, pendingFlags)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(roomLabel)
            .setContentText("$senderLabel: $message")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$senderLabel: $message"))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setCategory(if (isCuy) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(groupKey)
            .setOnlyAlertOnce(false)
            .setPriority(if (isCuy) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        if (!soundEnabled) {
            builder.setSilent(true)
        }
        if (vibrateEnabled) {
            val pattern = if (isCuy && cuyVibrateEnabled) CUY_VIBRATION_PATTERN else NORMAL_VIBRATION_PATTERN
            builder.setVibrate(pattern)
        } else {
            builder.setVibrate(longArrayOf(0L))
        }

        val summary = NotificationCompat.Builder(context, CHANNEL_CHAT)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle("rIRC")
            .setContentText("Pesan baru")
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .build()

        val nm = NotificationManagerCompat.from(context)
        nm.notify(groupKey, notifId, builder.build())
        nm.notify(groupKey, summaryId, summary)
    }

    fun cancelRoom(context: Context, uid: String, roomId: String) {
        val groupKey = roomGroupKey(uid, roomId)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            nm.activeNotifications
                .filter { it.tag == groupKey }
                .forEach { nm.cancel(it.tag, it.id) }
        } else {
            NotificationManagerCompat.from(context).cancel(groupKey, summaryId(uid))
        }
    }

    fun cancelAllForUid(context: Context, uid: String?) {
        if (uid.isNullOrBlank()) {
            NotificationManagerCompat.from(context).cancelAll()
            return
        }
        val prefix = "rirc:$uid:"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            nm.activeNotifications
                .filter { it.tag?.startsWith(prefix) == true }
                .forEach { nm.cancel(it.tag, it.id) }
        } else {
            NotificationManagerCompat.from(context).cancelAll()
        }
    }

    fun isCuyTrigger(content: String): Boolean = RircNotificationRules.isCuyTrigger(content)

    fun canPostNotifications(context: Context): Boolean = canPost(context)

    fun roomGroupKey(uid: String, roomId: String): String = RircNotificationRules.roomGroupKey(uid, roomId)

    private fun notificationId(uid: String, roomId: String, message: String): Int {
        return ("$uid|$roomId|${message.hashCode()}|${System.currentTimeMillis() / 2000}").hashCode()
    }

    private fun summaryId(uid: String): Int = ("summary|$uid").hashCode()
}
