package com.sixcy.randooomirc.data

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
) {
    private val mutex = Mutex()

    private val _activeUid = MutableStateFlow<String?>(null)
    val activeUid: StateFlow<String?> = _activeUid.asStateFlow()

    val relayConnectionStates: StateFlow<Map<String, RelayConnectionState>> = relayClient.connectionStates
    val relayStats: StateFlow<RelayStats> = (relayClient as? OkHttpNostrRelayClient)?.stats
        ?: MutableStateFlow(RelayStats())
    val relayLastErrors: StateFlow<Map<String, String>> = (relayClient as? OkHttpNostrRelayClient)?.lastErrors
        ?: MutableStateFlow(emptyMap())

    private val messagesById = linkedMapOf<String, NostrEvent>()
    private val optimisticByLocalId = linkedMapOf<String, ChatMessage>()
    private val optimisticChannelByLocalId = mutableMapOf<String, String>() // localId/eventId -> channel tag
    private val deletedIds = mutableSetOf<String>()
    private val tombstonesByTargetId = linkedMapOf<String, Tombstone>() // targetId -> tombstone
    private val hiddenByMe = mutableSetOf<String>() // event ids hidden client-side
    private val blockedPubkeys = mutableSetOf<String>()
    private val reactionCounts = mutableMapOf<String, MutableMap<String, Int>>() // targetId -> emoji -> count
    private val seenReactionIds = linkedSetOf<String>()
    private val seenEventIds = linkedSetOf<String>()
    private val requestedMetadataPubkeys = mutableSetOf<String>()
    private val recentAuthorEvents = mutableMapOf<String, MutableList<Pair<Long, String>>>() // pubkey -> (ts, normalized)
    private val displayNameByPubKey = mutableMapOf<String, String>() // pubkey -> nick/name
    private val metadataRequestedPubKeys = mutableSetOf<String>()

    private data class Tombstone(val authorPubKey: String, val storedAtSec: Long)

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

    suspend fun appendDirectMessage(peerNick: String, content: String, isMine: Boolean, senderNick: String) {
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
                )
            )
            publishConversationRowsLocked()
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

    suspend fun requestProfileMetadata(pubkeyHex: String, sinceEpochSec: Long = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS) {
        val pk = pubkeyHex.trim().lowercase()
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

    suspend fun closeChannelSubscription(channel: String) {
        relayClient.closeSubscription("channel-$channel")
    }

    suspend fun setActiveUid(uid: String?) {
        val normalized = uid?.trim()?.takeIf { it.isNotEmpty() }
        val current = _activeUid.value
        if (current == normalized) return
        clearLocalStateForUid(current)
        _activeUid.value = normalized
        // Pastikan folder media per-UID terisolasi (atau fallback aman).
        if (normalized != null) {
            withContext(ioDispatcher) {
                resolveMediaDir(normalized).mkdirs()
            }
        }
    }

    suspend fun clearLocalStateForUid(uid: String?) {
        mutex.withLock {
            messagesById.clear()
            optimisticByLocalId.clear()
            optimisticChannelByLocalId.clear()
            deletedIds.clear()
            tombstonesByTargetId.clear()
            hiddenByMe.clear()
            blockedPubkeys.clear()
            reactionCounts.clear()
            seenReactionIds.clear()
            seenEventIds.clear()
            requestedMetadataPubkeys.clear()
            recentAuthorEvents.clear()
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
        )
        mutex.withLock {
            optimisticByLocalId[localId] = msg
            optimisticChannelByLocalId[localId] = channel.lowercase()
            publishMessagesLocked()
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
                return
            }
            // Simpan dengan key eventId agar bisa direkonsiliasi saat echo EVENT tiba.
            optimisticByLocalId[acceptedEventId] = optimistic.copy(
                canonicalKey = acceptedEventId,
                eventId = acceptedEventId,
            )
            if (ch != null) optimisticChannelByLocalId[acceptedEventId] = ch
            publishMessagesLocked()
        }
    }

    suspend fun markOptimisticFailed(localId: String) {
        mutex.withLock {
            // Tetap tampilkan pesan lokal di room; status gagal dicatat oleh layer atas.
            if (!optimisticByLocalId.containsKey(localId)) return
            publishMessagesLocked()
        }
    }

    suspend fun hideMessageForMe(eventId: String) {
        mutex.withLock {
            hiddenByMe.add(eventId)
            publishMessagesLocked()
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
            // Hapus juga jejak optimistic lokal yang tampak sebagai spam (tanpa field channel).
            val toDrop = optimisticByLocalId.filterValues { RircSpamFilter.looksLikeSpamContent(it.content) }.keys
            toDrop.forEach { optimisticByLocalId.remove(it) }
            publishMessagesLocked()
        }
    }

    suspend fun blockUser(pubkey: String) {
        mutex.withLock {
            blockedPubkeys.add(pubkey)
            publishMessagesLocked()
        }
    }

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
        if (!ok.accepted) {
            // Jika event optimistic ditandai dengan id yang sama, hapus dari pending.
            mutex.withLock {
                val key = optimisticByLocalId.keys.firstOrNull { it == ok.eventId || optimisticByLocalId[it]?.eventId == ok.eventId }
                if (key != null) {
                    optimisticByLocalId.remove(key)
                    publishMessagesLocked()
                }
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
                NostrKinds.DELETE -> handleDeleteLocked(event)
                NostrKinds.REACTION -> handleReactionLocked(event)
                NostrKinds.METADATA -> handleMetadataLocked(event)
                else -> Unit
            }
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
        if (_users.value.none { it.pubKey == event.pubkey }) {
            val nick = displayNameFor(event.pubkey)
            _users.value = (_users.value + ChatUser(pubKey = event.pubkey, nick = nick, role = UserRole.REGULAR))
                .sortedBy { it.nick.lowercase() }
        }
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
        // Reaksi tidak menambah baris chat; UI bisa baca state terpisah nanti.
    }

    private fun maybeRequestMetadataLocked(pubkeyHex: String) {
        val key = pubkeyHex.lowercase()
        if (displayNameByPubKey.containsKey(key)) return
        if (!metadataRequestedPubKeys.add(key)) return
        if (metadataRequestedPubKeys.size > 500) {
            val first = metadataRequestedPubKeys.firstOrNull()
            if (first != null) metadataRequestedPubKeys.remove(first)
        }
        scope.launch {
            runCatching { requestProfileMetadata(key) }
        }
    }

    private fun handleMetadataLocked(event: NostrEvent) {
        // Metadata profil untuk /whois; simpan minimal sebagai user.
        val nick = parseNickFromMetadata(event.content) ?: "Pengguna-${event.pubkey.takeLast(4)}"
        displayNameByPubKey[event.pubkey.lowercase()] = nick
        val existing = _users.value.filterNot { it.pubKey.equals(event.pubkey, ignoreCase = true) }
        _users.value = (existing + ChatUser(pubKey = event.pubkey.lowercase(), nick = nick, role = UserRole.REGULAR))
            .sortedBy { it.nick.lowercase() }
        // Refresh row agar nama tampil tanpa menunggu event chat baru.
        publishMessagesLocked()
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
        return ChatMessage(
            canonicalKey = id, // dedupe key = event id
            eventId = id,
            createdAtEpochSec = createdAt,
            timeLabel = formatTime(createdAt),
            senderNick = displayNameFor(pubkey),
            content = if (isAction) content.removePrefix("/me ").trim() else content,
            kind = if (isAction) ChatMessageKind.ACTION else ChatMessageKind.MESSAGE,
            isMine = false,
            replyTo = reply,
        )
    }

    private fun NostrEvent.toChatRow(): com.sixcy.randooomirc.ui.model.RircChatRow {
        val reply = extractReplyPreview(this)
        val isAction = content.startsWith("/me ")
        return com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = id,
            eventId = id,
            createdAtEpochSec = createdAt,
            timeLabel = formatTime(createdAt),
            senderNick = displayNameFor(pubkey),
            content = if (isAction) content.removePrefix("/me ").trim() else content,
            isMine = false,
            isAction = isAction,
            replyTo = reply,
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
        )
    }

    private fun parseNickFromMetadata(content: String): String? {
        // Minimal parse tanpa dependency JSON tambahan di sini; metadata lengkap bisa diproses layer lain.
        val nameRegex = """"name"\s*:\s*"([^"]+)"""".toRegex()
        return nameRegex.find(content)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun shortPubkey(pubkey: String): String {
        if (pubkey.length <= 12) return pubkey
        return pubkey.take(6) + "..." + pubkey.takeLast(4)
    }

    fun rememberDisplayName(pubkey: String, nick: String) {
        val clean = nick.trim()
        if (pubkey.isBlank() || clean.isBlank()) return
        displayNameByPubKey[pubkey.lowercase()] = clean
    }

    private fun displayNameFor(pubkey: String): String {
        val key = pubkey.lowercase()
        return displayNameByPubKey[key]
            ?: displayNameByPubKey[pubkey]
            ?: _users.value.firstOrNull { it.pubKey.equals(pubkey, ignoreCase = true) }?.nick?.takeIf { it.isNotBlank() }
            ?: "Pengguna-${pubkey.takeLast(4).ifBlank { "anon" }}"
    }

    private fun formatTime(epochSec: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSec * 1000))
    }
}








