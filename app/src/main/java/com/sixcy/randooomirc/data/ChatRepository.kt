package com.sixcy.randooomirc.data

import com.sixcy.randooomirc.auth.RircAuthStore
import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.NostrTags
import com.sixcy.randooomirc.nostr.OkHttpNostrRelayClient
import com.sixcy.randooomirc.nostr.RelayConnectionState
import com.sixcy.randooomirc.nostr.RelayMessage
import com.sixcy.randooomirc.nostr.RelayStats
import com.sixcy.randooomirc.nostr.RircNostrDefaults
import com.sixcy.randooomirc.ui.model.ChatMessage
import com.sixcy.randooomirc.ui.model.ChatMessageKind
import com.sixcy.randooomirc.ui.model.ChatUser
import com.sixcy.randooomirc.ui.model.MessageDeliveryStatus
import com.sixcy.randooomirc.ui.model.ReplyPreview
import com.sixcy.randooomirc.ui.model.UserRole
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class HiddenMessageEntry(
    val eventId: String,
    val hiddenByUid: String,
    val reason: String = "Sembunyikan untuk saya",
)

/**
 * Repository chat per-UID.
 * - Validasi protokol (id/signature/kind/tag) dipisah dari filter client-side.
 * - State memori/tombstone/subscription di-reset saat UID kosong.
 */
