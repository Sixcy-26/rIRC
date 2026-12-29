package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.data.RircLocalChatStore
import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.NostrTags
import com.sixcy.randooomirc.nostr.RelayConnectionState
import com.sixcy.randooomirc.nostr.RelayMessage
import com.sixcy.randooomirc.ui.model.ChatMessageKind
import com.sixcy.randooomirc.ui.model.MessageDeliveryStatus
import com.sixcy.randooomirc.ui.model.RircChatRow
import com.sixcy.randooomirc.ui.model.RircTabKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RircMessageActionsTest {

    @Test
    fun `status pengiriman pesan berubah PENDING ke SENT saat OK dan FAILED saat gagal`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val relay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = relay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = tempDir("media"),
            scope = scope,
            ioDispatcher = dispatcher,
        )
        repo.start()
        val myPk = "a".repeat(64)
        repo.setActiveUid(myPk)
        repo.setOwnIdentity(myPk, "Sixcy")

        // 1. Optimistic pending
        repo.publishLocalOptimistic(
            localId = "local:1",
            authorNick = "Sixcy",
            content = "Halo",
            kind = ChatMessageKind.MESSAGE,
            createdAtEpochSec = 1_700_000_000L,
            channel = "indonesia",
        )
        assertEquals(MessageDeliveryStatus.PENDING, repo.observeMessages("indonesia").first().first().deliveryStatus)

        // 2. Signed event submitted -> still PENDING until OK
        val signed = validEvent(
            author = myPk,
            createdAt = 1_700_000_000L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            content = "Halo",
        )
        repo.publishSignedEvent("local:1", signed)
        assertEquals(MessageDeliveryStatus.PENDING, repo.observeMessages("indonesia").first().first().deliveryStatus)

        // 3. Relay accepts -> SENT
        relay.incoming.emit(RelayMessage.Ok(signed.id, accepted = true, message = ""))
        advanceUntilIdle()
        assertEquals(MessageDeliveryStatus.SENT, repo.observeMessages("indonesia").first().first().deliveryStatus)

        // 4. Another local message fails -> FAILED
        repo.publishLocalOptimistic(
            localId = "local:2",
            authorNick = "Sixcy",
            content = "Gagal",
            kind = ChatMessageKind.MESSAGE,
            createdAtEpochSec = 1_700_000_010L,
            channel = "indonesia",
        )
        repo.markOptimisticFailed("local:2")
        val failedMsg = repo.observeMessages("indonesia").first().first { it.canonicalKey == "local:2" }
        assertEquals(MessageDeliveryStatus.FAILED, failedMsg.deliveryStatus)
    }

    @Test
    fun `reaksi lokal dan delete persisten setelah buka ulang repository`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val storeDir = tempDir("chat_state")
        val mediaDir = tempDir("media")
        val myPk = "c".repeat(64)
        val otherPk = "d".repeat(64)

        val relay1 = FakeRelayClient()
        val repo1 = ChatRepository(
            relayClient = relay1,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = mediaDir,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            localStore = RircLocalChatStore(storeDir),
        )
        repo1.start()
        repo1.setActiveUid(myPk)
        repo1.setOwnIdentity(myPk, "Rani")

        val note1 = validEvent(
            author = otherPk,
            createdAt = 1_700_000_050L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            content = "Pesan pertama",
        )
        val noteToDelete = validEvent(
            author = myPk,
            createdAt = 1_700_000_060L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            content = "Pesan dihapus",
        )
        relay1.incoming.emit(RelayMessage.Event("sub", note1))
        relay1.incoming.emit(RelayMessage.Event("sub", noteToDelete))
        advanceUntilIdle()

        val heart = String(Character.toChars(0x2764)) + String(Character.toChars(0xFE0F))
        repo1.addLocalReaction(note1.id, heart)
        repo1.deleteLocalMessage(noteToDelete.id)
        advanceUntilIdle()
        repo1.flushPersistence()

        // Reload fresh repository
        val repo2 = ChatRepository(
            relayClient = FakeRelayClient(),
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = mediaDir,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            localStore = RircLocalChatStore(storeDir),
        )
        repo2.start()
        repo2.setOwnIdentity(myPk, "Rani")
        repo2.setActiveUid(myPk)
        advanceUntilIdle()

        val rows = repo2.observeConversationRows(RircTabKey.Channel("indonesia")).first()
            .filterIsInstance<RircChatRow.Message>()
        assertEquals(1, rows.size)
        assertEquals(note1.id, rows.first().eventId)
        assertEquals(1, rows.first().reactions[heart])
    }

    @Test
    fun `extractReplyPreview menyimpan targetEventId dan targetPubKey untuk balasan NIP-10`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val relay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = relay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = tempDir("media"),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
        )
        repo.start()
        val alicePk = "1".repeat(64)
        val bobPk = "2".repeat(64)
        repo.setActiveUid(bobPk)

        val original = validEvent(
            author = alicePk,
            createdAt = 1_700_000_010L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            content = "Pesan asli",
        )
        val reply = validEvent(
            author = bobPk,
            createdAt = 1_700_000_020L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(
                listOf(NostrTags.TOPIC, "indonesia"),
                listOf(NostrTags.EVENT, original.id, "", "reply"),
                listOf(NostrTags.PUBKEY, alicePk),
            ),
            content = "Siap!",
        )
        relay.incoming.emit(RelayMessage.Event("sub", original))
        relay.incoming.emit(RelayMessage.Event("sub", reply))
        advanceUntilIdle()

        val replyMsg = repo.observeMessages("indonesia").first().first { it.eventId == reply.id }
        assertEquals(original.id, replyMsg.replyTo?.targetEventId)
        assertEquals(alicePk, replyMsg.replyTo?.targetPubKey)
        assertEquals("Pesan asli", replyMsg.replyTo?.message)
        assertTrue(replyMsg.replyTo != null)
    }

    private fun validEvent(
        author: String,
        createdAt: Long,
        kind: Int,
        tags: List<List<String>>,
        content: String,
    ): NostrEvent {
        val base = NostrEvent(
            id = "",
            pubkey = author,
            createdAt = createdAt,
            kind = kind,
            tags = tags,
            content = content,
            sig = "f".repeat(128),
        )
        return base.copy(id = NostrEventValidator.computeEventId(base))
    }

    private fun tempDir(prefix: String): File =
        File(System.getProperty("java.io.tmpdir"), "rirc-$prefix-${System.nanoTime()}").apply { mkdirs() }

    private class FakeRelayClient : NostrRelayClient {
        val incoming = MutableSharedFlow<RelayMessage>(extraBufferCapacity = 64)
        override val incomingMessages: Flow<RelayMessage> = incoming
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = MutableStateFlow(emptyMap())
        override suspend fun connect(relays: List<String>) = Unit
        override suspend fun disconnect() = Unit
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) = Unit
        override suspend fun closeSubscription(subscriptionId: String) = Unit
        override suspend fun publish(event: NostrEvent) = Unit
    }
}
