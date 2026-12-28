package com.sixcy.randooomirc.nostr

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class RelayConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

/**
 * Kontrak client relay multi-relay.
 * Implementasi nyata memakai OkHttp WebSocket.
 * Subscription harus memakai `since`/`limit` untuk menjaga performa.
 */
interface NostrRelayClient {
    val incomingMessages: Flow<RelayMessage>
    val connectionStates: StateFlow<Map<String, RelayConnectionState>>

    suspend fun connect(relays: List<String>)
    suspend fun disconnect()
    suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>)
    suspend fun closeSubscription(subscriptionId: String)
    suspend fun publish(event: NostrEvent)
}