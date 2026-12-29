package com.sixcy.randooomirc.ui.model

enum class ConnectionState {
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
}

enum class AuthScreenMode {
    CREATE_ACCOUNT,
    SIGN_IN,
}

data class AuthUiState(
    val mode: AuthScreenMode = AuthScreenMode.CREATE_ACCOUNT,
    val nickname: String = "",
    val backupCodeInput: String = "",
    val backupPasswordInput: String = "",
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

enum class ChatTabType {
    STATUS,
    CHANNEL,
    DIRECT_MESSAGE,
}

sealed interface RircTabKey {
    val id: String

    data object Status : RircTabKey {
        override val id: String = "status"
    }

    data class Channel(val channel: String) : RircTabKey {
        override val id: String = "channel:${channel.lowercase()}"
    }

    data class DirectMessage(
        val peerKey: String,
        val label: String = peerKey,
        val isPubKey: Boolean = false,
    ) : RircTabKey {
        override val id: String = if (isPubKey) "dm:pk:${peerKey.lowercase()}" else "dm:nick:${normalizeNick(peerKey)}"
        val peer: String get() = peerKey // compat

        companion object {
            fun fromNick(nick: String): DirectMessage {
                val normalized = normalizeNick(nick)
                return DirectMessage(peerKey = normalized, label = nick.trim().removePrefix("@"), isPubKey = false)
            }
            fun fromPubKey(pubkeyHex: String, label: String): DirectMessage {
                val pk = pubkeyHex.trim().lowercase()
                return DirectMessage(peerKey = pk, label = label.ifBlank { "Pengguna" }, isPubKey = true)
            }
            fun isHexPubKey(value: String): Boolean {
                val v = value.trim().lowercase()
                return v.length == 64 && v.all { it in '0'..'9' || it in 'a'..'f' }
            }
            fun normalizeNick(value: String): String = value.trim().removePrefix("@").lowercase()
            fun fromTabId(tabId: String, fallbackLabel: String = ""): DirectMessage? {
                return when {
                    tabId.startsWith("dm:pk:") -> {
                        val pk = tabId.removePrefix("dm:pk:")
                        DirectMessage(peerKey = pk, label = fallbackLabel.ifBlank { "Pengguna" }, isPubKey = true)
                    }
                    tabId.startsWith("dm:nick:") -> {
                        val nick = tabId.removePrefix("dm:nick:")
                        DirectMessage(peerKey = nick, label = fallbackLabel.ifBlank { nick }, isPubKey = false)
                    }
                    tabId.startsWith("dm:") -> { // legacy
                        val nick = tabId.removePrefix("dm:")
                        DirectMessage(peerKey = nick, label = fallbackLabel.ifBlank { nick }, isPubKey = false)
                    }
                    else -> null
                }
            }
        }
    }
}
data class ChatTab(
    val id: String,
    val label: String,
    val type: ChatTabType,
    val unreadCount: Int = 0,
    val key: RircTabKey = when (type) {
        ChatTabType.STATUS -> RircTabKey.Status
        ChatTabType.CHANNEL -> RircTabKey.Channel(label.removePrefix("#"))
        ChatTabType.DIRECT_MESSAGE -> RircTabKey.DirectMessage.fromNick(label.removePrefix("DM ").trim())
    },
)

enum class ChatMessageKind {
    SYSTEM,
    MESSAGE,
    ACTION,
}

enum class UserRole {
    OWNER,   // @
    MOD,     // %
    TRUSTED, // +
    REGULAR,
}

data class ChatUser(
    val pubKey: String,
    val nick: String,
    val role: UserRole = UserRole.REGULAR,
    val isBlockedByMe: Boolean = false,
    val verifiedLabel: String? = null, // Label awam; detail teknis (NIP-05/npub) ada di /whois.
    val location: String = "",
    val avatarPath: String? = null,
    val lastSeenEpochSec: Long = 0L,
) {
    val rolePrefix: String
        get() = when (role) {
            UserRole.OWNER -> "@"
            UserRole.MOD -> "%"
            UserRole.TRUSTED -> "+"
            UserRole.REGULAR -> ""
        }

    fun isOnline(nowEpochSec: Long = System.currentTimeMillis() / 1000): Boolean {
        if (lastSeenEpochSec <= 0L) return false
        return (nowEpochSec - lastSeenEpochSec) <= 5 * 60L
    }
}

enum class MessageDeliveryStatus {
    PENDING,
    SENT,
    FAILED,
}

data class ReplyPreview(
    val authorNick: String,
    val message: String,
    val targetEventId: String? = null,
    val targetPubKey: String? = null,
)

data class ChatMessage(
    val canonicalKey: String,
    val eventId: String? = null,
    val createdAtEpochSec: Long,
    val timeLabel: String,
    val senderNick: String,
    val content: String,
    val kind: ChatMessageKind = ChatMessageKind.MESSAGE,
    val isMine: Boolean = false,
    val replyTo: ReplyPreview? = null,
    val senderPubKey: String? = null,
    val deliveryStatus: MessageDeliveryStatus? = null,
    val reactions: Map<String, Int> = emptyMap(),
)

sealed interface RircChatRow {
    val canonicalKey: String
    val createdAtEpochSec: Long
    val timeLabel: String

    data class System(
        override val canonicalKey: String,
        override val createdAtEpochSec: Long,
        override val timeLabel: String,
        val content: String,
    ) : RircChatRow

    data class Message(
        override val canonicalKey: String,
        override val createdAtEpochSec: Long,
        override val timeLabel: String,
        val eventId: String? = null,
        val senderNick: String,
        val content: String,
        val isMine: Boolean = false,
        val isAction: Boolean = false,
        val replyTo: ReplyPreview? = null,
        val mediaUrl: String? = null,
        val mediaLocalPath: String? = null,
        val senderPubKey: String? = null,
        val deliveryStatus: MessageDeliveryStatus? = null,
        val reactions: Map<String, Int> = emptyMap(),
    ) : RircChatRow
}

data class RircConversationState(
    val key: RircTabKey,
    val rows: List<RircChatRow> = emptyList(),
    val draft: String = "",
    val unreadCount: Int = 0,
    val replyTo: ReplyPreview? = null,
)

data class RelayStatusUi(
    val url: String,
    val state: String,
    val lastError: String = "",
)

data class RelayStatsUi(
    val eventCount: Int = 0,
    val eoseCount: Int = 0,
    val okCount: Int = 0,
    val closedCount: Int = 0,
    val noticeCount: Int = 0,
)

data class RircUiState(
    val appTitle: String = "Randooom IRC",
    val channelName: String = "#indonesia",
    val activeRelayLabel: String = "Server Obrolan",
    val connectionState: ConnectionState = ConnectionState.CONNECTING,
    val myNick: String = "tamu",
    val tabs: List<ChatTab> = emptyList(),
    val activeTabId: String = "status",
    val activeTabKey: RircTabKey = RircTabKey.Status,
    val conversations: Map<String, RircConversationState> = emptyMap(),
    val messages: List<ChatMessage> = emptyList(),
    val users: List<ChatUser> = emptyList(),
    val inputText: String = "",
    val isUserPanelOpen: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isDemoMode: Boolean = false,
    val isDiagnosticsOpen: Boolean = false,
    val relayStatuses: List<RelayStatusUi> = emptyList(),
    val relayStats: RelayStatsUi = RelayStatsUi(),
    val sinceHours: Int = 2,
    val limitMax: Int = 100,
    val myPubKeyDisplay: String = "",
    val signerAvailable: Boolean = false,
    val signerBusy: Boolean = false,
    val signerMode: String = "Lokal",
    val statusMessage: String? = null,
    val isLoggedIn: Boolean = false,
    val needsBackupCheckpoint: Boolean = false,
    val backupReminderDismissed: Boolean = false,
    val isBackupScreenOpen: Boolean = false,
    val generatedBackupCode: String = "",
    val backupPasswordInput: String = "",
    val backupPasswordConfirmInput: String = "",
    val auth: AuthUiState = AuthUiState(),
    val isSettingsOpen: Boolean = false,
    val isProfileEditorOpen: Boolean = false,
    val profileNickInput: String = "",
    val profileLocationInput: String = "",
    val profileAvatarPath: String? = null,
    val selectedProfileUser: ChatUser? = null,
    val selectedMessageForAction: RircChatRow.Message? = null,
    val viewerMediaUrl: String? = null,
    val viewerMediaLocalPath: String? = null,
    val isPrivacyOpen: Boolean = false,
    val notifEnabled: Boolean = true,
    val notifSoundEnabled: Boolean = true,
    val notifVibrateEnabled: Boolean = true,
    val notifCuyVibrateEnabled: Boolean = true,

    // Tampilan
    val chatFontScale: Float = 1.0f,
    val emoteAnimationsEnabled: Boolean = true,
    val blockedUsers: List<ChatUser> = emptyList(),

    // Relay manual
    val configuredRelays: List<String> = emptyList(),
    val relayInputDraft: String = "",

    // Pembaruan aplikasi (GitHub Releases)
    val updateAvailable: Boolean = false,
    val updateLatestVersion: String = "",
    val updateNotes: String = "",
    val updateReleaseUrl: String = "",
    val updateSha256: String = "",
    val updateDismissedTag: String = "",
    val isCheckingUpdate: Boolean = false,
) {
    val visibleUsers: List<ChatUser> = users
        .filterNot { it.isBlockedByMe }
        .sortedWith(
            compareBy<ChatUser> {
                when (it.role) {
                    UserRole.OWNER -> 0
                    UserRole.MOD -> 1
                    UserRole.TRUSTED -> 2
                    UserRole.REGULAR -> 3
                }
            }.thenBy { it.nick.lowercase() }
        )

    val activeUserCount: Int = visibleUsers.count { it.isOnline() }

    val activeConversation: RircConversationState
        get() = conversations[activeTabId] ?: RircConversationState(key = activeTabKey)

    val activeRows: List<RircChatRow>
        get() = activeConversation.rows
}