class ChatRepository(
    private val relayClient: NostrRelayClient,
    private val validator: NostrEventValidator,
    private val baseMediaDir: File,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localStore: RircLocalChatStore? = null,
) {
    private val mutex = Mutex()
    private val metadataJson = Json { ignoreUnknownKeys = true }

    private val _activeUid = MutableStateFlow<String?>(null)
    val activeUid: StateFlow<String?> = _activeUid.asStateFlow()

    @Volatile
    var dmDecryptor: ((NostrEvent) -> String?)? = null

    val relayConnectionStates: StateFlow<Map<String, RelayConnectionState>> = relayClient.connectionStates
    val relayStats: StateFlow<RelayStats> = (relayClient as? OkHttpNostrRelayClient)?.stats
        ?: MutableStateFlow(RelayStats())
    val relayLastErrors: StateFlow<Map<String, String>> = (relayClient as? OkHttpNostrRelayClient)?.lastErrors
        ?: MutableStateFlow(emptyMap())

    private val messagesById = linkedMapOf<String, NostrEvent>()
    private val optimisticByLocalId = linkedMapOf<String, ChatMessage>()
    private val optimisticChannelByLocalId = mutableMapOf<String, String>() // localId/eventId -> channel tag
    private val acceptedPublishIds = mutableSetOf<String>() // event ids accepted by at least one relay
    private val deletedIds = mutableSetOf<String>()
    private val tombstonesByTargetId = linkedMapOf<String, Tombstone>() // targetId -> tombstone
    private val hiddenByMe = mutableSetOf<String>() // event ids hidden client-side
    private val blockedPubkeys = mutableSetOf<String>()
    private val reactionCounts = mutableMapOf<String, MutableMap<String, Int>>() // targetId -> emoji -> count
    private val seenReactionIds = linkedSetOf<String>()
    private val seenEventIds = linkedSetOf<String>()
    private val requestedMetadataPubkeys = mutableSetOf<String>()
    private val recentAuthorEvents = mutableMapOf<String, MutableList<Pair<Long, String>>>() // pubkey -> (ts, normalized)
    private val displayNameByPubKey = mutableMapOf<String, String>() // pubkey(lower) -> nick/name
    private val metadataCreatedAtByPubKey = mutableMapOf<String, Long>() // pubkey(lower) -> latest kind 0 createdAt
    private val lastSeenByPubKey = mutableMapOf<String, Long>() // pubkey(lower) -> last seen epoch sec
    private val metadataRequestedPubKeys = mutableSetOf<String>()
    @Volatile private var ownPubKey: String? = null
    @Volatile private var ownNick: String? = null
    private var persistJob: kotlinx.coroutines.Job? = null

    private data class Tombstone(val authorPubKey: String, val storedAtSec: Long)
    private data class ParsedProfileMetadata(
        val nick: String? = null,
        val location: String? = null,
        val avatarUrl: String? = null,
    )

    private val _channelMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val _users = MutableStateFlow<List<ChatUser>>(emptyList())

    // Per-scope rows (Status / Channel / DirectMessage)
    private val statusRows = mutableListOf<com.sixcy.randooomirc.ui.model.RircChatRow>()
    private val channelRowsByChannel = linkedMapOf<String, MutableList<com.sixcy.randooomirc.ui.model.RircChatRow>>()
    private val dmRowsByPeer = linkedMapOf<String, MutableList<com.sixcy.randooomirc.ui.model.RircChatRow>>()
    private val _conversationRows = MutableStateFlow<Map<String, List<com.sixcy.randooomirc.ui.model.RircChatRow>>>(emptyMap())

    private var ingestJob: kotlinx.coroutines.Job? = null

    init {
        val now = System.currentTimeMillis() / 1000
        statusRows.add(
            com.sixcy.randooomirc.ui.model.RircChatRow.System(
                canonicalKey = "status-init-${now}-${System.nanoTime()}",
                createdAtEpochSec = now,
                timeLabel = formatTime(now),
                content = "Siap. Pilih room untuk mulai ngobrol.",
            )
        )
        _conversationRows.value = mapOf(com.sixcy.randooomirc.ui.model.RircTabKey.Status.id to statusRows.toList())
    }

    fun observeMessages(channel: String): Flow<List<ChatMessage>> = _channelMessages.asStateFlow()
    fun observeUsers(channel: String): Flow<List<ChatUser>> = _users.asStateFlow()

    fun observeConversationRows(tabKey: com.sixcy.randooomirc.ui.model.RircTabKey): Flow<List<com.sixcy.randooomirc.ui.model.RircChatRow>> =
        _conversationRows.map { it[tabKey.id].orEmpty() }

    fun observeAllConversationRows(): Flow<Map<String, List<com.sixcy.randooomirc.ui.model.RircChatRow>>> = _conversationRows.asStateFlow()

    suspend fun appendStatusLog(content: String) {
        val now = System.currentTimeMillis() / 1000
        mutex.withLock {
            statusRows.add(
                com.sixcy.randooomirc.ui.model.RircChatRow.System(
                    canonicalKey = "status-${now}-${content.hashCode()}-${System.nanoTime()}",
                    createdAtEpochSec = now,
                    timeLabel = formatTime(now),
                    content = content,
                )
            )
            publishConversationRowsLocked()
        }
    }

    suspend fun appendDirectMessage(
        peerNick: String,
        content: String,
        isMine: Boolean,
        senderNick: String,
        mediaUrl: String? = null,
        mediaLocalPath: String? = null,
    ) {
        val now = System.currentTimeMillis() / 1000
        val isPk = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.isHexPubKey(peerNick)
        val keyObj = if (isPk) {
            com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(peerNick, peerNick.take(8))
        } else {
            com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(peerNick)
        }
        val key = keyObj.id
        mutex.withLock {
            val list = dmRowsByPeer.getOrPut(key) { mutableListOf() }
            list.add(
                com.sixcy.randooomirc.ui.model.RircChatRow.Message(
                    canonicalKey = "${key}-${now}-${System.nanoTime()}",
                    eventId = null,
                    createdAtEpochSec = now,
                    timeLabel = formatTime(now),
                    senderNick = senderNick,
                    content = content,
                    isMine = isMine,
                    isAction = false,
                    replyTo = null,
                    mediaUrl = mediaUrl,
                    mediaLocalPath = mediaLocalPath,
                )
            )
            publishConversationRowsLocked()
            schedulePersistLocked()
        }
    }

    suspend fun promoteDirectMessageRoom(nick: String, pubKeyHex: String) {
        val nickKey = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(nick).id
        val pkKey = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(pubKeyHex, nick).id
        if (nickKey == pkKey) return
        mutex.withLock {
            val nickRows = dmRowsByPeer.remove(nickKey) ?: return@withLock
            val pkRows = dmRowsByPeer.getOrPut(pkKey) { mutableListOf() }
            val merged = (pkRows + nickRows).distinctBy { it.canonicalKey }.sortedBy { it.createdAtEpochSec }
            pkRows.clear()
            pkRows.addAll(merged)
            publishConversationRowsLocked()
            schedulePersistLocked()
        }
    }
    fun start() {
        if (ingestJob != null) return
        ingestJob = scope.launch {
            relayClient.incomingMessages.collect { message ->
                handleRelayMessage(message)
            }
        }
    }

    suspend fun connect(relays: List<String>) {
        relayClient.connect(relays)
    }

    suspend fun disconnect() {
        relayClient.disconnect()
    }

    fun requestRelayReconnect() {
        (relayClient as? OkHttpNostrRelayClient)?.requestReconnect()
    }

    suspend fun subscribeChannel(channel: String, sinceEpochSec: Long, limit: Int = RircNostrDefaults.MAX_TIMELINE_LIMIT) {
        val safeLimit = limit.coerceIn(1, RircNostrDefaults.MAX_TIMELINE_LIMIT)
        // Hanya subscribe event channel (#t) agar tidak dibanjiri firehose kind 0 global dari relay.
        val filters = listOf(
            NostrFilter(
                kinds = listOf(NostrKinds.TEXT_NOTE, NostrKinds.DELETE, NostrKinds.REACTION),
                tTags = listOf(channel),
                since = sinceEpochSec,
                limit = safeLimit,
            ),
        )
        relayClient.subscribe("channel-$channel", filters)
    }

    suspend fun requestProfileMetadata(pubkeyHex: String, sinceEpochSec: Long? = null) {
        val pk = pubkeyHex.trim().lowercase()
        if (pk.isBlank()) return
        val shouldRequest = mutex.withLock { requestedMetadataPubkeys.add(pk) }
        if (!shouldRequest) return
        val filter = NostrFilter(
            kinds = listOf(NostrKinds.METADATA),
            authors = listOf(pk),
            since = sinceEpochSec,
            limit = RircNostrDefaults.MAX_TIMELINE_LIMIT,
        )
        relayClient.subscribe("whois-${pk.take(12)}", listOf(filter))
    }

    /**
     * Meminta ulang metadata kind 0 untuk pubkey yang nama aslinya belum diketahui
     * (misalnya saat relay baru terhubung setelah aplikasi dibuka).
     */
    suspend fun retryUnresolvedMetadata() {
        val missing = mutex.withLock {
            val authors = mutableSetOf<String>()
            messagesById.values.forEach { authors.add(it.pubkey.lowercase()) }
            _users.value.forEach { authors.add(it.pubKey.lowercase()) }
            val unresolved = authors.filter { pk ->
                pk.length == 64 &&
                    !isOwnPubKey(pk) &&
                    RircAuthStore.isPlaceholderDisplayName(displayNameByPubKey[pk].orEmpty())
            }
            unresolved.forEach {
                requestedMetadataPubkeys.remove(it)
                metadataRequestedPubKeys.remove(it)
            }
            unresolved.take(50)
        }
        missing.forEach { pk ->
            runCatching { requestProfileMetadata(pk, sinceEpochSec = null) }
        }
    }

    suspend fun subscribeDirectMessages(pubkeyHex: String, sinceEpochSec: Long) {
        val pk = pubkeyHex.trim().lowercase()
        if (pk.isBlank()) return
        val filters = listOf(
            NostrFilter(kinds = listOf(NostrKinds.DM_ENCRYPTED), authors = listOf(pk), since = sinceEpochSec, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT),
            NostrFilter(kinds = listOf(NostrKinds.DM_ENCRYPTED), pTags = listOf(pk), since = sinceEpochSec, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT),
        )
        relayClient.subscribe("dm-$pk".take(20), filters)
    }

    suspend fun closeChannelSubscription(channel: String) {
        relayClient.closeSubscription("channel-$channel")
    }

    suspend fun setActiveUid(uid: String?) {
        val normalized = uid?.trim()?.takeIf { it.isNotEmpty() }
        val current = _activeUid.value
        if (current == normalized) return
        flushPersistence()
        clearLocalStateForUid(current)
        _activeUid.value = normalized
        // Pastikan folder media per-UID terisolasi (atau fallback aman) dan pulihkan state lokal.
        if (normalized != null) {
            withContext(ioDispatcher) {
                resolveMediaDir(normalized).mkdirs()
            }
            restoreLocalStateForUid(normalized)
        }
    }

    suspend fun flushPersistence() {
        val uid = _activeUid.value ?: return
        val store = localStore ?: return
        persistJob?.cancel()
        persistJob = null
        val snapshot = mutex.withLock { buildSnapshotLocked() }
        withContext(ioDispatcher) {
            store.save(uid, snapshot)
        }
    }

    private fun schedulePersistLocked() {
        val uid = _activeUid.value ?: return
        val store = localStore ?: return
        persistJob?.cancel()
        persistJob = scope.launch(ioDispatcher) {
            delay(300L)
            val snapshot = mutex.withLock {
                if (_activeUid.value != uid) return@withLock null
                buildSnapshotLocked()
            } ?: return@launch
            store.save(uid, snapshot)
        }
    }

    private fun buildSnapshotLocked(): PersistedChatSnapshot {
        val events = messagesById.values
            .sortedBy { it.createdAt }
            .takeLast(500)
        val optimistic = optimisticByLocalId.entries.map { (localId, msg) ->
            val ch = optimisticChannelByLocalId[localId]
                ?: optimisticChannelByLocalId[msg.canonicalKey]
                ?: RircNostrDefaults.DEFAULT_CHANNEL
            msg.toPersisted(localId = localId, channel = ch)
        }.takeLast(200)
        val dms = dmRowsByPeer.mapValues { (_, rows) ->
            rows.sortedBy { it.createdAtEpochSec }.takeLast(300).map { it.toPersisted() }
        }
        val status = statusRows.sortedBy { it.createdAtEpochSec }.takeLast(100).map { it.toPersisted() }
        val names = displayNameByPubKey.entries
            .filterNot { RircAuthStore.isPlaceholderDisplayName(it.value) }
            .associate { it.key to it.value }
        val users = _users.value
            .filterNot { it.pubKey.isBlank() }
            .map { user ->
                val cleanNick = if (RircAuthStore.isPlaceholderDisplayName(user.nick)) {
                    names[user.pubKey.lowercase()] ?: user.nick
                } else {
                    user.nick
                }
                user.copy(nick = cleanNick).toPersisted()
            }
            .take(500)
        return PersistedChatSnapshot(
            version = 1,
            events = events,
            optimisticMessages = optimistic,
            directMessages = dms,
            statusRows = status,
            users = users,
            displayNames = names,
            metadataCreatedAt = metadataCreatedAtByPubKey.toMap(),
            reactions = reactionCounts.mapValues { (_, counts) -> counts.toMap() },
            deletedIds = deletedIds.toList().takeLast(1000),
            hiddenIds = hiddenByMe.toList().takeLast(1000),
            blockedPubkeys = blockedPubkeys.toList().take(1000),
        )
    }

    private suspend fun restoreLocalStateForUid(uid: String) {
        val store = localStore ?: return
        val snapshot = withContext(ioDispatcher) { store.load(uid) } ?: return
        mutex.withLock {
            if (_activeUid.value != uid) return@withLock
            snapshot.displayNames.forEach { (pk, nick) ->
                val cleanPk = pk.trim().lowercase()
                val cleanNick = nick.trim()
                if (cleanPk.isNotBlank() && !RircAuthStore.isPlaceholderDisplayName(cleanNick)) {
                    displayNameByPubKey[cleanPk] = cleanNick
                }
            }
            snapshot.metadataCreatedAt.forEach { (pk, ts) ->
                val cleanPk = pk.trim().lowercase()
                if (cleanPk.isNotBlank()) metadataCreatedAtByPubKey[cleanPk] = ts
            }
            val pk = ownPubKey?.trim()?.lowercase()
            val nick = ownNick?.trim()
            if (!pk.isNullOrBlank() && !nick.isNullOrBlank() && !RircAuthStore.isPlaceholderDisplayName(nick)) {
                displayNameByPubKey[pk] = nick
            }
            deletedIds.addAll(snapshot.deletedIds)
            hiddenByMe.addAll(snapshot.hiddenIds)
            blockedPubkeys.addAll(snapshot.blockedPubkeys)
            reactionCounts.clear()
            snapshot.reactions.forEach { (eventId, counts) ->
                reactionCounts[eventId] = counts.toMutableMap()
            }
            snapshot.events.sortedBy { it.createdAt }.forEach { ev ->
                if (!deletedIds.contains(ev.id)) {
                    messagesById[ev.id] = ev
                    seenEventIds.add(ev.id)
                    val evPk = ev.pubkey.lowercase()
                    lastSeenByPubKey[evPk] = maxOf(lastSeenByPubKey[evPk] ?: 0L, ev.createdAt)
                }
            }
            snapshot.optimisticMessages.forEach { persisted ->
                val msg = persisted.toDomain()
                if (msg.eventId == null || !messagesById.containsKey(msg.eventId)) {
                    optimisticByLocalId[persisted.localId] = msg
                    optimisticChannelByLocalId[persisted.localId] = persisted.channel.lowercase()
                }
            }
            dmRowsByPeer.clear()
            snapshot.directMessages.forEach { (roomKey, rows) ->
                dmRowsByPeer[roomKey] = rows.map { it.toDomain() }.sortedBy { it.createdAtEpochSec }.toMutableList()
            }
            if (snapshot.statusRows.isNotEmpty()) {
                statusRows.clear()
                statusRows.addAll(snapshot.statusRows.map { it.toDomain() }.sortedBy { it.createdAtEpochSec })
            }
            val restoredUsers = snapshot.users.map { persisted ->
                val u = persisted.toDomain()
                val resolvedNick = displayNameByPubKey[u.pubKey.lowercase()] ?: u.nick
                val seen = maxOf(u.lastSeenEpochSec, lastSeenByPubKey[u.pubKey.lowercase()] ?: 0L)
                lastSeenByPubKey[u.pubKey.lowercase()] = seen
                u.copy(nick = resolvedNick, lastSeenEpochSec = seen)
            }
            _users.value = restoredUsers
                .distinctBy { it.pubKey.lowercase() }
                .sortedBy { it.nick.lowercase() }
            publishMessagesLocked()
        }
    }

    suspend fun clearLocalStateForUid(uid: String?) {
        persistJob?.cancel()
        persistJob = null
        mutex.withLock {
            messagesById.clear()
            optimisticByLocalId.clear()
            optimisticChannelByLocalId.clear()
            acceptedPublishIds.clear()
            deletedIds.clear()
            tombstonesByTargetId.clear()
            hiddenByMe.clear()
            blockedPubkeys.clear()
            reactionCounts.clear()
            seenReactionIds.clear()
            seenEventIds.clear()
            requestedMetadataPubkeys.clear()
            recentAuthorEvents.clear()
            displayNameByPubKey.clear()
            metadataCreatedAtByPubKey.clear()
            lastSeenByPubKey.clear()
            metadataRequestedPubKeys.clear()
            statusRows.clear()
            channelRowsByChannel.clear()
            dmRowsByPeer.clear()
            _conversationRows.value = emptyMap()
            _channelMessages.value = emptyList()
            _users.value = emptyList()
            // Seed Status minimal agar tidak kosong total saat init/reload UID.
            val now = System.currentTimeMillis() / 1000
            statusRows.add(
                com.sixcy.randooomirc.ui.model.RircChatRow.System(
                    canonicalKey = "status-init-${now}-${System.nanoTime()}",
                    createdAtEpochSec = now,
                    timeLabel = formatTime(now),
                    content = "Siap. Pilih room untuk mulai ngobrol.",
                )
            )
            publishConversationRowsLocked()
        }
        // Batalkan subscription/relay agar state antar akun tidak tercampur.
        relayClient.disconnect()
    }

    fun resolveMediaDir(uid: String): File {
        val safeUid = uid.ifBlank { "anon" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(baseMediaDir, safeUid)
    }

    suspend fun publishLocalOptimistic(
        localId: String = "local:${UUID.randomUUID()}",
        authorNick: String,
        content: String,
        kind: ChatMessageKind = ChatMessageKind.MESSAGE,
        createdAtEpochSec: Long = System.currentTimeMillis() / 1000,
        replyTo: ReplyPreview? = null,
        channel: String = RircNostrDefaults.DEFAULT_CHANNEL,
    ): ChatMessage {
        val msg = ChatMessage(
            canonicalKey = localId,
            eventId = null,
            createdAtEpochSec = createdAtEpochSec,
            timeLabel = formatTime(createdAtEpochSec),
            senderNick = authorNick,
            content = content,
            kind = kind,
            isMine = true,
            replyTo = replyTo,
            senderPubKey = ownPubKey,
            deliveryStatus = MessageDeliveryStatus.PENDING,
        )
        mutex.withLock {
            optimisticByLocalId[localId] = msg
            optimisticChannelByLocalId[localId] = channel.lowercase()
            publishMessagesLocked()
            schedulePersistLocked()
        }
        return msg
    }

    suspend fun markOptimisticSent(localId: String, acceptedEventId: String) {
        mutex.withLock {
            val optimistic = optimisticByLocalId.remove(localId) ?: return
            val ch = optimisticChannelByLocalId.remove(localId)
            // Jika event asli sudah datang dari relay, optimistic di-drop (dedupe by event.id).
            if (messagesById.containsKey(acceptedEventId)) {
                publishMessagesLocked()
                schedulePersistLocked()
                return
            }
            // Simpan dengan key eventId agar bisa direkonsiliasi saat echo EVENT tiba.
            optimisticByLocalId[acceptedEventId] = optimistic.copy(
                canonicalKey = acceptedEventId,
                eventId = acceptedEventId,
                deliveryStatus = if (acceptedPublishIds.contains(acceptedEventId)) MessageDeliveryStatus.SENT else optimistic.deliveryStatus ?: MessageDeliveryStatus.PENDING,
            )
            if (ch != null) optimisticChannelByLocalId[acceptedEventId] = ch
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun markOptimisticFailed(localId: String) {
        mutex.withLock {
            val existing = optimisticByLocalId[localId] ?: return
            optimisticByLocalId[localId] = existing.copy(deliveryStatus = MessageDeliveryStatus.FAILED)
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun hideMessageForMe(eventId: String) {
        mutex.withLock {
            hiddenByMe.add(eventId)
            val removedLocal = optimisticByLocalId.remove(eventId)
            if (removedLocal != null) {
                optimisticChannelByLocalId.remove(eventId)
                optimisticChannelByLocalId.remove(removedLocal.canonicalKey)
            }
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun deleteLocalMessage(eventIdOrKey: String) {
        mutex.withLock {
            messagesById.remove(eventIdOrKey)
            deletedIds.add(eventIdOrKey)
            val toRemove = optimisticByLocalId.entries
                .filter { it.key == eventIdOrKey || it.value.canonicalKey == eventIdOrKey || it.value.eventId == eventIdOrKey }
                .map { it.key }
            toRemove.forEach { key ->
                optimisticByLocalId.remove(key)
                optimisticChannelByLocalId.remove(key)
            }
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun addLocalReaction(targetEventId: String, emoji: String) {
        val clean = emoji.trim().ifBlank { return }
        mutex.withLock {
            val perEvent = reactionCounts.getOrPut(targetEventId) { mutableMapOf() }
            perEvent[clean] = (perEvent[clean] ?: 0) + 1
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun clearRoomHistory(roomId: String) {
        mutex.withLock {
            when {
                roomId == "status" -> statusRows.clear()
                roomId.startsWith("channel:") -> {
                    val ch = roomId.removePrefix("channel:").lowercase()
                    channelRowsByChannel.remove(ch)
                    // Sembunyikan event channel yang sudah ada agar tidak muncul lagi setelah rebuild.
                    val toHide = messagesById.values.filter { ev ->
                        ev.tags.any { it.size >= 2 && it[0] == NostrTags.TOPIC && it[1].equals(ch, ignoreCase = true) }
                    }.map { it.id }
                    hiddenByMe.addAll(toHide)
                }
                roomId.startsWith("dm:") -> dmRowsByPeer.remove(roomId)
            }
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun clearSpamForRoom(roomId: String) {
        mutex.withLock {
            val rows = _conversationRows.value[roomId].orEmpty()
            rows.forEach { row ->
                val msg = row as? com.sixcy.randooomirc.ui.model.RircChatRow.Message ?: return@forEach
                val eventId = msg.eventId ?: return@forEach
                val content = msg.content
                val isSpam = RircSpamFilter.looksLikeSpamContent(content)
                if (isSpam) hiddenByMe.add(eventId)
            }
            // Hapus juga jejak optimistic lokal yang tampak sebagai spam.
            val toDrop = optimisticByLocalId.filterValues { RircSpamFilter.looksLikeSpamContent(it.content) }.keys
            toDrop.forEach {
                optimisticByLocalId.remove(it)
                optimisticChannelByLocalId.remove(it)
            }
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun blockUser(pubkey: String) {
        mutex.withLock {
            blockedPubkeys.add(pubkey)
            val updated = _users.value.map {
                if (it.pubKey.equals(pubkey, ignoreCase = true)) it.copy(isBlockedByMe = true) else it
            }
            _users.value = updated
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    suspend fun unblockUser(pubkey: String) {
        mutex.withLock {
            blockedPubkeys.remove(pubkey)
            val updated = _users.value.map {
                if (it.pubKey.equals(pubkey, ignoreCase = true)) it.copy(isBlockedByMe = false) else it
            }
            _users.value = updated
            publishMessagesLocked()
            schedulePersistLocked()
        }
    }

    fun blockedPubkeysSnapshot(): Set<String> = blockedPubkeys.toSet()

    suspend fun publish(event: NostrEvent) {
        relayClient.publish(event)
    }

    fun getReactionCount(targetEventId: String, emoji: String): Int =
        reactionCounts[targetEventId]?.get(emoji) ?: 0

    /**
     * Publish event yang sudah ditandatangani; optimistic message direkonsiliasi saat OK/echo.
     */
    suspend fun publishSignedEvent(localId: String, event: NostrEvent) {
        markOptimisticSent(localId, event.id)
        relayClient.publish(event)
    }

    private suspend fun handleRelayMessage(message: RelayMessage) {
        when (message) {
            is RelayMessage.Event -> onIncomingEvent(message.event)
            is RelayMessage.Ok -> onOk(message)
            is RelayMessage.Notice,
            is RelayMessage.Eose,
            is RelayMessage.Closed,
            is RelayMessage.Unknown -> Unit // Tidak memblokir; NOTICE bisa dipetakan ke status UI oleh layer atas.
        }
    }

    private suspend fun onOk(ok: RelayMessage.Ok) {
        mutex.withLock {
            if (ok.accepted) {
                acceptedPublishIds.add(ok.eventId)
                while (acceptedPublishIds.size > 5000) {
                    val first = acceptedPublishIds.firstOrNull() ?: break
                    acceptedPublishIds.remove(first)
                }
                val optKey = optimisticByLocalId.keys.firstOrNull { it == ok.eventId || optimisticByLocalId[it]?.eventId == ok.eventId }
                if (optKey != null) {
                    val existing = optimisticByLocalId[optKey]
                    if (existing != null) {
                        optimisticByLocalId[optKey] = existing.copy(deliveryStatus = MessageDeliveryStatus.SENT)
                    }
                    publishMessagesLocked()
                    schedulePersistLocked()
                }
                // Optimistic tetap ditampilkan sampai event echo/rekonsiliasi datang.
                return@withLock
            }

            // Jangan hapus optimistic hanya karena satu relay menolak; publish dikirim ke banyak relay.
            // Jika sudah diterima relay lain, abaikan penolakan ini.
            if (acceptedPublishIds.contains(ok.eventId)) return@withLock

            // Jika belum ada penerimaan sama sekali, tetap biarkan pesan tampil (jangan "hilang sendiri").
            // Reconcile akan terjadi saat echo event masuk; kalau semua relay menolak, pesan tetap ada sebagai lokal.
            val key = optimisticByLocalId.keys.firstOrNull { it == ok.eventId || optimisticByLocalId[it]?.eventId == ok.eventId }
            if (key != null) {
                publishMessagesLocked()
            }
        }
    }

    internal suspend fun onIncomingEvent(event: NostrEvent) {
        // Dedupe cepat sebelum verifikasi kripto Schnorr agar echo dari banyak relay tidak memboroskan CPU.
        val isDuplicate = mutex.withLock {
            seenEventIds.contains(event.id) || messagesById.containsKey(event.id) || deletedIds.contains(event.id)
        }
        if (isDuplicate) return

        // Verifikasi protokol dulu: ID + signature Schnorr. Invalid dibuang.
        if (!validator.isValid(event)) return

        mutex.withLock {
            if (!seenEventIds.add(event.id)) return
            while (seenEventIds.size > 5000) {
                val first = seenEventIds.firstOrNull() ?: break
                seenEventIds.remove(first)
            }
            if (messagesById.containsKey(event.id) || deletedIds.contains(event.id)) return
            val tombstone = tombstonesByTargetId[event.id]
            if (tombstone != null && tombstone.authorPubKey == event.pubkey) {
                deletedIds.add(event.id)
                return
            }

            when (event.kind) {
                NostrKinds.TEXT_NOTE -> handleTextNoteLocked(event)
                NostrKinds.DM_ENCRYPTED -> handleDirectMessageLocked(event)
                NostrKinds.DELETE -> handleDeleteLocked(event)
                NostrKinds.REACTION -> handleReactionLocked(event)
                NostrKinds.METADATA -> handleMetadataLocked(event)
                else -> Unit
            }
        }
    }

    private fun handleDirectMessageLocked(event: NostrEvent) {
        val myPub = _activeUid.value?.lowercase().orEmpty()
        val peer = if (event.pubkey.equals(myPub, ignoreCase = true)) {
            event.tags.firstOrNull { it.size >= 2 && it[0] == NostrTags.PUBKEY }?.get(1)?.lowercase()
        } else {
            event.pubkey.lowercase()
        } ?: return
        val content = runCatching { dmDecryptor?.invoke(event) }.getOrNull() ?: return
        val isMine = event.pubkey.equals(myPub, ignoreCase = true)
        val label = displayNameFor(peer)
        val key = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(peer, label).id
        val nick = if (isMine) displayNameFor(myPub) else displayNameFor(event.pubkey)
        val isAction = content.startsWith("/me ")
        val row = com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = event.id,
            eventId = event.id,
            createdAtEpochSec = event.createdAt,
            timeLabel = formatTime(event.createdAt),
            senderNick = nick,
            content = if (isAction) content.removePrefix("/me ").trim() else content,
            isMine = isMine,
            isAction = isAction,
            replyTo = null,
            senderPubKey = event.pubkey,
        )
        val list = dmRowsByPeer.getOrPut(key) { mutableListOf() }
        if (list.none { it.canonicalKey == row.canonicalKey }) {
            list.add(row)
            publishConversationRowsLocked()
        }
    }

    private fun handleTextNoteLocked(event: NostrEvent) {
        // Jika sudah ditombstone oleh author yang sama, jangan tampilkan.
        val tombstone = tombstonesByTargetId[event.id]
        if (tombstone != null && tombstone.authorPubKey == event.pubkey) {
            deletedIds.add(event.id)
            return
        }

        // Anti-spam client-side: blokir hashtag/URL massal/burst sebelum masuk bucket room.
        // Status tidak pernah menerima event kind 1 publik.
        val recent = recentAuthorEvents.getOrPut(event.pubkey) { mutableListOf() }
        val spam = RircSpamFilter.isSpam(
            content = event.content,
            createdAtEpochSec = event.createdAt,
            authorPubKey = event.pubkey,
            recentAuthorEvents = recent,
        )
        if (spam.blocked) {
            // Tandai sebagai hidden lokal agar tidak bocor ke bucket room mana pun.
            hiddenByMe.add(event.id)
            return
        }

        maybeRequestMetadataLocked(event.pubkey)
        messagesById[event.id] = event
        val seenAt = maxOf(event.createdAt, System.currentTimeMillis() / 1000)
        val pkLower = event.pubkey.lowercase()
        lastSeenByPubKey[pkLower] = maxOf(lastSeenByPubKey[pkLower] ?: 0L, seenAt)
        val existing = _users.value.firstOrNull { it.pubKey.equals(event.pubkey, ignoreCase = true) }
        val nick = displayNameFor(event.pubkey)
        val updatedUser = (existing ?: ChatUser(pubKey = event.pubkey, nick = nick, role = UserRole.REGULAR)).copy(
            nick = nick,
            lastSeenEpochSec = lastSeenByPubKey[pkLower] ?: seenAt,
        )
        _users.value = (_users.value.filterNot { it.pubKey.equals(event.pubkey, ignoreCase = true) } + updatedUser)
            .sortedBy { it.nick.lowercase() }
        // Rekonsiliasi optimistic: hapus local placeholder saat echo/event asli tiba.
        val optimisticMatch = optimisticByLocalId.entries.firstOrNull { (key, msg) ->
            msg.isMine && (key == event.id || msg.eventId == event.id || (msg.eventId == null && msg.content == event.content))
        }
        if (optimisticMatch != null) {
            optimisticByLocalId.remove(optimisticMatch.key)
            optimisticChannelByLocalId.remove(optimisticMatch.key)
            optimisticChannelByLocalId.remove(optimisticMatch.value.canonicalKey)
        }
        publishMessagesLocked()
        schedulePersistLocked()
    }

    private fun handleDeleteLocked(event: NostrEvent) {
        pruneTombstonesLocked()
        val targetIds = event.tags.filter { it.size >= 2 && it[0] == NostrTags.EVENT }.map { it[1] }
        targetIds.forEach { targetId ->
            val original = messagesById[targetId]
            if (original == null) {
                // Tombstone sementara bila kind 5 datang lebih dulu.
                tombstonesByTargetId[targetId] = Tombstone(authorPubKey = event.pubkey, storedAtSec = System.currentTimeMillis() / 1000)
                pruneTombstonesLocked()
                // Jika target masih optimistic dan sudah punya eventId yang sama, hapus optimistic lokal.
                val optimisticKey = optimisticByLocalId.entries.firstOrNull { it.key == targetId || it.value.eventId == targetId }?.key
                if (optimisticKey != null) {
                    optimisticByLocalId.remove(optimisticKey)
                }
                return@forEach
            }
            // Validasi author == originalAuthor.
            if (original.pubkey == event.pubkey) {
                messagesById.remove(targetId)
                deletedIds.add(targetId)
                tombstonesByTargetId.remove(targetId)
                val optimisticKey = optimisticByLocalId.entries.firstOrNull { it.key == targetId || it.value.eventId == targetId }?.key
                if (optimisticKey != null) optimisticByLocalId.remove(optimisticKey)
            }
        }
        publishMessagesLocked()
        schedulePersistLocked()
    }

    private fun pruneTombstonesLocked(nowSec: Long = System.currentTimeMillis() / 1000) {
        val ttlSec = 24L * 60L * 60L
        val maxItems = 2000
        val it = tombstonesByTargetId.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (nowSec - entry.value.storedAtSec > ttlSec) it.remove()
        }
        while (tombstonesByTargetId.size > maxItems) {
            val firstKey = tombstonesByTargetId.entries.firstOrNull()?.key ?: break
            tombstonesByTargetId.remove(firstKey)
        }
    }

    private fun handleReactionLocked(event: NostrEvent) {
        if (!seenReactionIds.add(event.id)) return // dedupe reaction event
        while (seenReactionIds.size > 5000) {
            val first = seenReactionIds.firstOrNull() ?: break
            seenReactionIds.remove(first)
        }
        val targetEventId = event.tags.firstOrNull { it.size >= 2 && it[0] == NostrTags.EVENT }?.get(1) ?: return
        val targetPubkey = event.tags.firstOrNull { it.size >= 2 && it[0] == NostrTags.PUBKEY }?.get(1)
        val original = messagesById[targetEventId]
        if (targetPubkey != null && original != null && original.pubkey != targetPubkey) {
            return // target p-tag tidak cocok dengan author asli.
        }
        val emoji = event.content.ifBlank { "+" }
        val perEvent = reactionCounts.getOrPut(targetEventId) { mutableMapOf() }
        perEvent[emoji] = (perEvent[emoji] ?: 0) + 1
        publishMessagesLocked()
        schedulePersistLocked()
    }

    private fun maybeRequestMetadataLocked(pubkeyHex: String) {
        val key = pubkeyHex.lowercase()
        if (isOwnPubKey(key) && !ownNick.isNullOrBlank()) return
        val known = displayNameByPubKey[key]
        if (known != null && !RircAuthStore.isPlaceholderDisplayName(known)) return
        if (!metadataRequestedPubKeys.add(key)) return
        if (metadataRequestedPubKeys.size > 500) {
            val first = metadataRequestedPubKeys.firstOrNull()
            if (first != null) metadataRequestedPubKeys.remove(first)
        }
        scope.launch {
            runCatching { requestProfileMetadata(key, sinceEpochSec = null) }
        }
    }

    private fun handleMetadataLocked(event: NostrEvent) {
        val pkLower = event.pubkey.lowercase()
        val prevCreatedAt = metadataCreatedAtByPubKey[pkLower] ?: Long.MIN_VALUE
        if (event.createdAt < prevCreatedAt) return
        metadataCreatedAtByPubKey[pkLower] = event.createdAt

        val parsed = parseProfileMetadata(event.content)
        val parsedNick = parsed.nick?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }
        if (parsedNick != null) {
            displayNameByPubKey[pkLower] = parsedNick
        }
        val effectiveNick = parsedNick
            ?: displayNameByPubKey[pkLower]?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }
            ?: displayNameFor(event.pubkey)
        val seenAt = maxOf(event.createdAt, System.currentTimeMillis() / 1000)
        lastSeenByPubKey[pkLower] = maxOf(lastSeenByPubKey[pkLower] ?: 0L, seenAt)
        val existingUser = _users.value.firstOrNull { it.pubKey.equals(event.pubkey, ignoreCase = true) }
        val updated = (existingUser ?: ChatUser(pubKey = event.pubkey, nick = effectiveNick, role = UserRole.REGULAR)).copy(
            nick = effectiveNick,
            location = parsed.location?.takeIf { it.isNotBlank() } ?: existingUser?.location.orEmpty(),
            avatarPath = existingUser?.avatarPath ?: parsed.avatarUrl,
            lastSeenEpochSec = lastSeenByPubKey[pkLower] ?: seenAt,
        )
        _users.value = (_users.value.filterNot { it.pubKey.equals(event.pubkey, ignoreCase = true) } + updated)
            .sortedBy { it.nick.lowercase() }
        // Refresh row agar nama tampil tanpa menunggu event chat baru.
        publishMessagesLocked()
        schedulePersistLocked()
    }

    private fun publishMessagesLocked() {
        val visibleEvents = messagesById.values
            .asSequence()
            .filter { it.kind == NostrKinds.TEXT_NOTE }
            .filter { !deletedIds.contains(it.id) }
            .filter { !hiddenByMe.contains(it.id) } // client-side filter (bukan validasi protokol)
            .filter { !blockedPubkeys.contains(it.pubkey) } // client-side blocklist
            .sortedBy { it.createdAt }
            .toList()

        val visible = visibleEvents.map { it.toChatMessage() }

        val optimistic = optimisticByLocalId.values
            .filter { msg -> visible.none { it.eventId != null && it.eventId == msg.eventId } }
            .sortedBy { it.createdAtEpochSec }

        _channelMessages.value = (visible + optimistic).sortedBy { it.createdAtEpochSec }

        // Per-channel rows (kind 1 dengan tag #t)
        val grouped = linkedMapOf<String, MutableList<com.sixcy.randooomirc.ui.model.RircChatRow>>()
        visibleEvents.forEach { event ->
            val channels = event.tags.filter { it.size >= 2 && it[0] == NostrTags.TOPIC }.map { it[1].lowercase() }
            val targetChannels = if (channels.isEmpty()) listOf(RircNostrDefaults.DEFAULT_CHANNEL) else channels
            val row = event.toChatRow()
            targetChannels.forEach { ch ->
                val list = grouped.getOrPut(ch) { mutableListOf() }
                list.add(row)
            }
        }
        // Merge optimistic ke channel target (bukan hardcode default).
        optimisticByLocalId.forEach { (key, msg) ->
            val row = msg.toChatRow()
            val ch = (optimisticChannelByLocalId[key] ?: optimisticChannelByLocalId[msg.canonicalKey] ?: RircNostrDefaults.DEFAULT_CHANNEL).lowercase()
            val list = grouped.getOrPut(ch) { mutableListOf() }
            if (list.none { it.canonicalKey == row.canonicalKey }) list.add(row)
        }
        channelRowsByChannel.clear()
        grouped.forEach { (k, v) -> channelRowsByChannel[k] = v.sortedBy { it.createdAtEpochSec }.toMutableList() }

        publishConversationRowsLocked()
    }

    private fun publishConversationRowsLocked() {
        val map = linkedMapOf<String, List<com.sixcy.randooomirc.ui.model.RircChatRow>>()
        map[com.sixcy.randooomirc.ui.model.RircTabKey.Status.id] = statusRows.sortedBy { it.createdAtEpochSec }
        channelRowsByChannel.forEach { (channel, rows) ->
            map[com.sixcy.randooomirc.ui.model.RircTabKey.Channel(channel).id] = rows.sortedBy { it.createdAtEpochSec }
        }
        dmRowsByPeer.forEach { (key, rows) ->
            // key sudah berupa tab id kanonik (dm:pk:... atau dm:nick:...)
            map[key] = rows.sortedBy { it.createdAtEpochSec }
        }
        _conversationRows.value = map
    }

    private fun NostrEvent.toChatMessage(): ChatMessage {
        val reply = extractReplyPreview(this)
        val isAction = content.startsWith("/me ")
        val isMineEvent = isOwnPubKey(pubkey)
        return ChatMessage(
            canonicalKey = id, // dedupe key = event id
            eventId = id,
            createdAtEpochSec = createdAt,
            timeLabel = formatTime(createdAt),
            senderNick = displayNameFor(pubkey),
            content = if (isAction) content.removePrefix("/me ").trim() else content,
            kind = if (isAction) ChatMessageKind.ACTION else ChatMessageKind.MESSAGE,
            isMine = isMineEvent,
            replyTo = reply,
            senderPubKey = pubkey,
            deliveryStatus = if (isMineEvent) MessageDeliveryStatus.SENT else null,
            reactions = reactionCounts[id]?.toMap().orEmpty(),
        )
    }

    private fun NostrEvent.toChatRow(): com.sixcy.randooomirc.ui.model.RircChatRow {
        val reply = extractReplyPreview(this)
        val isAction = content.startsWith("/me ")
        val isMineEvent = isOwnPubKey(pubkey)
        return com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = id,
            eventId = id,
            createdAtEpochSec = createdAt,
            timeLabel = formatTime(createdAt),
            senderNick = displayNameFor(pubkey),
            content = if (isAction) content.removePrefix("/me ").trim() else content,
            isMine = isMineEvent,
            isAction = isAction,
            replyTo = reply,
            senderPubKey = pubkey,
            deliveryStatus = if (isMineEvent) MessageDeliveryStatus.SENT else null,
            reactions = reactionCounts[id]?.toMap().orEmpty(),
        )
    }

    private fun ChatMessage.toChatRow(): com.sixcy.randooomirc.ui.model.RircChatRow {
        return when (kind) {
            ChatMessageKind.SYSTEM -> com.sixcy.randooomirc.ui.model.RircChatRow.System(
                canonicalKey = canonicalKey,
                createdAtEpochSec = createdAtEpochSec,
                timeLabel = timeLabel,
                content = content,
            )
            ChatMessageKind.MESSAGE, ChatMessageKind.ACTION -> com.sixcy.randooomirc.ui.model.RircChatRow.Message(
                canonicalKey = canonicalKey,
                eventId = eventId,
                createdAtEpochSec = createdAtEpochSec,
                timeLabel = timeLabel,
                senderNick = senderNick,
                content = content,
                isMine = isMine,
                isAction = kind == ChatMessageKind.ACTION,
                replyTo = replyTo,
                senderPubKey = senderPubKey,
                deliveryStatus = deliveryStatus,
                reactions = if (eventId != null) reactionCounts[eventId]?.toMap().orEmpty() else reactions,
            )
        }
    }

    private fun extractReplyPreview(event: NostrEvent): ReplyPreview? {
        // NIP-10: prioritaskan marker reply/root.
        val eTags = event.tags.filter { it.size >= 2 && it[0] == NostrTags.EVENT }
        val markedReply = eTags.firstOrNull { it.getOrNull(3) == "reply" }?.get(1)
        val fallback = if (markedReply == null) eTags.lastOrNull()?.get(1) else null
        val targetId = markedReply ?: fallback ?: return null
        val original = messagesById[targetId] ?: return null
        return ReplyPreview(
            authorNick = displayNameFor(original.pubkey),
            message = original.content.take(80),
            targetEventId = targetId,
            targetPubKey = original.pubkey,
        )
    }

    private fun parseProfileMetadata(content: String): ParsedProfileMetadata {
        val obj = runCatching { metadataJson.parseToJsonElement(content) as? JsonObject }.getOrNull()
            ?: return ParsedProfileMetadata(nick = parseNickFromMetadata(content))
        val displayName = obj["display_name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val displayNameCamel = obj["displayName"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val username = obj["username"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val nip05Local = obj["nip05"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.substringBefore('@')
            ?.takeIf { it.isNotBlank() && it != "_" }
        val nick = displayName ?: displayNameCamel ?: name ?: username ?: nip05Local
        val about = obj["about"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val picture = obj["picture"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        return ParsedProfileMetadata(
            nick = nick,
            location = about,
            avatarUrl = picture,
        )
    }

    private fun parseNickFromMetadata(content: String): String? {
        val displayRegex = """"display_?[Nn]ame"\s*:\s*"([^"]+)"""".toRegex()
        displayRegex.find(content)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val nameRegex = """"name"\s*:\s*"([^"]+)"""".toRegex()
        return nameRegex.find(content)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun isOwnPubKey(pubkey: String): Boolean {
        val mine = ownPubKey?.trim()
        return !mine.isNullOrBlank() && pubkey.equals(mine, ignoreCase = true)
    }

    private fun shortPubkey(pubkey: String): String {
        val clean = pubkey.trim()
        if (clean.isBlank()) return "anon"
        if (clean.length <= 12) return clean
        return clean.take(6) + "..." + clean.takeLast(4)
    }

    fun setOwnIdentity(pubkey: String?, nick: String?) {
        val cleanPk = pubkey?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val cleanNick = nick?.trim()?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }
        ownPubKey = cleanPk
        ownNick = cleanNick
        if (cleanPk != null && cleanNick != null) {
            rememberDisplayName(cleanPk, cleanNick)
        } else if (mutex.tryLock()) {
            try {
                publishMessagesLocked()
            } finally {
                mutex.unlock()
            }
        } else {
            scope.launch {
                mutex.withLock {
                    publishMessagesLocked()
                }
            }
        }
    }

    fun rememberDisplayName(pubkey: String, nick: String) {
        val cleanPk = pubkey.trim().lowercase()
        val clean = nick.trim()
        if (cleanPk.isBlank() || RircAuthStore.isPlaceholderDisplayName(clean)) return
        val applyUpdate = {
            displayNameByPubKey[cleanPk] = clean
            val existingUsers = _users.value
            if (existingUsers.any { it.pubKey.equals(cleanPk, ignoreCase = true) }) {
                _users.value = existingUsers.map { user ->
                    if (user.pubKey.equals(cleanPk, ignoreCase = true)) user.copy(nick = clean) else user
                }.sortedBy { it.nick.lowercase() }
            }
            publishMessagesLocked()
            schedulePersistLocked()
        }
        if (mutex.tryLock()) {
            try {
                applyUpdate()
            } finally {
                mutex.unlock()
            }
        } else {
            scope.launch {
                mutex.withLock { applyUpdate() }
            }
        }
    }

    private fun displayNameFor(pubkey: String): String {
        val key = pubkey.lowercase()
        displayNameByPubKey[key]?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }?.let { return it }
        displayNameByPubKey[pubkey]?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }?.let { return it }
        _users.value.firstOrNull { it.pubKey.equals(pubkey, ignoreCase = true) }
            ?.nick
            ?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }
            ?.let { return it }
        if (isOwnPubKey(pubkey)) {
            ownNick?.takeIf { !RircAuthStore.isPlaceholderDisplayName(it) }?.let { return it }
        }
        return shortPubkey(pubkey)
    }

    private fun formatTime(epochSec: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSec * 1000))
    }
}








