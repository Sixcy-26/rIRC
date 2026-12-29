package com.sixcy.randooomirc.data

import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.ui.model.ChatMessage
import com.sixcy.randooomirc.ui.model.ChatMessageKind
import com.sixcy.randooomirc.ui.model.ChatUser
import com.sixcy.randooomirc.ui.model.MessageDeliveryStatus
import com.sixcy.randooomirc.ui.model.ReplyPreview
import com.sixcy.randooomirc.ui.model.RircChatRow
import com.sixcy.randooomirc.ui.model.UserRole
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PersistedReplyPreview(
    val authorNick: String,
    val message: String,
    val targetEventId: String? = null,
    val targetPubKey: String? = null,
)

@Serializable
data class PersistedChatMessage(
    val localId: String,
    val channel: String,
    val canonicalKey: String,
    val eventId: String? = null,
    val createdAtEpochSec: Long,
    val timeLabel: String,
    val senderNick: String,
    val content: String,
    val kind: String = ChatMessageKind.MESSAGE.name,
    val isMine: Boolean = false,
    val replyTo: PersistedReplyPreview? = null,
    val senderPubKey: String? = null,
    val deliveryStatus: String? = null,
)

@Serializable
data class PersistedChatRow(
    val isSystem: Boolean = false,
    val canonicalKey: String,
    val eventId: String? = null,
    val createdAtEpochSec: Long,
    val timeLabel: String,
    val senderNick: String = "",
    val content: String,
    val isMine: Boolean = false,
    val isAction: Boolean = false,
    val replyTo: PersistedReplyPreview? = null,
    val mediaUrl: String? = null,
    val mediaLocalPath: String? = null,
    val senderPubKey: String? = null,
    val deliveryStatus: String? = null,
)

@Serializable
data class PersistedChatUser(
    val pubKey: String,
    val nick: String,
    val role: String = UserRole.REGULAR.name,
    val isBlockedByMe: Boolean = false,
    val verifiedLabel: String? = null,
    val location: String = "",
    val avatarPath: String? = null,
    val lastSeenEpochSec: Long = 0L,
)

@Serializable
data class PersistedChatSnapshot(
    val version: Int = 1,
    val events: List<NostrEvent> = emptyList(),
    val optimisticMessages: List<PersistedChatMessage> = emptyList(),
    val directMessages: Map<String, List<PersistedChatRow>> = emptyMap(),
    val statusRows: List<PersistedChatRow> = emptyList(),
    val users: List<PersistedChatUser> = emptyList(),
    val displayNames: Map<String, String> = emptyMap(),
    val metadataCreatedAt: Map<String, Long> = emptyMap(),
    val reactions: Map<String, Map<String, Int>> = emptyMap(),
    val deletedIds: List<String> = emptyList(),
    val hiddenIds: List<String> = emptyList(),
    val blockedPubkeys: List<String> = emptyList(),
)

/**
 * Penyimpanan lokal per-UID berbasis file JSON atomik.
 * Menyimpan riwayat pesan channel, optimistic lokal, DM, status, profil pengguna,
 * display name, reaksi, dan preferensi moderasi lokal agar dapat dipulihkan saat aplikasi dibuka ulang.
 */
