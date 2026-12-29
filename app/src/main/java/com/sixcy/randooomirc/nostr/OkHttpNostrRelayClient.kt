package com.sixcy.randooomirc.nostr

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class RelayStats(
    val eventCount: Int = 0,
    val eoseCount: Int = 0,
    val okCount: Int = 0,
    val closedCount: Int = 0,
    val noticeCount: Int = 0,
)

class OkHttpNostrRelayClient(
    private val okHttpClient: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
    private val random: Random = Random.Default,
) : NostrRelayClient {

    private val _incomingMessages = MutableSharedFlow<RelayMessage>(extraBufferCapacity = 256)
    override val incomingMessages: Flow<RelayMessage> = _incomingMessages.asSharedFlow()

    private val _connectionStates = MutableStateFlow<Map<String, RelayConnectionState>>(emptyMap())
    override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = _connectionStates.asStateFlow()

    private val _stats = MutableStateFlow(RelayStats())
    val stats: StateFlow<RelayStats> = _stats.asStateFlow()

    private val _lastErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val lastErrors: StateFlow<Map<String, String>> = _lastErrors.asStateFlow()

    private val sockets = ConcurrentHashMap<String, WebSocket>()
    private val relayJobs = ConcurrentHashMap<String, Job>()
    private val activeSubscriptions = ConcurrentHashMap<String, List<NostrFilter>>()
    private val pendingPublishes = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val manuallyClosed = AtomicBoolean(false)
    private val subscriptionLock = Mutex()
    private val reconnectRequested = AtomicBoolean(false)
    private val generation = AtomicLong(0L)

    override suspend fun connect(relays: List<String>) {
        manuallyClosed.set(false)
        relays.distinct().forEach { relayUrl ->
            if (relayJobs.containsKey(relayUrl)) return@forEach
            updateState(relayUrl, RelayConnectionState.DISCONNECTED)
            val job = scope.launch {
                runRelayLoop(relayUrl)
            }
            relayJobs[relayUrl] = job
        }
    }

    override suspend fun disconnect() {
        manuallyClosed.set(true)
        generation.incrementAndGet()
        relayJobs.keys.toList().forEach { url ->
            relayJobs.remove(url)?.cancel()
            sockets.remove(url)?.close(1000, "client disconnect")
            updateState(url, RelayConnectionState.DISCONNECTED)
        }
        _connectionStates.value = emptyMap()
        _lastErrors.value = emptyMap()
    }

    /**
     * Dipanggil saat app kembali foreground / jaringan tersedia.
     * Mereset backoff dengan memberi sinyal reconnect; tidak membuat socket baru jika loop sudah aktif.
     */
    fun requestReconnect() {
        if (manuallyClosed.get()) return
        reconnectRequested.set(true)
    }

    override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) {
        val normalized = filters.map { normalizeFilter(it) }
        subscriptionLock.withLock {
            activeSubscriptions[subscriptionId] = normalized
        }
        val payload = buildReqMessage(subscriptionId, normalized)
        var sent = false
        sockets.values.forEach { ws ->
            val ok = runCatching { ws.send(payload) }.getOrDefault(false)
            if (ok) sent = true
        }
        if (!sent) requestReconnect()
    }

    override suspend fun closeSubscription(subscriptionId: String) {
        subscriptionLock.withLock {
            activeSubscriptions.remove(subscriptionId)
        }
        val payload = buildJsonArray {
            add("CLOSE")
            add(subscriptionId)
        }.toString()
        sockets.values.forEach { ws -> ws.send(payload) }
    }

    override suspend fun publish(event: NostrEvent) {
        val payload = buildJsonArray {
            add("EVENT")
            add(json.encodeToJsonElement(NostrEvent.serializer(), event))
        }.toString()
        var sent = false
        sockets.values.forEach { ws ->
            val ok = runCatching { ws.send(payload) }.getOrDefault(false)
            if (ok) sent = true
        }
        if (!sent) {
            // Antrikan agar tidak hilang saat relay belum siap; kirim ulang saat socket terbuka.
            pendingPublishes.add(payload)
            while (pendingPublishes.size > 200) pendingPublishes.removeAt(0)
            requestReconnect()
        }
    }

    fun close() {
        manuallyClosed.set(true)
        scope.cancel()
        sockets.values.forEach { runCatching { it.close(1000, "shutdown") } }
        sockets.clear()
    }

    private suspend fun runRelayLoop(relayUrl: String) {
        var attempt = 0
        while (!manuallyClosed.get()) {
            updateState(relayUrl, RelayConnectionState.CONNECTING)
            val connected = connectOnce(relayUrl)
            if (manuallyClosed.get()) break
            updateState(relayUrl, RelayConnectionState.DISCONNECTED)
            sockets.remove(relayUrl)
            if (connected) {
                attempt = 0
            } else {
                attempt += 1
            }
            val backoffMs = computeBackoffMs(attempt.coerceAtLeast(1))
            // Tunggu backoff, tapi bisa diputus lebih awal saat ada sinyal reconnect (foreground/jaringan kembali).
            val wake = waitForBackoffOrReconnect(backoffMs)
            if (wake) {
                attempt = 0 // reset backoff saat diminta resume manual
            }
        }
    }

    private suspend fun waitForBackoffOrReconnect(backoffMs: Long): Boolean {
        val step = 100L
        var elapsed = 0L
        while (elapsed < backoffMs && !manuallyClosed.get()) {
            // Cek sinyal non-blocking dengan polling ringan (hindari storm; loop relay tetap single-flight).
            val signaled = reconnectRequested.getAndSet(false)
            if (signaled) return true
            val sleep = min(step, backoffMs - elapsed)
            delay(sleep)
            elapsed += sleep
        }
        return false
    }

    private suspend fun connectOnce(relayUrl: String): Boolean {
        val myGeneration = generation.get()
        val openResult = MutableStateFlow<Boolean?>(null)
        val closeSignal = MutableStateFlow(false)
        val request = Request.Builder().url(relayUrl).build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (manuallyClosed.get() || myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
                updateState(relayUrl, RelayConnectionState.CONNECTED)
                setLastError(relayUrl, "")
                openResult.value = true
                scope.launch {
                    resendSubscriptions(webSocket, relayUrl, myGeneration)
                    flushPendingPublishes(webSocket, relayUrl, myGeneration)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (manuallyClosed.get() || myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
                val msg = parseRelayMessage(text) ?: return
                when (msg) {
                    is RelayMessage.Event -> _stats.update { it.copy(eventCount = it.eventCount + 1) }
                    is RelayMessage.Eose -> _stats.update { it.copy(eoseCount = it.eoseCount + 1) }
                    is RelayMessage.Ok -> _stats.update { it.copy(okCount = it.okCount + 1) }
                    is RelayMessage.Closed -> _stats.update { it.copy(closedCount = it.closedCount + 1) }
                    is RelayMessage.Notice -> {
                        _stats.update { it.copy(noticeCount = it.noticeCount + 1) }
                        setLastError(relayUrl, sanitizeReason(msg.message))
                    }
                    is RelayMessage.Unknown -> Unit
                }
                _incomingMessages.tryEmit(msg)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (isCurrentSocket(relayUrl, webSocket)) {
                    webSocket.close(code, reason)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
                setLastError(relayUrl, "Terputus (${code})")
                closeSignal.value = true
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
                setLastError(relayUrl, sanitizeReason(t.message ?: "Gagal koneksi"))
                if (openResult.value == null) openResult.value = false
                closeSignal.value = true
            }
        }

        val ws = okHttpClient.newWebSocket(request, listener)
        sockets[relayUrl] = ws

        // Tunggu sampai open/fail awal, lalu tunggu sampai closed/failure.
        while (openResult.value == null && !closeSignal.value && !manuallyClosed.get() && myGeneration == generation.get()) {
            delay(50)
        }
        val opened = openResult.value == true
        while (!closeSignal.value && !manuallyClosed.get() && myGeneration == generation.get()) {
            delay(100)
        }
        if (isCurrentSocket(relayUrl, ws)) {
            runCatching { ws.cancel() }
            sockets.remove(relayUrl, ws)
        }
        return opened
    }

    private fun isCurrentSocket(relayUrl: String, webSocket: WebSocket): Boolean {
        return sockets[relayUrl] === webSocket
    }

    private suspend fun resendSubscriptions(webSocket: WebSocket, relayUrl: String, myGeneration: Long) {
        val snapshot = subscriptionLock.withLock { activeSubscriptions.toMap() }
        snapshot.forEach { (subId, filters) ->
            if (manuallyClosed.get() || myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
            val normalized = filters.map { normalizeFilter(it, refreshSince = true) }
            runCatching { webSocket.send(buildReqMessage(subId, normalized)) }
        }
    }

    private fun flushPendingPublishes(webSocket: WebSocket, relayUrl: String, myGeneration: Long) {
        if (pendingPublishes.isEmpty()) return
        val copy = pendingPublishes.toList()
        for (msg in copy) {
            if (manuallyClosed.get() || myGeneration != generation.get() || !isCurrentSocket(relayUrl, webSocket)) return
            val ok = runCatching { webSocket.send(msg) }.getOrDefault(false)
            if (ok) pendingPublishes.remove(msg)
        }
    }

    private fun normalizeFilter(filter: NostrFilter, refreshSince: Boolean = false): NostrFilter {
        val safeLimit = (filter.limit ?: RircNostrDefaults.MAX_TIMELINE_LIMIT)
            .coerceIn(1, RircNostrDefaults.MAX_TIMELINE_LIMIT)
        val safeSince = when {
            refreshSince && filter.since != null -> (System.currentTimeMillis() / 1000) - RircNostrDefaults.DEFAULT_SINCE_SECONDS
            filter.since != null -> filter.since
            else -> null
        }
        return filter.copy(limit = safeLimit, since = safeSince)
    }

    private fun buildReqMessage(subscriptionId: String, filters: List<NostrFilter>): String {
        return buildJsonArray {
            add("REQ")
            add(subscriptionId)
            filters.forEach { filter ->
                add(json.encodeToJsonElement(NostrFilter.serializer(), filter))
            }
        }.toString()
    }

    private fun parseRelayMessage(raw: String): RelayMessage? {
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return RelayMessage.Unknown(raw)
        val arr = element as? JsonArray ?: return RelayMessage.Unknown(raw)
        if (arr.isEmpty()) return RelayMessage.Unknown(raw)
        val type = arr.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return RelayMessage.Unknown(raw)
        return when (type) {
            "EVENT" -> {
                val subId = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: return RelayMessage.Unknown(raw)
                val eventObj = arr.getOrNull(2) as? JsonObject ?: return RelayMessage.Unknown(raw)
                val event = runCatching { json.decodeFromJsonElement(NostrEvent.serializer(), eventObj) }.getOrNull()
                    ?: return RelayMessage.Unknown(raw)
                RelayMessage.Event(subId, event)
            }
            "EOSE" -> {
                val subId = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: return RelayMessage.Unknown(raw)
                RelayMessage.Eose(subId)
            }
            "OK" -> {
                val eventId = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: return RelayMessage.Unknown(raw)
                val accepted = arr.getOrNull(2)?.jsonPrimitive?.booleanOrNull ?: false
                val message = arr.getOrNull(3)?.jsonPrimitive?.contentOrNull.orEmpty()
                RelayMessage.Ok(eventId, accepted, message)
            }
            "NOTICE" -> {
                val message = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty()
                RelayMessage.Notice(message)
            }
            "CLOSED" -> {
                val subId = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: return RelayMessage.Unknown(raw)
                val message = arr.getOrNull(2)?.jsonPrimitive?.contentOrNull.orEmpty()
                RelayMessage.Closed(subId, message)
            }
            else -> RelayMessage.Unknown(raw)
        }
    }

    private fun setLastError(relayUrl: String, reason: String) {
        val short = sanitizeReason(reason)
        _lastErrors.update { it + (relayUrl to short) }
    }

    private fun sanitizeReason(reason: String): String {
        val raw = reason.replace(Regex("\\s+"), " ").trim()
        val lower = raw.lowercase()
        return when {
            raw.isBlank() -> ""
            lower.startsWith("terputus") || lower == "koneksi ditutup" || lower.contains("closed") -> "Koneksi ditutup"
            lower.contains("failed to connect") || lower.contains("unable to resolve") ||
                lower.contains("timeout") || lower.contains("timed out") ||
                lower.contains("socket") || lower.contains("refused") ||
                lower.contains("unreachable") || lower.contains("econn") ||
                lower.contains("enet") || lower.contains("ehost") ||
                lower.contains("reset") || lower.contains("gagal koneksi") ||
                lower.contains("gagal terhubung") -> "Gagal terhubung"
            lower.contains("401") || lower.contains("403") || lower.contains("unauthor") || lower.contains("auth") -> "Akses ditolak"
            else -> "Gangguan koneksi"
        }
    }

    private fun updateState(relayUrl: String, state: RelayConnectionState) {
        _connectionStates.value = _connectionStates.value + (relayUrl to state)
    }

    private fun computeBackoffMs(attempt: Int): Long {
        // Backoff cepat agar reconnect tidak terasa "delay", tapi tetap dibatasi.
        val base = 500L
        val max = 10_000L
        val exp = min(attempt.coerceAtLeast(1), 5)
        val raw = min(max, base * (1L shl (exp - 1)))
        val jitter = random.nextLong(0L, 250L)
        return raw + jitter
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // WebSocket stream
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

