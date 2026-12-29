package com.sixcy.randooomirc.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sixcy.randooomirc.auth.RircAuthStore
import com.sixcy.randooomirc.auth.RircBackupCodec
import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrSigner
import com.sixcy.randooomirc.nostr.NostrTags
import com.sixcy.randooomirc.nostr.RircNostrDefaults
import com.sixcy.randooomirc.nostr.UnsignedNostrEvent
import com.sixcy.randooomirc.ui.model.AuthScreenMode
import com.sixcy.randooomirc.ui.model.AuthUiState
import com.sixcy.randooomirc.ui.model.ChatMessage
import com.sixcy.randooomirc.ui.model.ChatMessageKind
import com.sixcy.randooomirc.ui.model.ChatTab
import com.sixcy.randooomirc.ui.model.ChatTabType
import com.sixcy.randooomirc.ui.model.ChatUser
import com.sixcy.randooomirc.ui.model.ConnectionState
import com.sixcy.randooomirc.ui.model.RelayStatsUi
import com.sixcy.randooomirc.ui.model.RelayStatusUi
import com.sixcy.randooomirc.ui.model.ReplyPreview
import com.sixcy.randooomirc.ui.model.RircUiState
import com.sixcy.randooomirc.ui.model.UserRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RircViewModel(
    private val repository: ChatRepository? = null,
    private val authStore: RircAuthStore? = null,
    private val keyVault: com.sixcy.randooomirc.auth.NostrKeyVault? = null,
    private val appFilesDir: java.io.File? = null,
    private val appContext: android.content.Context? = null,
) : ViewModel() {

    private var localSigner: com.sixcy.randooomirc.nostr.LocalNostrSigner? = null
    @Volatile private var reconnectInFlight: Boolean = false
    private val localMediaPaths = mutableMapOf<String, String>() // mediaId -> localPath
    private val seenNotifKeys = mutableSetOf<String>()
    private var notifSeeded = false
    private val nickToPubKey = mutableMapOf<String, String>() // normalized nick -> pubkey hex (per UID)
    @Volatile private var wasAnyRelayConnected: Boolean = false
    @Volatile private var profilePublishedForSession: Boolean = false
    private var draftPersistJob: kotlinx.coroutines.Job? = null

    private fun activeSigner(): NostrSigner? = localSigner

    private fun configuredRelays(): List<String> =
        authStore?.loadRelays(RircNostrDefaults.DEFAULT_RELAYS) ?: RircNostrDefaults.DEFAULT_RELAYS

    private fun setupDmSupport() {
        val repo = repository ?: return
        val signer = localSigner ?: return
        repo.dmDecryptor = { event ->
            runCatching {
                val myPk = signer.publicKeyHex.lowercase()
                val peer = if (event.pubkey.equals(myPk, ignoreCase = true)) {
                    event.tags.firstOrNull { it.size >= 2 && it[0] == NostrTags.PUBKEY }?.get(1)
                } else {
                    event.pubkey
                } ?: return@runCatching null
                com.sixcy.randooomirc.nostr.crypto.Nip04.decrypt(
                    payload = event.content,
                    recipientPrivHex = signer.exportPrivateKeyHex(),
                    senderPubKeyHex = peer,
                )
            }.getOrNull()
        }
        viewModelScope.launch {
            runCatching {
                val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
                repo.subscribeDirectMessages(signer.publicKeyHex, since)
            }
        }
    }

    private val _uiState = MutableStateFlow(
        if (repository == null) createInitialState() else {
            createInitialState().copy(
                messages = emptyList(),
                users = emptyList(),
                connectionState = ConnectionState.DISCONNECTED,
                isLoading = false,
                errorMessage = null,
                isDemoMode = false,
                signerAvailable = false,
                signerMode = "Lokal",
                relayStatuses = configuredRelays().map { RelayStatusUi(RircServerAlias.displayFor(it), "Terputus") },
                sinceHours = 2,
                limitMax = RircNostrDefaults.MAX_TIMELINE_LIMIT,
            )
        }
    )
    val uiState: StateFlow<RircUiState> = _uiState.asStateFlow()

    init {
        observeRepositoryMessages()
        observeRepositoryConversations()
        observeRelayDiagnostics()
        restoreAuthState()
    }

    private fun restoreAuthState() {
        val store = authStore ?: return
        val uid = store.getUid()
        val authNick = store.getNickname()
        if (!uid.isNullOrBlank()) {
            val (profileNick, profileLoc, profileAvatar) = store.loadProfile(uid)
            val effectiveNick = profileNick.ifBlank { authNick }.ifBlank { _uiState.value.myNick }
            if (profileNick.isBlank() && authNick.isNotBlank()) {
                store.saveProfile(uid = uid, nick = authNick, location = profileLoc, avatarPath = profileAvatar)
            }
            val keyHex = keyVault?.loadPrivateKeyHex(uid)
            if (keyHex != null) {
                runCatching { com.sixcy.randooomirc.nostr.LocalNostrSigner.fromPrivateKeyHex(keyHex) }
                    .onSuccess { signer ->
                        localSigner?.clearMemory()
                        localSigner = signer
                        profilePublishedForSession = false
                        repository?.setOwnIdentity(signer.publicKeyHex, effectiveNick)
                        _uiState.update {
                            it.copy(
                                isLoggedIn = true,
                                myNick = effectiveNick,
                                profileNickInput = effectiveNick,
                                profileLocationInput = profileLoc,
                                profileAvatarPath = profileAvatar,
                                myPubKeyDisplay = signer.publicKeyHex,
                                needsBackupCheckpoint = !store.isBackupDone(),
                                isDemoMode = false,
                                signerMode = "Penandatangan di perangkat ini",
                            )
                        }
                        appContext?.let { com.sixcy.randooomirc.notify.RircConnectionService.start(it) }
                        onActiveUidChanged(uid)
                    }
                    .onFailure {
                        _uiState.update { it.copy(isLoggedIn = false, isDemoMode = false, signerMode = "Lokal") }
                    }
            } else {
                // akun lokal lama/tanpa kunci: tetap masuk sebagai mode lokal
                repository?.setOwnIdentity(uid, effectiveNick)
                _uiState.update {
                    it.copy(
                        isLoggedIn = true,
                        myNick = effectiveNick,
                        profileNickInput = effectiveNick,
                        profileLocationInput = profileLoc,
                        profileAvatarPath = profileAvatar,
                        myPubKeyDisplay = uid,
                        isDemoMode = false,
                        signerMode = "Lokal",
                    )
                }
                appContext?.let { com.sixcy.randooomirc.notify.RircConnectionService.start(it) }
                onActiveUidChanged(uid)
            }
        }
    }
    private fun observeRepositoryMessages() {
        val repo = repository ?: return
        repo.start()
        // Batching: conflate + delay kecil agar burst event tidak memicu render penuh beruntun.
        viewModelScope.launch {
            repo.observeMessages(_uiState.value.channelName.removePrefix("#"))
                .conflate()
                .collect { messages ->
                    _uiState.update { it.copy(messages = messages, isLoading = false) }
                }
        }
        viewModelScope.launch {
            repo.observeUsers(_uiState.value.channelName.removePrefix("#"))
                .conflate()
                .collect { users ->
                    _uiState.update { it.copy(users = users) }
                    persistKnownProfiles(users)
                }
        }
    }

    private fun observeRepositoryConversations() {
        val repo = repository ?: return
        viewModelScope.launch {
            repo.observeAllConversationRows().collect { rowsMap ->
                val stateBefore = _uiState.value
                maybeNotifyIncomingRows(stateBefore = stateBefore, rowsMap = rowsMap)
                _uiState.update { state ->
                    val merged = state.conversations.toMutableMap()
                    rowsMap.forEach { (tabId, rows) ->
                        val existing = merged[tabId]
                        val key = existing?.key ?: when {
                            tabId == "status" -> com.sixcy.randooomirc.ui.model.RircTabKey.Status
                            tabId.startsWith("channel:") -> com.sixcy.randooomirc.ui.model.RircTabKey.Channel(tabId.removePrefix("channel:"))
                            tabId.startsWith("dm:") -> (com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromTabId(tabId) ?: com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(tabId.removePrefix("dm:")))
                            else -> com.sixcy.randooomirc.ui.model.RircTabKey.Status
                        }
                        val hydratedRows = hydrateMediaPaths(rows)
                        val prevRows = existing?.rows.orEmpty()
                        val unread = if (state.activeTabId == tabId) 0 else (existing?.unreadCount ?: 0) + (hydratedRows.size - prevRows.size).coerceAtLeast(0)
                        merged[tabId] = com.sixcy.randooomirc.ui.model.RircConversationState(key = key, rows = hydratedRows, draft = existing?.draft.orEmpty(), unreadCount = unread, replyTo = existing?.replyTo)
                    }
                    val tabs = state.tabs.map { tab -> tab.copy(unreadCount = if (state.activeTabId == tab.id) 0 else (merged[tab.id]?.unreadCount ?: tab.unreadCount)) }
                    state.copy(conversations = merged, tabs = tabs)
                }
            }
        }
    }

    private fun maybeNotifyIncomingRows(
        stateBefore: RircUiState,
        rowsMap: Map<String, List<com.sixcy.randooomirc.ui.model.RircChatRow>>,
    ) {
        val ctx = appContext ?: return
        val uid = authStore?.getUid().orEmpty()
        if (uid.isBlank()) return
        val allRows = rowsMap.values.flatten()
        if (!notifSeeded) {
            val now = System.currentTimeMillis() / 1000
            allRows.forEach { row ->
                val isFresh = (now - row.createdAtEpochSec) <= 90L
                val isMsg = row as? com.sixcy.randooomirc.ui.model.RircChatRow.Message
                val shouldNotifyFresh = isFresh && isMsg != null && !isMsg.isMine
                if (!shouldNotifyFresh) {
                    seenNotifKeys.add(row.canonicalKey)
                }
            }
            notifSeeded = true
            // Lanjutkan ke loop notifikasi agar pesan baru yang fresh tetap bisa diproses.
            if (!stateBefore.notifEnabled) return
        } else if (!stateBefore.notifEnabled) {
            return
        }

        rowsMap.forEach { (roomId, rows) ->
            if (roomId == stateBefore.activeTabId) return@forEach
            val roomLabel = stateBefore.tabs.firstOrNull { it.id == roomId }?.label ?: when {
                roomId.startsWith("channel:") -> "#${roomId.removePrefix("channel:")}"
                roomId.startsWith("dm:") -> "DM"
                roomId == "status" -> "Status"
                else -> "Chat"
            }
            rows.forEach { row ->
                val key = row.canonicalKey
                if (!seenNotifKeys.add(key)) return@forEach
                val msg = row as? com.sixcy.randooomirc.ui.model.RircChatRow.Message ?: return@forEach
                if (msg.isMine) return@forEach
                val isCuy = com.sixcy.randooomirc.notify.RircNotificationRules.isCuyTrigger(msg.content)
                val canPost = com.sixcy.randooomirc.notify.RircNotifier.canPostNotifications(ctx)
                if (!canPost) {
                    _uiState.update { it.copy(statusMessage = "Notifikasi belum aktif (izin/channel sistem).") }
                    return@forEach
                }
                com.sixcy.randooomirc.notify.RircNotifier.notifyIncoming(
                    context = ctx,
                    uid = uid,
                    roomId = roomId,
                    roomLabel = roomLabel,
                    senderLabel = msg.senderNick,
                    message = msg.content,
                    isCuy = isCuy,
                    soundEnabled = stateBefore.notifSoundEnabled,
                    vibrateEnabled = stateBefore.notifVibrateEnabled,
                    cuyVibrateEnabled = stateBefore.notifCuyVibrateEnabled,
                )
            }
        }
    }

    private fun sanitizeDiagError(reason: String): String {
        val raw = reason.replace(Regex("\\s+"), " ").trim()
        val lower = raw.lowercase()
        return when {
            raw.isBlank() -> ""
            lower.startsWith("terputus") || lower.contains("closed") || lower == "koneksi ditutup" -> "Koneksi ditutup"
            lower.contains("failed to connect") || lower.contains("unable to resolve") || lower.contains("timeout") || lower.contains("timed out") || lower.contains("socket") || lower.contains("refused") || lower.contains("unreachable") || lower.contains("econn") || lower.contains("enet") || lower.contains("ehost") || lower.contains("reset") || lower.contains("gagal koneksi") || lower.contains("gagal terhubung") -> "Gagal terhubung"
            lower.contains("401") || lower.contains("403") || lower.contains("unauthor") || lower.contains("auth") -> "Akses ditolak"
            lower.contains("gangguan") -> "Gangguan koneksi"
            else -> "Gangguan koneksi"
        }
    }    private fun observeRelayDiagnostics() {
        val repo = repository ?: return
        viewModelScope.launch {
            repo.relayConnectionStates.collect { states ->
                val errors = repo.relayLastErrors.value
                val uiList = configuredRelays().map { url ->
                    val state = states[url]
                    val label = when (state) {
                        com.sixcy.randooomirc.nostr.RelayConnectionState.CONNECTED -> "Terhubung"
                        com.sixcy.randooomirc.nostr.RelayConnectionState.CONNECTING -> "Menyambungkan..."
                        com.sixcy.randooomirc.nostr.RelayConnectionState.DISCONNECTED, null -> "Terputus"
                    }
                    RelayStatusUi(url = RircServerAlias.displayFor(url), state = label, lastError = sanitizeDiagError(errors[url].orEmpty()))
                }
                val anyConnected = states.values.any { it == com.sixcy.randooomirc.nostr.RelayConnectionState.CONNECTED }
                val anyConnecting = states.values.any { it == com.sixcy.randooomirc.nostr.RelayConnectionState.CONNECTING }
                val justConnected = anyConnected && !wasAnyRelayConnected
                wasAnyRelayConnected = anyConnected
                _uiState.update {
                    it.copy(
                        relayStatuses = uiList,
                        connectionState = when {
                            anyConnected -> ConnectionState.CONNECTED
                            anyConnecting -> ConnectionState.CONNECTING
                            else -> ConnectionState.DISCONNECTED
                        },
                    )
                }
                if (justConnected) {
                    launch { runCatching { repo.retryUnresolvedMetadata() } }
                    val st = _uiState.value
                    if (st.isLoggedIn && !profilePublishedForSession && !RircAuthStore.isPlaceholderDisplayName(st.myNick) && st.myNick != "tamu") {
                        profilePublishedForSession = true
                        publishProfileMetadataIfPossible(nick = st.myNick, location = st.profileLocationInput)
                    }
                }
            }
        }
        viewModelScope.launch {
            repo.relayLastErrors.collect { errors ->
                _uiState.update { state ->
                    val updated = state.relayStatuses.map { rs ->
                        val original = configuredRelays().firstOrNull { RircServerAlias.displayFor(it) == rs.url }
                        rs.copy(lastError = sanitizeDiagError(errors[original ?: rs.url].orEmpty()))
                    }
                    val base = if (updated.isNotEmpty()) updated else configuredRelays().map { RelayStatusUi(RircServerAlias.displayFor(it), "Terputus", sanitizeDiagError(errors[it].orEmpty())) }
                    state.copy(relayStatuses = base)
                }
            }
        }
        viewModelScope.launch {
            repo.relayStats.collect { stats ->
                _uiState.update {
                    it.copy(
                        relayStats = RelayStatsUi(
                            eventCount = stats.eventCount,
                            eoseCount = stats.eoseCount,
                            okCount = stats.okCount,
                            closedCount = stats.closedCount,
                            noticeCount = stats.noticeCount,
                        )
                    )
                }
            }
        }
    }

    fun onInputChanged(value: String) {
        _uiState.update { state ->
            val tabId = state.activeTabId
            val conv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = state.activeTabKey)
            state.copy(
                inputText = value,
                conversations = state.conversations + (tabId to conv.copy(draft = value)),
            )
        }
        schedulePersistDrafts()
    }

    fun onTabSelected(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        val uid = authStore?.getUid().orEmpty()
        if (uid.isNotBlank() && appContext != null) {
            com.sixcy.randooomirc.notify.RircNotifier.cancelRoom(appContext, uid, tabId)
        }
        _uiState.update { state ->
            val oldId = state.activeTabId
            val oldConv = state.conversations[oldId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = state.activeTabKey)
            val newConv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = tab.key)
            val updatedTabs = state.tabs.map { t -> if (t.id == tabId) t.copy(unreadCount = 0) else t }
            state.copy(
                activeTabId = tabId,
                activeTabKey = tab.key,
                channelName = when (tab.type) {
                    ChatTabType.CHANNEL -> tab.label
                    ChatTabType.STATUS -> "Status"
                    ChatTabType.DIRECT_MESSAGE -> tab.label
                },
                tabs = updatedTabs,
                inputText = newConv.draft,
                conversations = state.conversations + mapOf(
                    oldId to oldConv.copy(draft = state.inputText),
                    tabId to newConv.copy(unreadCount = 0),
                ),
            )
        }
        persistOpenTabsAndState()
        persistDraftsNow()
        val repo = repository ?: return
        if (tab.type == ChatTabType.CHANNEL) {
            viewModelScope.launch {
                val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
                runCatching {
                    repo.subscribeChannel(
                        channel = tab.label.removePrefix("#"),
                        sinceEpochSec = since,
                        limit = RircNostrDefaults.MAX_TIMELINE_LIMIT,
                    )
                }
            }
        }
    }

    fun onCloseTab(tabId: String) {
        val state = _uiState.value
        val tab = state.tabs.firstOrNull { it.id == tabId } ?: return
        val isDefaultChannel = tab.type == ChatTabType.CHANNEL && tab.label.equals("#${RircNostrDefaults.DEFAULT_CHANNEL}", ignoreCase = true)
        if (tab.type == ChatTabType.STATUS || isDefaultChannel) {
            _uiState.update { it.copy(statusMessage = "Tab ini tidak bisa ditutup.") }
            return
        }
        val remaining = state.tabs.filterNot { it.id == tabId }
        val fallback = remaining.firstOrNull { it.id == state.activeTabId }
            ?: remaining.lastOrNull { it.type == ChatTabType.CHANNEL }
            ?: remaining.firstOrNull()
            ?: return
        val newActiveId = if (state.activeTabId == tabId) fallback.id else state.activeTabId
        val newActiveTab = remaining.firstOrNull { it.id == newActiveId } ?: fallback
        _uiState.update { st ->
            val convs = st.conversations.toMutableMap()
            convs.remove(tabId)
            st.copy(
                tabs = remaining.map { if (it.id == newActiveId) it.copy(unreadCount = 0) else it },
                activeTabId = newActiveId,
                activeTabKey = newActiveTab.key,
                channelName = when (newActiveTab.type) {
                    ChatTabType.CHANNEL -> newActiveTab.label
                    ChatTabType.STATUS -> "Status"
                    ChatTabType.DIRECT_MESSAGE -> newActiveTab.label
                },
                inputText = convs[newActiveId]?.draft.orEmpty(),
                conversations = convs,
            )
        }
        persistJoinedChannelsFromState()
        persistOpenTabsAndState()
        persistDraftsNow()
        if (tab.type == ChatTabType.CHANNEL) {
            viewModelScope.launch { runCatching { repository?.closeChannelSubscription(tab.label.removePrefix("#")) } }
        }
    }

    fun onJoinPopularRoom(channel: String) {
        val normalized = RircCommandParser.normalizeChannelName(channel) ?: return
        openOrCreateChannel(normalized, announce = "Bergabung ke #$normalized.")
        persistOpenTabsAndState()
    }

    fun onToggleUserPanel() {
        _uiState.update { it.copy(isUserPanelOpen = !it.isUserPanelOpen) }
    }

    fun onUserPanelVisible(visible: Boolean) {
        _uiState.update { it.copy(isUserPanelOpen = visible) }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun onDismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun onRetry() {
        val repo = repository ?: run {
            _uiState.update { it.copy(isLoading = false, errorMessage = null, connectionState = ConnectionState.CONNECTED) }
            return
        }
        if (reconnectInFlight) return
        viewModelScope.launch {
            reconnectInFlight = true
            _uiState.update { it.copy(isLoading = true, errorMessage = null, connectionState = ConnectionState.CONNECTING) }
            try {
                runCatching {
                    repo.start()
                    repo.connect(configuredRelays())
                    val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
                    val channels = _uiState.value.tabs
                        .filter { it.type == ChatTabType.CHANNEL }
                        .map { it.label.removePrefix("#").lowercase() }
                        .ifEmpty { listOf(_uiState.value.channelName.removePrefix("#").lowercase()) }
                        .distinct()
                    channels.forEach { channel ->
                        repo.subscribeChannel(channel = channel, sinceEpochSec = since, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT)
                    }
                    localSigner?.let { signer -> runCatching { repo.subscribeDirectMessages(signer.publicKeyHex, since) } }
                    repo.retryUnresolvedMetadata()
                }.onSuccess {
                    _uiState.update { it.copy(isLoading = false, connectionState = ConnectionState.CONNECTED) }
                }.onFailure {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            connectionState = ConnectionState.DISCONNECTED,
                            errorMessage = "Gagal menyambung ke server obrolan. Coba lagi.",
                        )
                    }
                }
            } finally {
                reconnectInFlight = false
            }
        }
    }

    fun onAppResume(isOnline: Boolean) {
        val repo = repository ?: return
        if (!isOnline) return
        if (!_uiState.value.isLoggedIn) return
        // Reset backoff loop aktif tanpa membuat storm.
        repo.requestRelayReconnect()
        // Jika belum ada koneksi aktif sama sekali (mis. setelah disconnect manual), coba sambung ulang.
        val states = _uiState.value.relayStatuses
        val hasAny = states.any { it.state == "Terhubung" || it.state.startsWith("Menyambungkan") }
        if (!hasAny) {
            onRetry()
        }
    }

    fun onSendMessage() {
        val text = _uiState.value.inputText.trim()
        if (text.isEmpty()) return
        val state = _uiState.value
        val signerMissing = localSigner == null
        if (repository != null && signerMissing) {
            _uiState.update { it.copy(statusMessage = "Akun perangkat belum aktif untuk mengirim ke server obrolan.") }
        } else if (repository != null && state.connectionState != ConnectionState.CONNECTED) {
            _uiState.update { it.copy(statusMessage = "Belum terhubung ke server obrolan. Tekan Coba lagi/ikon sinkron untuk menyambung.") }
        }
        handleInput(text)
        _uiState.update { it.copy(inputText = "") }
    }

    fun onQuickCommand(command: String) {
        _uiState.update { it.copy(inputText = if (command.endsWith(" ")) command else "$command ") }
    }

    fun onCuyPing() {
        handleInput("CUY!!")
        _uiState.update { it.copy(inputText = "") }
    }

    fun onToggleDiagnostics() {
        _uiState.update { it.copy(isDiagnosticsOpen = !it.isDiagnosticsOpen) }
    }

    fun onDiagnosticsVisible(visible: Boolean) {
        _uiState.update { it.copy(isDiagnosticsOpen = visible) }
    }

    fun onCopyMyPubKey(): String {
        val value = _uiState.value.myPubKeyDisplay
        return value
    }

    fun onRequestSignerPubKey() {
        val local = localSigner
        if (local != null) {
            _uiState.update {
                it.copy(
                    myPubKeyDisplay = local.publicKeyHex,
                    isDemoMode = false,
                    signerMode = "Penandatangan di perangkat ini",
                    statusMessage = "Akun perangkat ini sudah aktif.",
                )
            }
        } else {
            _uiState.update { it.copy(statusMessage = "Belum ada akun lokal aktif. Buat akun atau pulihkan dari kode cadangan.") }
        }
    }

    fun onActiveUidChanged(uid: String?) {
        val repo = repository ?: return
        if (uid.isNullOrBlank()) {
            localSigner?.clearMemory()
            localSigner = null
        }
        val oldUid = authStore?.getUid()
        if (appContext != null) {
            com.sixcy.randooomirc.notify.RircNotifier.cancelAllForUid(appContext, oldUid)
        }
        localMediaPaths.clear()
        nickToPubKey.clear()
        seenNotifKeys.clear()
        notifSeeded = false
        val defaults = createInitialState()
        _uiState.update {
            it.copy(
                messages = emptyList(),
                users = emptyList(),
                conversations = emptyMap(),
                tabs = defaults.tabs,
                activeTabId = defaults.activeTabId,
                activeTabKey = defaults.activeTabKey,
                channelName = defaults.channelName,
                myNick = if (uid.isNullOrBlank()) defaults.myNick else it.myNick,
                myPubKeyDisplay = if (uid.isNullOrBlank()) "" else it.myPubKeyDisplay,
                profileNickInput = if (uid.isNullOrBlank()) "" else it.profileNickInput,
                profileLocationInput = if (uid.isNullOrBlank()) "" else it.profileLocationInput,
                profileAvatarPath = if (uid.isNullOrBlank()) null else it.profileAvatarPath,
                connectionState = ConnectionState.DISCONNECTED,
                inputText = "",
                isLoading = false,
                selectedProfileUser = null,
                selectedMessageForAction = null,
                isSettingsOpen = false,
                isProfileEditorOpen = false,
                viewerMediaUrl = null,
                viewerMediaLocalPath = null,
            )
        }
        viewModelScope.launch {
            repo.setActiveUid(uid)
            if (!uid.isNullOrBlank()) {
                loadLocalProfile(uid)
                restoreKnownProfiles(uid)
                val myPk = _uiState.value.myPubKeyDisplay.ifBlank { uid }
                val myNick = _uiState.value.myNick
                if (myPk.isNotBlank() && myNick.isNotBlank()) repo.setOwnIdentity(myPk, myNick)
                restoreNickPubKeyMap(uid)
                setupDmSupport()
                restoreJoinedChannels(uid)
                restoreOpenTabsAndState(uid)
            } else {
                repo.setOwnIdentity(null, null)
                repo.dmDecryptor = null
            }
        }
    }

    fun flushPersistence() {
        persistOpenTabsAndState()
        persistDraftsNow()
        val st = _uiState.value
        val uid = authStore?.getUid()
        if (!uid.isNullOrBlank()) {
            persistLocalProfile(st.myNick, st.profileLocationInput, st.profileAvatarPath)
            authStore?.saveNickPubKeyMap(uid, nickToPubKey)
            persistKnownProfiles(st.users)
        }
        val repo = repository ?: return
        viewModelScope.launch {
            runCatching { repo.flushPersistence() }
        }
    }

    fun onAuthModeChange(mode: AuthScreenMode) {
        _uiState.update { it.copy(auth = it.auth.copy(mode = mode, errorMessage = null, infoMessage = null)) }
    }

    fun onAuthNicknameChange(value: String) {
        _uiState.update { it.copy(auth = it.auth.copy(nickname = value.take(24))) }
    }

    fun onAuthBackupCodeChange(value: String) {
        _uiState.update { it.copy(auth = it.auth.copy(backupCodeInput = value)) }
    }

    fun onAuthBackupPasswordChange(value: String) {
        _uiState.update { it.copy(auth = it.auth.copy(backupPasswordInput = value)) }
    }

    fun onCreateAccount() {
        val nick = _uiState.value.auth.nickname.trim().ifBlank { "tamu" }
        if (_uiState.value.auth.isBusy) return
        _uiState.update { it.copy(auth = it.auth.copy(isBusy = true, errorMessage = null, infoMessage = null)) }
        viewModelScope.launch {
            runCatching {
                val (signer, pubkey) = withContext(Dispatchers.Default) {
                    val generated = com.sixcy.randooomirc.nostr.LocalNostrSigner.generate()
                    val pk = generated.publicKeyHex
                    // Simpan kunci lokal di vault per-UID (UID = pubkey hex untuk akun lokal Nostr).
                    keyVault?.savePrivateKeyHex(pk, generated.exportPrivateKeyHex())
                    authStore?.saveLocalAccount(uid = pk, nick = nick, backupDone = false)
                    authStore?.saveProfile(uid = pk, nick = nick, location = "", avatarPath = null)
                    generated to pk
                }
                localSigner?.clearMemory()
                localSigner = signer
                profilePublishedForSession = false
                repository?.setOwnIdentity(pubkey, nick)
                _uiState.update {
                    it.copy(
                        isLoggedIn = true,
                        myNick = nick,
                        profileNickInput = nick,
                        profileLocationInput = "",
                        profileAvatarPath = null,
                        myPubKeyDisplay = pubkey,
                        isDemoMode = false,
                        signerMode = "Penandatangan di perangkat ini",
                        needsBackupCheckpoint = true,
                        isBackupScreenOpen = true,
                        generatedBackupCode = "",
                        backupPasswordInput = "",
                        backupPasswordConfirmInput = "",
                        auth = it.auth.copy(isBusy = false, nickname = nick),
                    )
                }
                onActiveUidChanged(pubkey)
                persistKnownProfiles(_uiState.value.users)
                publishProfileMetadataIfPossible(nick = nick, location = "")
                appContext?.let { com.sixcy.randooomirc.notify.RircConnectionService.start(it) }
            }.onFailure {
                _uiState.update { it.copy(auth = it.auth.copy(isBusy = false, errorMessage = "Gagal membuat akun lokal. Coba lagi.")) }
            }
        }
    }



    fun onRestoreFromBackup() {
        val code = _uiState.value.auth.backupCodeInput
        val pass = _uiState.value.auth.backupPasswordInput.toCharArray()
        if (_uiState.value.auth.isBusy) return
        _uiState.update { it.copy(auth = it.auth.copy(isBusy = true, errorMessage = null, infoMessage = null)) }
        viewModelScope.launch {
            try {
                runCatching {
                    val (signer, uid, restoredNick) = withContext(Dispatchers.Default) {
                        val payload = RircBackupCodec.decryptSecret(code, pass)
                        val restored = authStore?.importBackupPayload(payload)
                            ?: error("Penyimpanan lokal tidak tersedia.")
                        val restoredSigner = com.sixcy.randooomirc.nostr.LocalNostrSigner.fromPrivateKeyHex(restored.privateKeyHex)
                        val pubkey = restoredSigner.publicKeyHex // UID berbasis pubkey Nostr lokal
                        keyVault?.savePrivateKeyHex(pubkey, restoredSigner.exportPrivateKeyHex())
                        val (existingNick, existingLoc, existingAvatar) = authStore.loadProfile(pubkey)
                        val effectiveNick = existingNick.ifBlank { restored.nick }
                        authStore.saveLocalAccount(uid = pubkey, nick = effectiveNick, backupDone = true)
                        authStore.saveProfile(uid = pubkey, nick = effectiveNick, location = existingLoc, avatarPath = existingAvatar)
                        Triple(restoredSigner, pubkey, effectiveNick)
                    }
                    localSigner?.clearMemory()
                    localSigner = signer
                    profilePublishedForSession = false
                    repository?.setOwnIdentity(uid, restoredNick)
                    _uiState.update {
                        it.copy(
                            isLoggedIn = true,
                            myNick = restoredNick,
                            profileNickInput = restoredNick,
                            myPubKeyDisplay = signer.publicKeyHex,
                            isDemoMode = false,
                            signerMode = "Penandatangan di perangkat ini",
                            needsBackupCheckpoint = false,
                            isBackupScreenOpen = false,
                            auth = AuthUiState(mode = AuthScreenMode.SIGN_IN, infoMessage = "Akun berhasil dipulihkan."),
                        )
                    }
                    onActiveUidChanged(uid)
                    restoredNick
                }.onSuccess { nick ->
                    persistKnownProfiles(_uiState.value.users)
                    appContext?.let { com.sixcy.randooomirc.notify.RircConnectionService.start(it) }
                    if (repository != null) onRetry()
                }.onFailure { e ->
                    _uiState.update {
                        it.copy(auth = it.auth.copy(isBusy = false, errorMessage = e.message ?: "Kode cadangan atau password/PIN salah."))
                    }
                }
            } finally {
                pass.fill('\u0000')
            }
        }
    }

    fun onBackupPasswordChange(value: String) { _uiState.update { it.copy(backupPasswordInput = value) } }
    fun onBackupPasswordConfirmChange(value: String) { _uiState.update { it.copy(backupPasswordConfirmInput = value) } }

    fun onCreateBackupCode() {
        val store = authStore ?: return
        if (_uiState.value.auth.isBusy) return
        val pass = _uiState.value.backupPasswordInput
        val confirm = _uiState.value.backupPasswordConfirmInput
        if (pass.length < 4) {
            _uiState.update { it.copy(statusMessage = "Password/PIN minimal 4 karakter.") }
            return
        }
        if (pass != confirm) {
            _uiState.update { it.copy(statusMessage = "Password/PIN tidak sama.") }
            return
        }
        val passChars = pass.toCharArray()
        _uiState.update { it.copy(auth = it.auth.copy(isBusy = true), statusMessage = null) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    runCatching {
                        val uid = store.getUid() ?: error("Akun tidak ditemukan.")
                        val keyHex = keyVault?.loadPrivateKeyHex(uid) ?: localSigner?.exportPrivateKeyHex()
                            ?: error("Kunci lokal tidak tersedia.")
                        val payload = store.exportBackupPayload(keyHex)
                        RircBackupCodec.encryptSecret(payload, passChars)
                    }
                }
                result.onSuccess { code ->
                    store.setBackupDone(true)
                    _uiState.update {
                        it.copy(
                            generatedBackupCode = code,
                            needsBackupCheckpoint = false,
                            backupReminderDismissed = true,
                            backupPasswordInput = "",
                            backupPasswordConfirmInput = "",
                            statusMessage = "Kode cadangan berhasil dibuat.",
                            auth = it.auth.copy(isBusy = false),
                        )
                    }
                }.onFailure {
                    _uiState.update {
                        it.copy(
                            statusMessage = "Gagal membuat kode cadangan.",
                            auth = it.auth.copy(isBusy = false),
                        )
                    }
                }
            } finally {
                passChars.fill('\u0000')
            }
        }
    }

    fun onSkipBackupCheckpoint() {
        _uiState.update { it.copy(isBackupScreenOpen = false, backupReminderDismissed = false, needsBackupCheckpoint = true) }
    }

    fun onOpenBackupScreen() { _uiState.update { it.copy(isBackupScreenOpen = true) } }
    fun onCloseBackupScreen() { _uiState.update { it.copy(isBackupScreenOpen = false) } }
    fun onDismissBackupReminder() { _uiState.update { it.copy(backupReminderDismissed = true) } }

    fun onOpenMediaViewer(url: String) {
        val parsed = RircMediaUrl.parse(url) ?: return
        val uid = currentUid()
        val local = localMediaPaths[parsed.mediaId]
            ?: appContext?.let { ctx -> if (uid.isNotBlank()) RircMediaStore.resolveLocalPath(ctx, uid, parsed.mediaId) else null }
        _uiState.update { it.copy(viewerMediaUrl = url, viewerMediaLocalPath = local) }
    }
    fun onCloseMediaViewer() { _uiState.update { it.copy(viewerMediaUrl = null, viewerMediaLocalPath = null) } }

    fun onChatMediaImported(mediaId: String, localPath: String) {
        localMediaPaths[mediaId] = localPath
        val activeKey = _uiState.value.activeTabKey
        val scope = when (activeKey) {
            is com.sixcy.randooomirc.ui.model.RircTabKey.Channel -> "channel-${activeKey.channel}"
            is com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage -> "dm-${activeKey.peer}"
            com.sixcy.randooomirc.ui.model.RircTabKey.Status -> "status"
        }
        val localUrl = RircMediaUrl.build(scope = scope, mediaId = mediaId)
        if (activeKey is com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage) {
            appendDirectMediaMessageLocal(activeKey.peer, url = localUrl, localPath = localPath)
        } else {
            appendLocalMediaMessage(localUrl = localUrl, localPath = localPath)
        }
    }
    fun currentUid(): String = authStore?.getUid().orEmpty()

    private fun appendLocalMediaMessage(localUrl: String, localPath: String) {
        val now = System.currentTimeMillis() / 1000
        val state = _uiState.value
        val localId = "local:${UUID.randomUUID()}"
        val row = com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = localId,
            eventId = null,
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = state.myNick,
            content = localUrl,
            isMine = true,
            isAction = false,
            replyTo = null,
            mediaUrl = localUrl,
            mediaLocalPath = localPath,
        )
        val tabId = state.activeTabId
        _uiState.update { st ->
            val conv = st.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = st.activeTabKey)
            st.copy(conversations = st.conversations + (tabId to conv.copy(rows = conv.rows + row)))
        }

        val repo = repository
        val currentSigner = activeSigner()
        if (repo == null || currentSigner == null) return
        val targetChannel = (state.activeTabKey as? com.sixcy.randooomirc.ui.model.RircTabKey.Channel)?.channel
            ?: state.channelName.removePrefix("#").ifBlank { RircNostrDefaults.DEFAULT_CHANNEL }
        viewModelScope.launch {
            repo.publishLocalOptimistic(
                localId = localId,
                authorNick = state.myNick,
                content = localUrl,
                kind = ChatMessageKind.MESSAGE,
                createdAtEpochSec = now,
                channel = targetChannel,
            )
            val uploadUrl = runCatching {
                com.sixcy.randooomirc.data.RircMediaUploader.uploadImage(
                    file = java.io.File(localPath),
                    mimeType = "image/jpeg",
                    signer = currentSigner,
                ).getOrThrow()
            }.getOrNull()

            val contentToSend = uploadUrl ?: localUrl
            // update local row to show remote URL when available
            if (uploadUrl != null) {
                localMediaPaths[uploadUrl.substringAfterLast('/').substringBefore('.')] = localPath
                _uiState.update { st ->
                    val conv = st.conversations[tabId] ?: return@update st
                    val rows = conv.rows.map { r ->
                        if (r is com.sixcy.randooomirc.ui.model.RircChatRow.Message && r.canonicalKey == localId) {
                            r.copy(content = uploadUrl, mediaUrl = uploadUrl, mediaLocalPath = localPath)
                        } else r
                    }
                    st.copy(conversations = st.conversations + (tabId to conv.copy(rows = rows)))
                }
            } else {
                _uiState.update { it.copy(statusMessage = "Upload gambar gagal, mengirim referensi lokal saja.") }
            }

            runCatching {
                val unsigned = UnsignedNostrEvent(
                    pubkey = currentSigner.getPublicKeyHex(),
                    createdAt = now,
                    kind = NostrKinds.TEXT_NOTE,
                    tags = listOf(listOf(NostrTags.TOPIC, targetChannel)),
                    content = contentToSend,
                )
                val signed = currentSigner.signUnsignedEvent(unsigned)
                repo.publishSignedEvent(localId, signed)
            }.onFailure {
                repo.markOptimisticFailed(localId)
                appendSystem("Gagal mengirim media. Coba lagi.")
            }
        }
    }

    fun onOpenSettings() { _uiState.update { it.copy(isSettingsOpen = true) } }
    fun onOpenPrivacy() { _uiState.update { it.copy(isPrivacyOpen = true, isSettingsOpen = false) } }
    fun onClosePrivacy() { _uiState.update { it.copy(isPrivacyOpen = false) } }

    fun onLogoutSwitchAccount() {
        val currentUid = authStore?.getUid()
        if (!currentUid.isNullOrBlank()) {
            val st = _uiState.value
            persistLocalProfile(st.myNick, st.profileLocationInput, st.profileAvatarPath)
            persistOpenTabsAndState()
            persistDraftsNow()
            authStore?.saveNickPubKeyMap(currentUid, nickToPubKey)
            persistKnownProfiles(st.users)
        }
        val repo = repository
        viewModelScope.launch {
            runCatching { repo?.flushPersistence() }
            if (appContext != null && !currentUid.isNullOrBlank()) {
                com.sixcy.randooomirc.notify.RircNotifier.cancelAllForUid(appContext, currentUid)
            }
            authStore?.clearSession()
            localSigner?.clearMemory()
            localSigner = null
            profilePublishedForSession = false
            wasAnyRelayConnected = false
            nickToPubKey.clear()
            localMediaPaths.clear()
            appContext?.let { com.sixcy.randooomirc.notify.RircConnectionService.stop(it) }
            onActiveUidChanged(null)
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    isSettingsOpen = false,
                    isPrivacyOpen = false,
                    isBackupScreenOpen = false,
                    isDiagnosticsOpen = false,
                    isProfileEditorOpen = false,
                    selectedProfileUser = null,
                    generatedBackupCode = "",
                    backupPasswordInput = "",
                    backupPasswordConfirmInput = "",
                    statusMessage = "Anda sudah keluar. Silakan masuk atau buat akun.",
                    auth = it.auth.copy(isBusy = false, errorMessage = null),
                )
            }
        }
    }

    fun onClearLocalMediaCache() {
        val uid = authStore?.getUid().orEmpty()
        val base = appFilesDir
        if (uid.isBlank() || base == null) {
            _uiState.update { it.copy(statusMessage = "Tidak ada data lokal yang bisa dibersihkan.") }
            return
        }
        val safe = uid.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targets = listOf(
            java.io.File(base, "avatars/$safe"),
            java.io.File(base, "chat_media/$safe"),
        )
        val ok = targets.all { dir ->
            if (!dir.exists()) true else dir.listFiles()?.all { child -> runCatching { child.delete() }.getOrDefault(false) } != false
        }
        targets.forEach { dir -> if (dir.exists() && (dir.listFiles()?.isEmpty() == true)) runCatching { dir.delete() } }
        localMediaPaths.clear()
        _uiState.update { state ->
            state.copy(
                profileAvatarPath = state.profileAvatarPath?.let { p -> if (java.io.File(p).exists()) p else null },
                statusMessage = if (ok) "Cache media lokal akun ini dibersihkan." else "Sebagian cache lokal tidak bisa dibersihkan.",
            )
        }
        persistLocalProfile(_uiState.value.myNick, _uiState.value.profileLocationInput, _uiState.value.profileAvatarPath)
    }
    fun onCloseSettings() { _uiState.update { it.copy(isSettingsOpen = false) } }

    fun onOpenProfileEditor() = openProfileEditor()
    fun onCloseProfileEditor() { _uiState.update { it.copy(isProfileEditorOpen = false) } }
    fun onProfileNickChange(value: String) { _uiState.update { it.copy(profileNickInput = value.take(32)) } }
    fun onProfileLocationChange(value: String) { _uiState.update { it.copy(profileLocationInput = value.take(48)) } }
    fun onProfileAvatarSelected(path: String?) { _uiState.update { it.copy(profileAvatarPath = path) } }

    fun currentUidForAvatar(): String = authStore?.getUid().orEmpty()

    fun onAvatarCopiedForCurrentUid(path: String?) {
        val uid = authStore?.getUid().orEmpty()
        if (path.isNullOrBlank() || uid.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Gagal memakai foto profil. Coba gambar lain.") }
            return
        }
        _uiState.update { it.copy(profileAvatarPath = path) }
    }

    fun onSaveProfile() {
        val nick = _uiState.value.profileNickInput.trim().ifBlank { _uiState.value.myNick }
        val location = _uiState.value.profileLocationInput.trim()
        val avatar = _uiState.value.profileAvatarPath
        _uiState.update { it.copy(myNick = nick, profileNickInput = nick, isProfileEditorOpen = false, statusMessage = "Profil disimpan.") }
        authStore?.updateNickname(nick)
        persistLocalProfile(nick = nick, location = location, avatarPath = avatar)
        val myPk = _uiState.value.myPubKeyDisplay
        if (myPk.isNotBlank()) {
            repository?.setOwnIdentity(myPk, nick)
            persistKnownProfiles(_uiState.value.users)
        }
        profilePublishedForSession = true
        publishProfileMetadataIfPossible(nick = nick, location = location)
    }

    fun onSelectUser(user: com.sixcy.randooomirc.ui.model.ChatUser) { _uiState.update { it.copy(selectedProfileUser = user) } }
    fun onDismissProfilePopup() { _uiState.update { it.copy(selectedProfileUser = null) } }

    fun onSelectMessageForAction(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message?) {
        _uiState.update { it.copy(selectedMessageForAction = message) }
    }

    fun onReplyToMessage(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message) {
        val preview = ReplyPreview(
            authorNick = message.senderNick,
            message = message.content.take(80),
            targetEventId = message.eventId,
            targetPubKey = message.senderPubKey,
        )
        _uiState.update { state ->
            val tabId = state.activeTabId
            val conv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = state.activeTabKey)
            state.copy(
                selectedMessageForAction = null,
                conversations = state.conversations + (tabId to conv.copy(replyTo = preview)),
            )
        }
    }

    fun onCancelReply() {
        _uiState.update { state ->
            val tabId = state.activeTabId
            val conv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = state.activeTabKey)
            state.copy(conversations = state.conversations + (tabId to conv.copy(replyTo = null)))
        }
    }

    fun onReactToMessage(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message, emoji: String) {
        _uiState.update { it.copy(selectedMessageForAction = null) }
        val targetId = message.eventId ?: return
        val repo = repository ?: return
        val currentSigner = activeSigner()
        viewModelScope.launch {
            repo.addLocalReaction(targetId, emoji)
            if (currentSigner != null) {
                runCatching {
                    val tags = buildList {
                        add(listOf(NostrTags.EVENT, targetId))
                        message.senderPubKey?.takeIf { it.isNotBlank() }?.let { add(listOf(NostrTags.PUBKEY, it)) }
                    }
                    val unsigned = UnsignedNostrEvent(
                        pubkey = currentSigner.getPublicKeyHex(),
                        createdAt = System.currentTimeMillis() / 1000,
                        kind = NostrKinds.REACTION,
                        tags = tags,
                        content = emoji,
                    )
                    val signed = currentSigner.signUnsignedEvent(unsigned)
                    repo.publish(signed)
                }
            }
        }
    }

    fun onHideMessageForMe(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message) {
        _uiState.update { it.copy(selectedMessageForAction = null) }
        val key = message.eventId ?: message.canonicalKey
        val repo = repository
        if (repo != null) {
            viewModelScope.launch { repo.hideMessageForMe(key) }
        } else {
            _uiState.update { state ->
                val tabId = state.activeTabId
                val conv = state.conversations[tabId] ?: return@update state
                state.copy(conversations = state.conversations + (tabId to conv.copy(rows = conv.rows.filterNot { it.canonicalKey == message.canonicalKey })))
            }
        }
    }

    fun onDeleteMyMessage(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message) {
        _uiState.update { it.copy(selectedMessageForAction = null) }
        if (!message.isMine) return
        val key = message.eventId ?: message.canonicalKey
        val repo = repository
        val currentSigner = activeSigner()
        if (repo != null) {
            viewModelScope.launch {
                repo.deleteLocalMessage(key)
                if (message.eventId != null && currentSigner != null) {
                    runCatching {
                        val unsigned = UnsignedNostrEvent(
                            pubkey = currentSigner.getPublicKeyHex(),
                            createdAt = System.currentTimeMillis() / 1000,
                            kind = NostrKinds.DELETE,
                            tags = listOf(listOf(NostrTags.EVENT, message.eventId)),
                            content = "deleted",
                        )
                        val signed = currentSigner.signUnsignedEvent(unsigned)
                        repo.publish(signed)
                    }
                }
            }
        } else {
            _uiState.update { state ->
                val tabId = state.activeTabId
                val conv = state.conversations[tabId] ?: return@update state
                state.copy(conversations = state.conversations + (tabId to conv.copy(rows = conv.rows.filterNot { it.canonicalKey == message.canonicalKey })))
            }
        }
    }

    fun onRetryFailedMessage(message: com.sixcy.randooomirc.ui.model.RircChatRow.Message) {
        _uiState.update { it.copy(selectedMessageForAction = null) }
        val repo = repository ?: return
        val currentSigner = activeSigner() ?: return
        val state = _uiState.value
        val targetChannel = (state.activeTabKey as? com.sixcy.randooomirc.ui.model.RircTabKey.Channel)?.channel
            ?: state.channelName.removePrefix("#").ifBlank { RircNostrDefaults.DEFAULT_CHANNEL }
        val localId = message.canonicalKey
        val now = System.currentTimeMillis() / 1000
        viewModelScope.launch {
            runCatching {
                val tags = buildList {
                    add(listOf(NostrTags.TOPIC, targetChannel))
                    val replyEventId = message.replyTo?.targetEventId
                    if (!replyEventId.isNullOrBlank()) {
                        add(listOf(NostrTags.EVENT, replyEventId, "", "reply"))
                        message.replyTo.targetPubKey?.takeIf { it.isNotBlank() }?.let { add(listOf(NostrTags.PUBKEY, it)) }
                    }
                }
                val unsigned = UnsignedNostrEvent(
                    pubkey = currentSigner.getPublicKeyHex(),
                    createdAt = now,
                    kind = NostrKinds.TEXT_NOTE,
                    tags = tags,
                    content = if (message.isAction) "/me ${message.content}" else message.content,
                )
                val signed = currentSigner.signUnsignedEvent(unsigned)
                repo.publishSignedEvent(localId, signed)
                _uiState.update { it.copy(statusMessage = "Pesan dikirim ulang.") }
            }.onFailure {
                repo.markOptimisticFailed(localId)
                _uiState.update { it.copy(statusMessage = "Gagal mengirim ulang pesan.") }
            }
        }
    }
    fun onClearSpamInActiveRoom() {
        val repo = repository ?: return
        val roomId = _uiState.value.activeTabId
        viewModelScope.launch {
            runCatching { repo.clearSpamForRoom(roomId) }
            _uiState.update { it.copy(statusMessage = "Spam di room ini dibersihkan (untuk saya).") }
        }
    }

    fun onClearActiveRoomHistory() {
        val repo = repository ?: return
        val roomId = _uiState.value.activeTabId
        viewModelScope.launch {
            runCatching { repo.clearRoomHistory(roomId) }
            _uiState.update { state ->
                val conv = state.conversations[roomId]
                val cleared = (conv ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = state.activeTabKey)).copy(rows = emptyList(), unreadCount = 0)
                state.copy(conversations = state.conversations + (roomId to cleared), statusMessage = "Riwayat room ini dibersihkan.")
            }
        }
    }

    fun onExportActiveRoom() {
        val ctx = appContext ?: return
        val state = _uiState.value
        val roomId = state.activeTabId
        val rows = state.conversations[roomId]?.rows.orEmpty()
        if (rows.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Tidak ada riwayat untuk diekspor.") }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val exportDir = java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "exports").apply { mkdirs() }
                    val safeName = roomId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val txtFile = java.io.File(exportDir, "rirc-${safeName}.txt")
                    val jsonFile = java.io.File(exportDir, "rirc-${safeName}.json")
                    val text = buildString {
                        appendLine("rIRC export - room: $roomId")
                        appendLine("exportedAt: ${System.currentTimeMillis() / 1000}")
                        appendLine()
                        rows.forEach { row ->
                            when (row) {
                                is com.sixcy.randooomirc.ui.model.RircChatRow.System -> appendLine("[${row.timeLabel}] * ${row.content}")
                                is com.sixcy.randooomirc.ui.model.RircChatRow.Message -> {
                                    val who = row.senderNick
                                    if (row.isAction) appendLine("[${row.timeLabel}] * $who ${row.content}")
                                    else appendLine("[${row.timeLabel}] <$who> ${row.content}")
                                }
                            }
                        }
                    }
                    txtFile.writeText(text)
                    val jsonRows = rows.map { row ->
                        when (row) {
                            is com.sixcy.randooomirc.ui.model.RircChatRow.System -> """{"type":"system","time":"${row.timeLabel}","content":${jsonString(row.content)}}"""
                            is com.sixcy.randooomirc.ui.model.RircChatRow.Message -> """{"type":"message","time":"${row.timeLabel}","nick":${jsonString(row.senderNick)},"content":${jsonString(row.content)},"mine":${row.isMine}}"""
                        }
                    }
                    jsonFile.writeText("{\"room\":${jsonString(roomId)},\"rows\":[${jsonRows.joinToString(",")}]} ")
                    txtFile.absolutePath to jsonFile.absolutePath
                }
            }
            result.onSuccess { (txt, json) ->
                _uiState.update { it.copy(statusMessage = "Riwayat diekspor: $txt") }
            }.onFailure {
                _uiState.update { it.copy(statusMessage = "Gagal mengekspor riwayat.") }
            }
        }
    }

    private fun jsonString(value: String): String = "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t") + "\""

    fun onHideSelectedUser() {
        val user = _uiState.value.selectedProfileUser ?: return
        _uiState.update { state ->
            state.copy(
                selectedProfileUser = null,
                users = state.users.map { if (it.pubKey == user.pubKey) it.copy(isBlockedByMe = true) else it },
            )
        }
        viewModelScope.launch {
            repository?.blockUser(user.pubKey)
            refreshBlockedUsers()
        }
    }
    fun onDmSelectedUser() {
        val user = _uiState.value.selectedProfileUser ?: return
        _uiState.update { it.copy(selectedProfileUser = null) }
        rememberNickPubKeyMapping(user.nick, user.pubKey)
        openDirectMessageTab(target = user.nick, msg = "", knownPubKey = user.pubKey, labelHint = user.nick)
    }

    private fun openProfileEditor() {
        val s = _uiState.value
        _uiState.update { it.copy(isProfileEditorOpen = true, profileNickInput = s.myNick, profileLocationInput = s.profileLocationInput) }
    }

    private fun persistLocalProfile(nick: String, location: String, avatarPath: String?) {
        val store = authStore ?: return
        val uid = store.getUid() ?: return
        store.saveProfile(uid = uid, nick = nick, location = location, avatarPath = avatarPath)
    }

    private fun persistJoinedChannelsFromState() {
        val store = authStore ?: return
        val uid = store.getUid() ?: return
        val channels = _uiState.value.tabs
            .filter { it.type == ChatTabType.CHANNEL }
            .map { it.label.removePrefix("#").lowercase() }
            .toSet()
        store.saveJoinedChannels(uid, channels)
    }

    private fun restoreJoinedChannels(uid: String) {
        val store = authStore ?: return
        val saved = store.loadJoinedChannels(uid)
        if (saved.isEmpty()) return
        val repo = repository
        val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
        _uiState.update { state ->
            var tabs = state.tabs
            val conversations = state.conversations.toMutableMap()
            saved.sorted().forEach { ch ->
                val key = com.sixcy.randooomirc.ui.model.RircTabKey.Channel(ch)
                val tabId = key.id
                if (tabs.none { it.id == tabId }) {
                    tabs = tabs + ChatTab(tabId, "#$ch", ChatTabType.CHANNEL, key = key)
                }
                if (!conversations.containsKey(tabId)) {
                    conversations[tabId] = com.sixcy.randooomirc.ui.model.RircConversationState(key = key)
                }
            }
            state.copy(tabs = tabs, conversations = conversations)
        }
        if (repo != null) {
            viewModelScope.launch {
                saved.forEach { ch ->
                    runCatching { repo.subscribeChannel(channel = ch, sinceEpochSec = since, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT) }
                }
            }
        }
    }

    private fun hydrateMediaPaths(rows: List<com.sixcy.randooomirc.ui.model.RircChatRow>): List<com.sixcy.randooomirc.ui.model.RircChatRow> {
        val uid = authStore?.getUid().orEmpty()
        val ctx = appContext
        return rows.map { row ->
            if (row is com.sixcy.randooomirc.ui.model.RircChatRow.Message) {
                val url = row.mediaUrl ?: row.content.takeIf { it.startsWith("rirc://media/") }
                if (url != null) {
                    val existingValid = row.mediaLocalPath?.takeIf { java.io.File(it).exists() }
                    val resolved = existingValid ?: run {
                        val parsed = RircMediaUrl.parse(url)
                        if (parsed != null) {
                            localMediaPaths[parsed.mediaId]?.takeIf { java.io.File(it).exists() }
                                ?: if (ctx != null && uid.isNotBlank()) RircMediaStore.resolveLocalPath(ctx, uid, parsed.mediaId) else null
                        } else null
                    }
                    row.copy(mediaUrl = url, mediaLocalPath = resolved)
                } else row
            } else row
        }
    }

    private fun schedulePersistDrafts() {
        draftPersistJob?.cancel()
        draftPersistJob = viewModelScope.launch {
            delay(300L)
            persistDraftsNow()
        }
    }

    private fun persistDraftsNow() {
        val store = authStore ?: return
        val uid = store.getUid() ?: return
        val state = _uiState.value
        val drafts = state.conversations.mapValues { it.value.draft }.toMutableMap()
        if (state.inputText.isNotEmpty()) drafts[state.activeTabId] = state.inputText
        store.saveDrafts(uid, drafts)
    }

    private fun persistOpenTabsAndState() {
        val store = authStore ?: return
        val uid = store.getUid() ?: return
        val state = _uiState.value
        val persistedTabs = state.tabs.map { tab ->
            val dm = tab.key as? com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage
            com.sixcy.randooomirc.auth.RircPersistedTab(
                id = tab.id,
                label = tab.label,
                type = tab.type.name,
                peerKey = dm?.peerKey.orEmpty(),
                isPubKey = dm?.isPubKey ?: false,
            )
        }
        store.saveOpenTabs(uid, persistedTabs)
        store.saveActiveTabId(uid, state.activeTabId)
    }

    private fun restoreNickPubKeyMap(uid: String) {
        val store = authStore ?: return
        val saved = store.loadNickPubKeyMap(uid)
        if (saved.isNotEmpty()) nickToPubKey.putAll(saved)
    }

    private fun restoreOpenTabsAndState(uid: String) {
        val store = authStore ?: return
        val savedTabs = store.loadOpenTabs(uid)
        val savedActiveId = store.loadActiveTabId(uid)
        val savedDrafts = store.loadDrafts(uid)
        if (savedTabs.isEmpty() && savedActiveId.isNullOrBlank() && savedDrafts.isEmpty()) return
        _uiState.update { state ->
            var tabs = state.tabs
            val conversations = state.conversations.toMutableMap()
            savedTabs.forEach { pt ->
                val type = runCatching { ChatTabType.valueOf(pt.type) }.getOrNull() ?: return@forEach
                val key = when (type) {
                    ChatTabType.STATUS -> com.sixcy.randooomirc.ui.model.RircTabKey.Status
                    ChatTabType.CHANNEL -> com.sixcy.randooomirc.ui.model.RircTabKey.Channel(pt.label.removePrefix("#"))
                    ChatTabType.DIRECT_MESSAGE -> {
                        val fallbackLabel = pt.label.removePrefix("DM ").trim()
                        if (pt.isPubKey && pt.peerKey.isNotBlank()) {
                            com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(pt.peerKey, fallbackLabel)
                        } else {
                            com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromTabId(pt.id, fallbackLabel)
                                ?: com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(pt.peerKey.ifBlank { fallbackLabel })
                        }
                    }
                }
                if (tabs.none { it.id == key.id }) {
                    tabs = tabs + ChatTab(key.id, pt.label, type, key = key)
                }
                if (!conversations.containsKey(key.id)) {
                    conversations[key.id] = com.sixcy.randooomirc.ui.model.RircConversationState(key = key)
                }
            }
            savedDrafts.forEach { (tabId, draft) ->
                val existing = conversations[tabId]
                if (existing != null) {
                    conversations[tabId] = existing.copy(draft = draft)
                }
            }
            val activeTab = tabs.firstOrNull { it.id == savedActiveId } ?: tabs.firstOrNull { it.id == state.activeTabId } ?: tabs.firstOrNull()
            val activeId = activeTab?.id ?: state.activeTabId
            val activeKey = activeTab?.key ?: state.activeTabKey
            val activeDraft = conversations[activeId]?.draft.orEmpty()
            state.copy(
                tabs = tabs,
                activeTabId = activeId,
                activeTabKey = activeKey,
                channelName = when (activeTab?.type) {
                    ChatTabType.CHANNEL -> activeTab.label
                    ChatTabType.STATUS -> "Status"
                    ChatTabType.DIRECT_MESSAGE -> activeTab.label
                    null -> state.channelName
                },
                inputText = activeDraft,
                conversations = conversations,
            )
        }
    }

    private fun restoreKnownProfiles(uid: String) {
        val store = authStore ?: return
        val repo = repository ?: return
        val known = store.loadKnownProfiles(uid)
        if (known.isEmpty()) return
        known.forEach { (pubkey, nick) ->
            repo.rememberDisplayName(pubkey, nick)
        }
    }

    private fun persistKnownProfiles(users: List<com.sixcy.randooomirc.ui.model.ChatUser>) {
        val store = authStore ?: return
        val uid = store.getUid() ?: return
        val existing = store.loadKnownProfiles(uid).toMutableMap()
        var changed = false
        users.forEach { user ->
            val pk = user.pubKey.trim().lowercase()
            val nick = user.nick.trim()
            if (pk.isBlank() || RircAuthStore.isPlaceholderDisplayName(nick)) return@forEach
            if (existing[pk] != nick) {
                existing[pk] = nick
                changed = true
            }
        }
        val myPk = _uiState.value.myPubKeyDisplay.trim().lowercase()
        val myNick = _uiState.value.myNick.trim()
        if (myPk.isNotBlank() && !RircAuthStore.isPlaceholderDisplayName(myNick) && existing[myPk] != myNick) {
            existing[myPk] = myNick
            changed = true
        }
        if (changed) store.saveKnownProfiles(uid, existing)
    }

    private fun loadLocalProfile(uid: String) {
        val store = authStore ?: return
        val (nick, loc, avatar) = store.loadProfile(uid)
        val notif = store.loadNotificationPrefs(uid)
        val (fontScale, emoteAnim) = store.loadUiPrefs(uid)
        _uiState.update {
            it.copy(
                myNick = nick.ifBlank { it.myNick },
                profileLocationInput = loc,
                profileAvatarPath = avatar,
                profileNickInput = nick.ifBlank { it.myNick },
                notifEnabled = notif.enabled,
                notifSoundEnabled = notif.soundEnabled,
                notifVibrateEnabled = notif.vibrateEnabled,
                notifCuyVibrateEnabled = notif.cuyVibrateEnabled,
                chatFontScale = fontScale,
                emoteAnimationsEnabled = emoteAnim,
                configuredRelays = configuredRelays(),
            )
        }
        refreshBlockedUsers()
    }

    fun onToggleNotifEnabled() = updateNotifPrefs { it.copy(notifEnabled = !it.notifEnabled) }
    fun onToggleNotifSound() = updateNotifPrefs { it.copy(notifSoundEnabled = !it.notifSoundEnabled) }
    fun onToggleNotifVibrate() = updateNotifPrefs { it.copy(notifVibrateEnabled = !it.notifVibrateEnabled) }
    fun onToggleNotifCuyVibrate() = updateNotifPrefs { it.copy(notifCuyVibrateEnabled = !it.notifCuyVibrateEnabled) }

    private fun updateNotifPrefs(transform: (RircUiState) -> RircUiState) {
        _uiState.update(transform)
        val uid = authStore?.getUid() ?: return
        val s = _uiState.value
        authStore?.saveNotificationPrefs(uid, s.notifEnabled, s.notifSoundEnabled, s.notifVibrateEnabled, s.notifCuyVibrateEnabled)
    }

    fun onToggleEmoteAnimations() {
        _uiState.update { it.copy(emoteAnimationsEnabled = !it.emoteAnimationsEnabled) }
        persistUiPrefs()
    }

    fun onSetChatFontScale(scale: Float) {
        _uiState.update { it.copy(chatFontScale = scale.coerceIn(0.85f, 1.4f)) }
        persistUiPrefs()
    }

    fun onRelayInputChange(value: String) {
        _uiState.update { it.copy(relayInputDraft = value) }
    }

    fun onAddRelay() {
        val raw = _uiState.value.relayInputDraft.trim()
        val url = when {
            raw.startsWith("wss://") || raw.startsWith("ws://") -> raw
            raw.isNotBlank() -> "wss://$raw"
            else -> ""
        }
        if (url.isBlank()) return
        val current = configuredRelays().toMutableList()
        if (url !in current) current.add(url)
        authStore?.saveRelays(current)
        _uiState.update { it.copy(configuredRelays = current, relayInputDraft = "", statusMessage = "Relay ditambahkan: $url") }
        reconnectRelays()
    }

    fun onRemoveRelay(url: String) {
        val current = configuredRelays().toMutableList()
        current.removeAll { it.equals(url, ignoreCase = true) }
        val finalList = if (current.isEmpty()) RircNostrDefaults.DEFAULT_RELAYS else current
        authStore?.saveRelays(finalList)
        _uiState.update { it.copy(configuredRelays = finalList, statusMessage = "Relay dihapus: $url") }
        reconnectRelays()
    }

    fun onResetRelays() {
        val defaults = RircNostrDefaults.DEFAULT_RELAYS
        authStore?.saveRelays(defaults)
        _uiState.update { it.copy(configuredRelays = defaults, relayInputDraft = "", statusMessage = "Relay direset ke default.") }
        reconnectRelays()
    }

    fun onTestRelays() {
        _uiState.update { it.copy(statusMessage = "Menguji koneksi relay...") }
        reconnectRelays()
    }

    private fun reconnectRelays() {
        val repo = repository ?: return
        val relays = configuredRelays()
        _uiState.update { it.copy(configuredRelays = relays, relayStatuses = relays.map { RelayStatusUi(RircServerAlias.displayFor(it), "Menyambungkan...") }) }
        viewModelScope.launch {
            runCatching {
                repo.disconnect()
                repo.connect(relays)
                val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
                val channels = _uiState.value.tabs.filter { it.type == ChatTabType.CHANNEL }.map { it.label.removePrefix("#").lowercase() }.distinct()
                channels.forEach { ch -> runCatching { repo.subscribeChannel(channel = ch, sinceEpochSec = since, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT) } }
                localSigner?.let { signer -> runCatching { repo.subscribeDirectMessages(signer.publicKeyHex, since) } }
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "Relay diperbarui.") }
            }.onFailure {
                _uiState.update { it.copy(statusMessage = "Gagal memperbarui relay.") }
            }
        }
    }

    fun onUnblockUser(pubKey: String) {
        val pk = pubKey.trim()
        if (pk.isBlank()) return
        _uiState.update { state ->
            state.copy(
                users = state.users.map { if (it.pubKey.equals(pk, ignoreCase = true)) it.copy(isBlockedByMe = false) else it },
                selectedProfileUser = state.selectedProfileUser?.let { if (it.pubKey.equals(pk, ignoreCase = true)) it.copy(isBlockedByMe = false) else it },
            )
        }
        viewModelScope.launch {
            repository?.unblockUser(pk)
            refreshBlockedUsers()
        }
    }

    fun refreshBlockedUsers() {
        val repo = repository ?: return
        val blocked = repo.blockedPubkeysSnapshot()
        val blockedUsers = _uiState.value.users.filter { it.pubKey.lowercase() in blocked || it.isBlockedByMe }
            .map { it.copy(isBlockedByMe = true) }
        // Tambahkan pubkey yang diblokir tapi belum ada di users
        val known = blockedUsers.map { it.pubKey.lowercase() }.toSet()
        val extras = blocked.filterNot { it.lowercase() in known }.map { pk ->
            com.sixcy.randooomirc.ui.model.ChatUser(pubKey = pk, nick = "Pengguna-${pk.takeLast(4)}", isBlockedByMe = true)
        }
        _uiState.update { it.copy(blockedUsers = (blockedUsers + extras).sortedBy { u -> u.nick.lowercase() }) }
    }

    private fun persistUiPrefs() {
        val uid = authStore?.getUid() ?: return
        val s = _uiState.value
        authStore?.saveUiPrefs(uid, s.chatFontScale, s.emoteAnimationsEnabled)
    }

    private fun publishProfileMetadataIfPossible(nick: String, location: String) {
        val repo = repository ?: return
        val signer = activeSigner() ?: return
        viewModelScope.launch {
            runCatching {
                val pubkey = signer.getPublicKeyHex()
                val safeNick = RircAuthStore.escapeJson(nick)
                val safeLocation = RircAuthStore.escapeJson(location)
                val content = """{"name":"$safeNick","about":"$safeLocation"}"""
                val unsigned = UnsignedNostrEvent(
                    pubkey = pubkey,
                    createdAt = System.currentTimeMillis() / 1000,
                    kind = NostrKinds.METADATA,
                    tags = emptyList(),
                    content = content,
                )
                val signed = signer.signUnsignedEvent(unsigned)
                repo.publish(signed)
            }
        }
    }

    private fun findUser(target: String): com.sixcy.randooomirc.ui.model.ChatUser? {
        return findUserExact(target) ?: run {
            val t = target.trim().removePrefix("@")
            if (t.isBlank()) null else com.sixcy.randooomirc.ui.model.ChatUser(pubKey = t, nick = t, role = com.sixcy.randooomirc.ui.model.UserRole.REGULAR)
        }
    }

    private fun findUserExact(target: String): com.sixcy.randooomirc.ui.model.ChatUser? {
        val t = target.trim().removePrefix("@")
        if (t.isBlank()) return null
        return _uiState.value.users.firstOrNull { it.nick.equals(t, ignoreCase = true) }
            ?: _uiState.value.users.firstOrNull { it.pubKey.equals(t, ignoreCase = true) || it.pubKey.startsWith(t, ignoreCase = true) }
    }

    private fun openOrCreateChannel(channel: String, announce: String) {
        val key = com.sixcy.randooomirc.ui.model.RircTabKey.Channel(channel)
        val tabId = key.id
        _uiState.update { state ->
            val tabs = if (state.tabs.any { it.id == tabId }) state.tabs else state.tabs + ChatTab(tabId, "#$channel", ChatTabType.CHANNEL, key = key)
            val conv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = key)
            val updatedTabs = tabs.map { if (it.id == tabId) it.copy(unreadCount = 0) else it }
            state.copy(
                tabs = updatedTabs,
                activeTabId = tabId,
                activeTabKey = key,
                channelName = "#$channel",
                inputText = "",
                conversations = state.conversations + (tabId to conv.copy(unreadCount = 0, draft = "")),
            )
        }
        persistJoinedChannelsFromState()
        persistOpenTabsAndState()
        appendSystem(announce)
        val repo = repository ?: return
        viewModelScope.launch {
            val since = (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
            runCatching { repo.subscribeChannel(channel = channel, sinceEpochSec = since, limit = RircNostrDefaults.MAX_TIMELINE_LIMIT) }
        }
    }

    private fun normalizePeerKey(target: String): String {
        return target.trim().removePrefix("@").lowercase()
    }

    private fun isHexPubKey(value: String): Boolean = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.isHexPubKey(value)

    private fun rememberNickPubKeyMapping(nick: String, pubKey: String) {
        val n = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.normalizeNick(nick)
        val pk = pubKey.trim().lowercase()
        if (n.isBlank() || !isHexPubKey(pk)) return
        val prev = nickToPubKey[n]
        if (prev == pk) return
        nickToPubKey[n] = pk
        authStore?.getUid()?.let { uid -> authStore.saveNickPubKeyMap(uid, nickToPubKey) }
        promoteDmRoom(nick = n, pubKeyHex = pk, label = nick.trim().removePrefix("@"))
    }

    private fun resolveDmKey(target: String, knownPubKey: String? = null, labelHint: String? = null): com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage? {
        val raw = target.trim().removePrefix("@")
        if (raw.isBlank()) return null
        val explicitPk = knownPubKey?.trim()?.lowercase()?.takeIf { isHexPubKey(it) }
            ?: raw.lowercase().takeIf { isHexPubKey(it) }
        if (explicitPk != null) {
            val label = labelHint?.trim().takeUnless { it.isNullOrBlank() }
                ?: nickToPubKey.entries.firstOrNull { it.value == explicitPk }?.key
                ?: raw.takeIf { !isHexPubKey(it) }
                ?: "Pengguna"
            return com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(explicitPk, label)
        }
        val nickNorm = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.normalizeNick(raw)
        val mapped = nickToPubKey[nickNorm]
        if (mapped != null && isHexPubKey(mapped)) {
            return com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(mapped, labelHint?.ifBlank { raw } ?: raw)
        }
        return com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(raw)
    }

    private fun promoteDmRoom(nick: String, pubKeyHex: String, label: String) {
        val nickKey = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(nick)
        val pkKey = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(pubKeyHex, label)
        if (nickKey.id == pkKey.id) return
        val repo = repository
        if (repo != null) viewModelScope.launch { runCatching { repo.promoteDirectMessageRoom(nick = nick, pubKeyHex = pubKeyHex) } }
        _uiState.update { state ->
            val nickConv = state.conversations[nickKey.id] ?: return@update state
            val pkConv = state.conversations[pkKey.id]
            val mergedRows = (pkConv?.rows.orEmpty() + nickConv.rows)
                .distinctBy { it.canonicalKey }
                .sortedBy { it.createdAtEpochSec }
            val mergedDraft = when {
                !pkConv?.draft.isNullOrEmpty() -> pkConv?.draft.orEmpty()
                else -> nickConv.draft
            }
            val mergedUnread = (pkConv?.unreadCount ?: 0) + nickConv.unreadCount
            val mergedReply = pkConv?.replyTo ?: nickConv.replyTo
            val newTabs = state.tabs
                .filterNot { it.id == nickKey.id }
                .let { tabs ->
                    if (tabs.any { it.id == pkKey.id }) tabs.map { t -> if (t.id == pkKey.id) t.copy(label = "DM $label", key = pkKey, unreadCount = mergedUnread) else t }
                    else tabs + ChatTab(pkKey.id, "DM $label", ChatTabType.DIRECT_MESSAGE, unreadCount = mergedUnread, key = pkKey)
                }
            val newConversations = state.conversations.toMutableMap()
            newConversations.remove(nickKey.id)
            newConversations[pkKey.id] = com.sixcy.randooomirc.ui.model.RircConversationState(
                key = pkKey,
                rows = mergedRows,
                draft = mergedDraft,
                unreadCount = if (state.activeTabId == pkKey.id || state.activeTabId == nickKey.id) 0 else mergedUnread,
                replyTo = mergedReply,
            )
            val activeTabId = if (state.activeTabId == nickKey.id) pkKey.id else state.activeTabId
            val activeKey = if (state.activeTabId == nickKey.id) pkKey else state.activeTabKey
            val activeConv = newConversations[activeTabId]
            state.copy(
                tabs = newTabs.map { t -> if (t.id == activeTabId) t.copy(unreadCount = 0) else t },
                activeTabId = activeTabId,
                activeTabKey = activeKey,
                channelName = if (activeKey is com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage) "DM ${activeKey.label}" else state.channelName,
                conversations = newConversations + (activeTabId to (activeConv?.copy(unreadCount = 0) ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = activeKey))),
            )
        }
        persistOpenTabsAndState()
    }

    private fun openDirectMessageTab(target: String, msg: String, knownPubKey: String? = null, labelHint: String? = null) {
        val key = resolveDmKey(target = target, knownPubKey = knownPubKey, labelHint = labelHint) ?: return
        val peer = key.peerKey
        val tabId = key.id
        val label = "DM ${key.label}"
        val now = System.currentTimeMillis() / 1000
        val localRow = if (msg.isBlank()) null else com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = "local:dm-$peer-${now}-${System.nanoTime()}",
            eventId = null,
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = _uiState.value.myNick,
            content = msg,
            isMine = true,
            isAction = false,
            replyTo = null,
        )
        _uiState.update { state ->
            val tabs = if (state.tabs.any { it.id == tabId }) state.tabs else state.tabs + ChatTab(tabId, label, ChatTabType.DIRECT_MESSAGE, key = key)
            val conv = state.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = key)
            // Jika repo aktif, repo.appendDirectMessage akan menjadi sumber row; hindari duplikat.
            val newRows = if (localRow != null && repository == null) conv.rows + localRow else conv.rows
            state.copy(
                tabs = tabs.map { if (it.id == tabId) it.copy(unreadCount = 0, label = label, key = key) else it },
                activeTabId = tabId,
                activeTabKey = key,
                channelName = label,
                inputText = "",
                conversations = state.conversations + (tabId to conv.copy(key = key, rows = newRows, unreadCount = 0, draft = "")),
            )
        }
        persistOpenTabsAndState()
        val repo = repository
        if (repo != null && msg.isNotBlank()) {
            viewModelScope.launch { repo.appendDirectMessage(peer, msg, isMine = true, senderNick = _uiState.value.myNick) }
        }
    }
    private fun handleInput(text: String) {
        val cmd = RircCommandParser.parse(text)
        val activeKey = _uiState.value.activeTabKey
        when (cmd?.name) {
            "me" -> {
                if (activeKey is com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage) {
                    appendDirectMessageLocal(activeKey.peer, cmd.rawArgs, isAction = true)
                } else {
                    appendLocalMessage(content = cmd.rawArgs, kind = ChatMessageKind.ACTION)
                }
            }
            "help" -> appendSystem(
                """Bantuan perintah rIRC:
/help - tampilkan bantuan ini.
/me <aksi> - kirim aksi (contoh: /me lagi ngopi).
/join <#channel> - masuk/buat tab channel (contoh: /join #indonesia).
/createchannel <nama> [topik] - buat/buka channel baru.
/msg <nick> <pesan> - kirim pesan pribadi (DM).
/whois <nick|pubkey> - lihat profil pengguna.
/profile - buka/edit profil kamu.
/setting - buka pengaturan.
Tip: ketik pesan biasa lalu kirim untuk ngobrol di room aktif."""
            )
            "whois" -> {
                val target = cmd.rawArgs.ifBlank { _uiState.value.myNick }
                val local = findUserExact(target)
                if (local != null) {
                    _uiState.update { it.copy(selectedProfileUser = local) }
                } else {
                    val hex = target.trim().lowercase()
                    val isHexPubkey = hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }
                    _uiState.update { it.copy(selectedProfileUser = com.sixcy.randooomirc.ui.model.ChatUser(pubKey = target, nick = target, location = "", verifiedLabel = if (isHexPubkey) "Mencari profil..." else "Profil lokal belum ditemukan")) }
                    if (isHexPubkey) {
                        val repo = repository
                        if (repo != null) {
                            viewModelScope.launch {
                                runCatching { repo.requestProfileMetadata(hex, sinceEpochSec = null) }
                            }
                        }
                    } else {
                        appendSystem("Profil $target: belum ditemukan di daftar lokal.")
                    }
                }
            }
            "join" -> {
                val channel = RircCommandParser.normalizeChannelName(cmd.args.firstOrNull() ?: "indonesia") ?: "indonesia"
                openOrCreateChannel(channel, announce = "Bergabung ke #$channel.")
            }
            "createchannel", "channel" -> {
                val channel = RircCommandParser.normalizeChannelName(cmd.args.firstOrNull().orEmpty())
                if (channel == null) {
                    appendSystem("Format: /createchannel <nama> [topik]")
                } else {
                    val topic = cmd.args.drop(1).joinToString(" ").trim()
                    openOrCreateChannel(channel, announce = if (topic.isBlank()) "Kanal #$channel dibuat/dibuka." else "Kanal #$channel dibuat/dibuka. Topik: $topic")
                }
            }
            "profile", "profil" -> openProfileEditor()
            "setting", "settings", "pengaturan" -> _uiState.update { it.copy(isSettingsOpen = true) }
            "msg" -> {
                val target = cmd.args.firstOrNull().orEmpty()
                val msg = cmd.args.drop(1).joinToString(" ").trim()
                if (target.isBlank() || msg.isBlank()) appendSystem("Format: /msg <nick> <pesan>")
                else openDirectMessageTab(target, msg)
            }
            null -> {
                if (activeKey is com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage) {
                    appendDirectMessageLocal(activeKey.peer, text, isAction = false)
                } else {
                    appendLocalMessage(content = text, kind = ChatMessageKind.MESSAGE)
                }
            }
            else -> appendSystem("Perintah tidak dikenal: /${cmd.name}. Ketik /help untuk bantuan.")
        }
    }

    private fun appendDirectMediaMessageLocal(peer: String, url: String, localPath: String) {
        val now = System.currentTimeMillis() / 1000
        val state = _uiState.value
        val row = com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = "local:dm-media-${peer}-${now}-${System.nanoTime()}",
            eventId = null,
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = state.myNick,
            content = url,
            isMine = true,
            isAction = false,
            replyTo = null,
            mediaUrl = url,
            mediaLocalPath = localPath,
        )
        val isPk = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.isHexPubKey(peer)
        val dmKey = if (isPk) com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(peer, peer.take(8))
            else com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(peer)
        val tabId = dmKey.id
        _uiState.update { st ->
            val conv = st.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = dmKey)
            val nextRows = if (repository == null) conv.rows + row else conv.rows
            st.copy(conversations = st.conversations + (tabId to conv.copy(rows = nextRows, unreadCount = 0, draft = "")))
        }
        val repo = repository
        if (repo != null) {
            viewModelScope.launch {
                repo.appendDirectMessage(
                    peerNick = peer,
                    content = url,
                    isMine = true,
                    senderNick = _uiState.value.myNick,
                    mediaUrl = url,
                    mediaLocalPath = localPath,
                )
            }
        }
    }
    private fun appendDirectMessageLocal(peer: String, content: String, isAction: Boolean) {
        val now = System.currentTimeMillis() / 1000
        val state = _uiState.value
        val isPk = com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.isHexPubKey(peer)
        val peerPubKey = when {
            isPk -> peer.lowercase()
            else -> nickToPubKey[com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.normalizeNick(peer)]
        }
        val dmKey = if (isPk) com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromPubKey(peer, peer.take(8))
            else com.sixcy.randooomirc.ui.model.RircTabKey.DirectMessage.fromNick(peer)
        val tabId = dmKey.id
        val row = com.sixcy.randooomirc.ui.model.RircChatRow.Message(
            canonicalKey = "local:dm-${peer}-${now}-${System.nanoTime()}",
            eventId = null,
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = state.myNick,
            content = content,
            isMine = true,
            isAction = isAction,
            replyTo = null,
        )
        _uiState.update { st ->
            val conv = st.conversations[tabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = dmKey)
            val nextRows = if (repository == null) conv.rows + row else conv.rows
            st.copy(conversations = st.conversations + (tabId to conv.copy(rows = nextRows, unreadCount = 0, draft = "")))
        }
        val repo = repository ?: return
        val signer = localSigner
        if (peerPubKey != null && signer != null) {
            viewModelScope.launch {
                runCatching {
                    val priv = signer.exportPrivateKeyHex()
                    val body = if (isAction) "/me $content" else content
                    val encrypted = com.sixcy.randooomirc.nostr.crypto.Nip04.encrypt(body, priv, peerPubKey)
                    val unsigned = UnsignedNostrEvent(
                        pubkey = signer.publicKeyHex,
                        createdAt = now,
                        kind = NostrKinds.DM_ENCRYPTED,
                        tags = listOf(listOf(NostrTags.PUBKEY, peerPubKey)),
                        content = encrypted,
                    )
                    val signed = signer.signUnsignedEvent(unsigned)
                    repo.publish(signed)
                    repo.appendDirectMessage(peerPubKey, body, isMine = true, senderNick = _uiState.value.myNick)
                }.onFailure {
                    // fallback lokal tetap ada
                    runCatching { repo.appendDirectMessage(peer, content, isMine = true, senderNick = _uiState.value.myNick) }
                }
            }
        } else {
            viewModelScope.launch { repo.appendDirectMessage(peer, content, isMine = true, senderNick = _uiState.value.myNick) }
        }
    }
    private fun appendLocalMessage(content: String, kind: ChatMessageKind) {
        val now = System.currentTimeMillis() / 1000
        val state = _uiState.value
        val localId = "local:${UUID.randomUUID()}"
        val activeReply = state.conversations[state.activeTabId]?.replyTo
        val message = ChatMessage(
            canonicalKey = localId,
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = state.myNick,
            content = content,
            kind = kind,
            isMine = true,
            replyTo = activeReply,
            senderPubKey = state.myPubKeyDisplay.takeIf { it.isNotBlank() },
            deliveryStatus = com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.PENDING,
        )

        val repo = repository
        val currentSigner = activeSigner()
        val targetChannel = (state.activeTabKey as? com.sixcy.randooomirc.ui.model.RircTabKey.Channel)?.channel
            ?: state.channelName.removePrefix("#").ifBlank { RircNostrDefaults.DEFAULT_CHANNEL }
        val targetTabId = com.sixcy.randooomirc.ui.model.RircTabKey.Channel(targetChannel).id
        if (activeReply != null) {
            _uiState.update { st ->
                val conv = st.conversations[st.activeTabId] ?: return@update st
                st.copy(conversations = st.conversations + (st.activeTabId to conv.copy(replyTo = null)))
            }
        }
        if (repo == null || currentSigner == null) {
            // Mode offline/lokal: tetap tampilkan di room aktif.
            val row = com.sixcy.randooomirc.ui.model.RircChatRow.Message(
                canonicalKey = localId,
                eventId = null,
                createdAtEpochSec = now,
                timeLabel = message.timeLabel,
                senderNick = message.senderNick,
                content = message.content,
                isMine = true,
                isAction = kind == ChatMessageKind.ACTION,
                replyTo = activeReply,
                senderPubKey = message.senderPubKey,
                deliveryStatus = com.sixcy.randooomirc.ui.model.MessageDeliveryStatus.FAILED,
            )
            _uiState.update { st ->
                val conv = st.conversations[targetTabId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = com.sixcy.randooomirc.ui.model.RircTabKey.Channel(targetChannel))
                st.copy(
                    messages = st.messages + message,
                    conversations = st.conversations + (targetTabId to conv.copy(rows = conv.rows + row)),
                )
            }
            if (repo != null && currentSigner == null) {
                appendSystem("Akun perangkat belum aktif untuk kirim ke server. Pesan ditampilkan lokal.")
            }
            return
        }

        viewModelScope.launch {
            repo.publishLocalOptimistic(
                localId = localId,
                authorNick = state.myNick,
                content = content,
                kind = kind,
                createdAtEpochSec = now,
                replyTo = activeReply,
                channel = targetChannel,
            )
            runCatching {
                val pubkey = currentSigner.getPublicKeyHex()
                val tags = buildList {
                    add(listOf(NostrTags.TOPIC, targetChannel))
                    val replyEventId = activeReply?.targetEventId
                    if (!replyEventId.isNullOrBlank()) {
                        add(listOf(NostrTags.EVENT, replyEventId, "", "reply"))
                        activeReply.targetPubKey?.takeIf { it.isNotBlank() }?.let { add(listOf(NostrTags.PUBKEY, it)) }
                    }
                }
                val unsigned = UnsignedNostrEvent(
                    pubkey = pubkey,
                    createdAt = now,
                    kind = NostrKinds.TEXT_NOTE,
                    tags = tags,
                    content = if (kind == ChatMessageKind.ACTION) "/me $content" else content,
                )
                val signed = currentSigner.signUnsignedEvent(unsigned)
                repo.publishSignedEvent(localId, signed)
            }.onFailure { e ->
                repo.markOptimisticFailed(localId)
                appendSystem(e.message?.takeIf { it.isNotBlank() } ?: "Pesan gagal dikirim. Coba lagi.")
            }
        }
    }

    private fun appendSystem(content: String) {
        val now = System.currentTimeMillis() / 1000
        val message = ChatMessage(
            canonicalKey = "sys-${now}-${content.hashCode()}-${System.nanoTime()}",
            createdAtEpochSec = now,
            timeLabel = formatTime(now),
            senderNick = "rIRC",
            content = content,
            kind = ChatMessageKind.SYSTEM,
        )
        val row = com.sixcy.randooomirc.ui.model.RircChatRow.System(
            canonicalKey = message.canonicalKey,
            createdAtEpochSec = now,
            timeLabel = message.timeLabel,
            content = content,
        )
        _uiState.update { state ->
            val statusId = "status"
            val conv = state.conversations[statusId] ?: com.sixcy.randooomirc.ui.model.RircConversationState(key = com.sixcy.randooomirc.ui.model.RircTabKey.Status)
            val unread = if (state.activeTabId == statusId) 0 else conv.unreadCount + 1
            val tabs = state.tabs.map { if (it.id == statusId) it.copy(unreadCount = unread) else it }
            state.copy(
                messages = state.messages + message,
                tabs = tabs,
                conversations = state.conversations + (statusId to conv.copy(rows = conv.rows + row, unreadCount = unread)),
            )
        }
        val repo = repository
        if (repo != null) {
            viewModelScope.launch { repo.appendStatusLog(content) }
        }
    }

    private fun messagesForTab(tabId: String, state: RircUiState): List<ChatMessage> {
        // Placeholder: implementasi nyata memfilter per channel/subscription ID.
        return state.messages
    }

    private fun formatTime(epochSec: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSec * 1000))
    }

    fun checkForAppUpdate(context: android.content.Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        val minIntervalMs = 6L * 60L * 60L * 1000L // 6 jam
        if (!force && !com.sixcy.randooomirc.update.RircUpdateChecker.shouldCheckNow(context, minIntervalMs)) {
            return
        }
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update { it.copy(isCheckingUpdate = true) }
        viewModelScope.launch {
            val current = com.sixcy.randooomirc.update.RircUpdateChecker.getCurrentVersionName(context)
            val info = com.sixcy.randooomirc.update.RircUpdateChecker.checkForUpdate(current)
            com.sixcy.randooomirc.update.RircUpdateChecker.markChecked(context)
            val dismissedVersion = context.getSharedPreferences("rirc_update_prefs", android.content.Context.MODE_PRIVATE)
                .getString("dismissed_version", "") ?: ""
            _uiState.update {
                it.copy(
                    isCheckingUpdate = false,
                    updateAvailable = info.hasUpdate,
                    updateLatestVersion = info.latestVersionName,
                    updateNotes = info.releaseNotes.take(800),
                    updateReleaseUrl = info.releaseUrl,
                    updateSha256 = info.apkSha256.orEmpty(),
                    updateDismissedTag = dismissedVersion,
                )
            }
            when {
                info.hasUpdate && info.latestVersionName.isNotBlank() && dismissedVersion != info.latestVersionName -> {
                    appendSystem("Pembaruan rIRC tersedia: v${info.latestVersionName}. Buka Pengaturan > Pembaruan aplikasi untuk lihat detail.")
                }
                info.checkError != null && force -> {
                    appendSystem("Cek pembaruan gagal: ${info.checkError}")
                }
                !info.hasUpdate && info.checkError == null && force -> {
                    appendSystem("Aplikasi sudah versi terbaru (v$current).")
                }
            }
        }
    }

    fun dismissAppUpdate(context: android.content.Context) {
        val version = _uiState.value.updateLatestVersion
        val prefs = context.getSharedPreferences("rirc_update_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("dismissed_version", version).apply()
        _uiState.update { it.copy(updateDismissedTag = version) }
    }

    fun openAppUpdateRelease(context: android.content.Context) {
        val url = _uiState.value.updateReleaseUrl.ifBlank { com.sixcy.randooomirc.update.RircUpdateChecker.RELEASES_PAGE }
        runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            appendSystem("Tidak bisa membuka halaman rilis. Coba lagi nanti.")
        }
    }
    companion object {
        fun createInitialState(): RircUiState {
            val tabs = listOf(
                ChatTab("status", "Status", ChatTabType.STATUS, key = com.sixcy.randooomirc.ui.model.RircTabKey.Status),
                ChatTab(com.sixcy.randooomirc.ui.model.RircTabKey.Channel("indonesia").id, "#indonesia", ChatTabType.CHANNEL, key = com.sixcy.randooomirc.ui.model.RircTabKey.Channel("indonesia")),
            )
            val conversations = tabs.associate { tab ->
                tab.id to com.sixcy.randooomirc.ui.model.RircConversationState(
                    key = tab.key,
                    unreadCount = tab.unreadCount,
                )
            }
            val indonesiaId = com.sixcy.randooomirc.ui.model.RircTabKey.Channel("indonesia").id
            return RircUiState(
                channelName = "#${RircNostrDefaults.DEFAULT_CHANNEL}",
                activeRelayLabel = "Server Obrolan",
                connectionState = ConnectionState.DISCONNECTED,
                myNick = "tamu",
                activeTabId = indonesiaId,
                activeTabKey = com.sixcy.randooomirc.ui.model.RircTabKey.Channel("indonesia"),
                tabs = tabs,
                conversations = conversations,
                users = emptyList(),
                messages = emptyList(),
                isDemoMode = false,
                signerMode = "Lokal",
            )
        }
    }
}