class RircLocalChatStore(
    private val storageDir: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    },
) {
    private fun fileForUid(uid: String): File {
        val safeUid = uid.trim().ifBlank { "anon" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(storageDir, "$safeUid.json")
    }

    fun load(uid: String): PersistedChatSnapshot? {
        val file = fileForUid(uid)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return null
            json.decodeFromString(PersistedChatSnapshot.serializer(), raw)
        }.getOrNull()
    }

    fun save(uid: String, snapshot: PersistedChatSnapshot) {
        if (uid.isBlank()) return
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val target = fileForUid(uid)
            val tmp = File(storageDir, "${target.name}.tmp")
            val encoded = json.encodeToString(PersistedChatSnapshot.serializer(), snapshot)
            tmp.writeText(encoded, Charsets.UTF_8)
            if (target.exists()) {
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                }
            } else {
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    fun delete(uid: String) {
        if (uid.isBlank()) return
        runCatching {
            val file = fileForUid(uid)
            if (file.exists()) file.delete()
            val tmp = File(storageDir, "${file.name}.tmp")
            if (tmp.exists()) tmp.delete()
        }
    }
}

internal fun ReplyPreview.toPersisted(): PersistedReplyPreview =
    PersistedReplyPreview(
        authorNick = authorNick,
        message = message,
        targetEventId = targetEventId,
        targetPubKey = targetPubKey,
    )

internal fun PersistedReplyPreview.toDomain(): ReplyPreview =
    ReplyPreview(
        authorNick = authorNick,
        message = message,
        targetEventId = targetEventId,
        targetPubKey = targetPubKey,
    )

internal fun ChatMessage.toPersisted(localId: String, channel: String): PersistedChatMessage =
    PersistedChatMessage(
        localId = localId,
        channel = channel,
        canonicalKey = canonicalKey,
        eventId = eventId,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        senderNick = senderNick,
        content = content,
        kind = kind.name,
        isMine = isMine,
        replyTo = replyTo?.toPersisted(),
        senderPubKey = senderPubKey,
        deliveryStatus = deliveryStatus?.name,
    )

internal fun PersistedChatMessage.toDomain(): ChatMessage =
    ChatMessage(
        canonicalKey = canonicalKey,
        eventId = eventId,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        senderNick = senderNick,
        content = content,
        kind = runCatching { ChatMessageKind.valueOf(kind) }.getOrDefault(ChatMessageKind.MESSAGE),
        isMine = isMine,
        replyTo = replyTo?.toDomain(),
        senderPubKey = senderPubKey,
        deliveryStatus = deliveryStatus?.let { raw -> runCatching { MessageDeliveryStatus.valueOf(raw) }.getOrNull() },
    )

internal fun RircChatRow.toPersisted(): PersistedChatRow = when (this) {
    is RircChatRow.System -> PersistedChatRow(
        isSystem = true,
        canonicalKey = canonicalKey,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        content = content,
    )
    is RircChatRow.Message -> PersistedChatRow(
        isSystem = false,
        canonicalKey = canonicalKey,
        eventId = eventId,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        senderNick = senderNick,
        content = content,
        isMine = isMine,
        isAction = isAction,
        replyTo = replyTo?.toPersisted(),
        mediaUrl = mediaUrl,
        mediaLocalPath = mediaLocalPath,
        senderPubKey = senderPubKey,
        deliveryStatus = deliveryStatus?.name,
    )
}

internal fun PersistedChatRow.toDomain(): RircChatRow = if (isSystem) {
    RircChatRow.System(
        canonicalKey = canonicalKey,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        content = content,
    )
} else {
    RircChatRow.Message(
        canonicalKey = canonicalKey,
        eventId = eventId,
        createdAtEpochSec = createdAtEpochSec,
        timeLabel = timeLabel,
        senderNick = senderNick,
        content = content,
        isMine = isMine,
        isAction = isAction,
        replyTo = replyTo?.toDomain(),
        mediaUrl = mediaUrl,
        mediaLocalPath = mediaLocalPath,
        senderPubKey = senderPubKey,
        deliveryStatus = deliveryStatus?.let { raw -> runCatching { MessageDeliveryStatus.valueOf(raw) }.getOrNull() },
    )
}

internal fun ChatUser.toPersisted(): PersistedChatUser = PersistedChatUser(
    pubKey = pubKey,
    nick = nick,
    role = role.name,
    isBlockedByMe = isBlockedByMe,
    verifiedLabel = verifiedLabel,
    location = location,
    avatarPath = avatarPath,
    lastSeenEpochSec = lastSeenEpochSec,
)

internal fun PersistedChatUser.toDomain(): ChatUser = ChatUser(
    pubKey = pubKey,
    nick = nick,
    role = runCatching { UserRole.valueOf(role) }.getOrDefault(UserRole.REGULAR),
    isBlockedByMe = isBlockedByMe,
    verifiedLabel = verifiedLabel,
    location = location,
    avatarPath = avatarPath,
    lastSeenEpochSec = lastSeenEpochSec,
)
