package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RircDmKeyPromotionTest {

    @Test
    fun `dua user nick sama tapi pubkey beda punya room dm berbeda`() {
        val pkA = "a".repeat(64)
        val pkB = "b".repeat(64)
        val dmA = RircTabKey.DirectMessage.fromPubKey(pkA, "rina")
        val dmB = RircTabKey.DirectMessage.fromPubKey(pkB, "rina")

        assertNotEquals(dmA.id, dmB.id)
        assertEquals("dm:pk:$pkA", dmA.id)
        assertEquals("dm:pk:$pkB", dmB.id)
        assertEquals("rina", dmA.label)
        assertEquals("rina", dmB.label)
    }

    @Test
    fun `promosi dm nick ke pubkey menggabungkan rows tanpa duplikat`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = newRepo(dispatcher)
        val pk = "c".repeat(64)

        repo.appendDirectMessage(peerNick = "rina", content = "dari nick", isMine = false, senderNick = "rina")
        // Simulasikan pesan yang sudah masuk ke key pubkey (mis. setelah promote sebagian)
        repo.appendDirectMessage(peerNick = pk, content = "dari pk", isMine = false, senderNick = "rina")

        repo.promoteDirectMessageRoom(nick = "rina", pubKeyHex = pk)

        val nickRows = repo.observeConversationRows(RircTabKey.DirectMessage.fromNick("rina")).first()
        val pkRows = repo.observeConversationRows(RircTabKey.DirectMessage.fromPubKey(pk, "rina")).first()

        assertTrue(nickRows.isEmpty())
        assertEquals(2, pkRows.size)
        assertEquals(setOf("dari nick", "dari pk"), pkRows.map { (it as com.sixcy.randooomirc.ui.model.RircChatRow.Message).content }.toSet())
    }

    @Test
    fun `setActiveUid membersihkan room dm yang sudah dipromosikan`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = newRepo(dispatcher)
        val pk = "d".repeat(64)

        repo.setActiveUid("uid-a")
        repo.appendDirectMessage(peerNick = "rina", content = "halo", isMine = true, senderNick = "aku")
        repo.promoteDirectMessageRoom(nick = "rina", pubKeyHex = pk)
        assertTrue(repo.observeConversationRows(RircTabKey.DirectMessage.fromPubKey(pk, "rina")).first().isNotEmpty())

        repo.setActiveUid("uid-b")

        val status = repo.observeConversationRows(RircTabKey.Status).first()
        assertTrue(status.none { it is com.sixcy.randooomirc.ui.model.RircChatRow.Message && it.content == "halo" })
        assertTrue(repo.observeConversationRows(RircTabKey.DirectMessage.fromPubKey(pk, "rina")).first().isEmpty())
        assertTrue(repo.observeConversationRows(RircTabKey.DirectMessage.fromNick("rina")).first().isEmpty())
    }

    private fun newRepo(dispatcher: kotlinx.coroutines.CoroutineDispatcher): ChatRepository {
        return ChatRepository(
            relayClient = FakeRelayClient(),
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-dm-promote-${System.nanoTime()}"),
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

