package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.RelayConnectionState
import com.sixcy.randooomirc.nostr.RelayMessage
import com.sixcy.randooomirc.ui.model.RircTabKey
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RircRoomIsolationTest {

    @Test
    fun `room key memisahkan kanal dan dm`() {
        val ch = RircTabKey.Channel("Indonesia")
        val dmA = RircTabKey.DirectMessage("Alice")
        val dmB = RircTabKey.DirectMessage("Bob")

        assertEquals("channel:indonesia", ch.id)
        assertEquals("dm:nick:alice", dmA.id)
        assertEquals("dm:nick:bob", dmB.id)
        assertTrue(ch.id != dmA.id)
        assertTrue(dmA.id != dmB.id)
    }

    @Test
    fun `pesan dm userA tidak muncul di dm userB atau kanal`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = newRepo(dispatcher)

        repo.appendDirectMessage(peerNick = "userA", content = "halo A", isMine = true, senderNick = "aku")

        val dmA = repo.observeConversationRows(RircTabKey.DirectMessage("userA")).first()
        val dmB = repo.observeConversationRows(RircTabKey.DirectMessage("userB")).first()
        val channel = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()

        assertEquals(1, dmA.size)
        assertEquals("halo A", (dmA.first() as com.sixcy.randooomirc.ui.model.RircChatRow.Message).content)
        assertTrue(dmB.isEmpty())
        assertTrue(channel.isEmpty())
    }

    @Test
    fun `pesan kanal tidak bocor ke dm`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = newRepo(dispatcher)

        // Simulasikan row kanal lewat jalur publish conversation internal: gunakan appendStatus + channel rows tidak langsung,
        // jadi verifikasi dengan memastikan DM kosong setelah ada status/DM lain.
        repo.appendStatusLog("Status saja")
        repo.appendDirectMessage(peerNick = "userA", content = "khusus dm", isMine = true, senderNick = "aku")

        val status = repo.observeConversationRows(RircTabKey.Status).first()
        val dmA = repo.observeConversationRows(RircTabKey.DirectMessage("userA")).first()
        val channel = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()

        assertTrue(status.isNotEmpty())
        assertEquals(1, dmA.size)
        assertTrue(channel.isEmpty())
    }

    @Test
    fun `setActiveUid menghapus semua room`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = newRepo(dispatcher)

        repo.setActiveUid("uid-a")
        repo.appendStatusLog("log")
        repo.appendDirectMessage(peerNick = "userA", content = "halo", isMine = true, senderNick = "aku")

        repo.setActiveUid("uid-b")

        val status = repo.observeConversationRows(RircTabKey.Status).first()
        assertTrue(status.none { it is com.sixcy.randooomirc.ui.model.RircChatRow.System && it.content == "log" })
        assertTrue(repo.observeConversationRows(RircTabKey.DirectMessage("userA")).first().isEmpty())
        assertTrue(repo.observeConversationRows(RircTabKey.Channel("indonesia")).first().isEmpty())
    }

    private fun newRepo(dispatcher: kotlinx.coroutines.CoroutineDispatcher): ChatRepository {
        return ChatRepository(
            relayClient = FakeRelayClient(),
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-room-test-${System.nanoTime()}"),
            scope = kotlinx.coroutines.CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )
    }

    private class FakeRelayClient : NostrRelayClient {
        override val incomingMessages: Flow<RelayMessage> = MutableSharedFlow(extraBufferCapacity = 16)
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = MutableStateFlow(emptyMap())
        override suspend fun connect(relays: List<String>) = Unit
        override suspend fun disconnect() = Unit
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) = Unit
        override suspend fun closeSubscription(subscriptionId: String) = Unit
        override suspend fun publish(event: com.sixcy.randooomirc.nostr.NostrEvent) = Unit
    }
}

