package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.NostrTags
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
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatRepositoryTest {

    @Test
    fun `event duplikat dengan id sama tidak ditampilkan dua kali`() = runTest {
        val harness = createHarness()
        val event = harness.validEvent(
            idSeed = "evt-dup",
            author = "a".repeat(64),
            kind = NostrKinds.TEXT_NOTE,
            content = "halo",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )

        harness.incoming.emit(RelayMessage.Event("sub", event))
        harness.incoming.emit(RelayMessage.Event("sub", event))
        advanceUntilIdle()

        val messages = harness.repository.observeMessages("indonesia").first()
        assertEquals(1, messages.size)
        assertEquals("halo", messages.first().content)
    }

    @Test
    fun `kind 5 tombstone menghapus target saat event asli datang belakangan`() = runTest {
        val harness = createHarness()
        val author = "b".repeat(64)
        val target = harness.validEvent(
            idSeed = "evt-target",
            author = author,
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan akan dihapus",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        val delete = harness.validEvent(
            idSeed = "evt-delete",
            author = author,
            kind = NostrKinds.DELETE,
            content = "",
            tags = listOf(listOf(NostrTags.EVENT, target.id)),
        )

        // kind 5 datang lebih dulu.
        harness.incoming.emit(RelayMessage.Event("sub", delete))
        advanceUntilIdle()
        harness.incoming.emit(RelayMessage.Event("sub", target))
        advanceUntilIdle()

        val messages = harness.repository.observeMessages("indonesia").first()
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `reset saat uid kosong membersihkan cache dan memutus relay`() = runTest {
        val harness = createHarness()
        val event = harness.validEvent(
            idSeed = "evt-reset",
            author = "c".repeat(64),
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan sementara",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        harness.incoming.emit(RelayMessage.Event("sub", event))
        advanceUntilIdle()
        assertEquals(1, harness.repository.observeMessages("indonesia").first().size)

        harness.repository.setActiveUid("uid-1")
        harness.repository.setActiveUid("")
        advanceUntilIdle()

        val messages = harness.repository.observeMessages("indonesia").first()
        assertTrue(messages.isEmpty())
        assertTrue(harness.fakeRelay.disconnectCount > 0)
    }

    @Test
    fun `kind 5 dari author berbeda ditolak dan pesan asli tetap ada`() = runTest {
        val harness = createHarness()
        val author = "a".repeat(64)
        val attacker = "b".repeat(64)
        val target = harness.validEvent(
            idSeed = "evt-target-2",
            author = author,
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan aman",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        val badDelete = harness.validEvent(
            idSeed = "evt-delete-bad",
            author = attacker,
            kind = NostrKinds.DELETE,
            content = "",
            tags = listOf(listOf(NostrTags.EVENT, target.id)),
        )

        harness.incoming.emit(RelayMessage.Event("sub", target))
        harness.incoming.emit(RelayMessage.Event("sub", badDelete))
        advanceUntilIdle()

        val messages = harness.repository.observeMessages("indonesia").first()
        assertEquals(1, messages.size)
        assertEquals(target.id, messages.first().eventId)
    }

    @Test
    fun `optimistic local uuid direkonsiliasi ke event id dan kind 7 serta kind 5 tetap konsisten`() = runTest {
        val harness = createHarness()
        val author = "d".repeat(64)
        val localId = "local:test-uuid-123"
        harness.repository.publishLocalOptimistic(
            localId = localId,
            authorNick = "aku",
            content = "halo dari lokal",
            createdAtEpochSec = 1_700_000_000L,
        )
        advanceUntilIdle()
        assertEquals(1, harness.repository.observeMessages("indonesia").first().size)

        val realEvent = harness.validEvent(
            idSeed = "evt-real",
            author = author,
            kind = NostrKinds.TEXT_NOTE,
            content = "halo dari lokal",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            createdAt = 1_700_000_001L,
        )
        harness.repository.markOptimisticSent(localId, realEvent.id)
        harness.incoming.emit(RelayMessage.Event("sub", realEvent))
        advanceUntilIdle()

        val afterReconcile = harness.repository.observeMessages("indonesia").first()
        assertEquals(1, afterReconcile.size)
        assertEquals(realEvent.id, afterReconcile.first().canonicalKey)
        assertEquals(realEvent.id, afterReconcile.first().eventId)

        val reaction = harness.validEvent(
            idSeed = "evt-react",
            author = "e".repeat(64),
            kind = NostrKinds.REACTION,
            content = "+",
            tags = listOf(
                listOf(NostrTags.EVENT, realEvent.id),
                listOf(NostrTags.PUBKEY, author),
            ),
            createdAt = 1_700_000_002L,
        )
        harness.incoming.emit(RelayMessage.Event("sub", reaction))
        advanceUntilIdle()
        assertEquals(1, harness.repository.getReactionCount(realEvent.id, "+"))

        val delete = harness.validEvent(
            idSeed = "evt-delete-real",
            author = author,
            kind = NostrKinds.DELETE,
            content = "",
            tags = listOf(listOf(NostrTags.EVENT, realEvent.id)),
            createdAt = 1_700_000_003L,
        )
        harness.incoming.emit(RelayMessage.Event("sub", delete))
        advanceUntilIdle()
        assertTrue(harness.repository.observeMessages("indonesia").first().isEmpty())
    }

    @Test
    fun `ganti uid setelah kosong tidak membocorkan pesan tombstone atau blocklist lama`() = runTest {
        val harness = createHarness()
        val authorA = "a".repeat(64)
        val authorB = "b".repeat(64)
        val msgA = harness.validEvent(
            idSeed = "evt-a",
            author = authorA,
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan user A",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        harness.incoming.emit(RelayMessage.Event("sub", msgA))
        harness.repository.blockUser(authorB)
        advanceUntilIdle()
        assertEquals(1, harness.repository.observeMessages("indonesia").first().size)

        harness.repository.setActiveUid("uid-a")
        harness.repository.setActiveUid("") // logout
        harness.repository.setActiveUid("uid-b")
        advanceUntilIdle()

        // State lama harus bersih.
        assertTrue(harness.repository.observeMessages("indonesia").first().isEmpty())

        // Tombstone lama tidak boleh menghapus pesan user B dengan id berbeda; blocklist lama juga harus bersih.
        val msgB = harness.validEvent(
            idSeed = "evt-b",
            author = authorB,
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan user B",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        harness.incoming.emit(RelayMessage.Event("sub", msgB))
        advanceUntilIdle()
        val messages = harness.repository.observeMessages("indonesia").first()
        assertEquals(1, messages.size)
        assertEquals("pesan user B", messages.first().content)
    }

    @Test
    fun `subscribeChannel memaksa since detik dan limit maksimal 100`() = runTest {
        val harness = createHarness()
        val sinceSeconds = 1_700_000_000L
        harness.repository.subscribeChannel(channel = "indonesia", sinceEpochSec = sinceSeconds, limit = 999)

        val sub = harness.fakeRelay.subscriptions.last()
        val filter = sub.second.first()
        assertEquals(sinceSeconds, filter.since)
        assertEquals(100, filter.limit)
    }

    @Test
    fun `duplicate kind 7 tidak menggandakan hitungan reaksi`() = runTest {
        val harness = createHarness()
        val author = "a".repeat(64)
        val target = harness.validEvent(
            idSeed = "evt-target-react",
            author = author,
            kind = NostrKinds.TEXT_NOTE,
            content = "pesan target",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )
        val reaction = harness.validEvent(
            idSeed = "evt-react-dup",
            author = "b".repeat(64),
            kind = NostrKinds.REACTION,
            content = "+",
            tags = listOf(listOf(NostrTags.EVENT, target.id), listOf(NostrTags.PUBKEY, author)),
        )

        harness.incoming.emit(RelayMessage.Event("sub", target))
        harness.incoming.emit(RelayMessage.Event("sub", reaction))
        harness.incoming.emit(RelayMessage.Event("sub", reaction))
        advanceUntilIdle()

        assertEquals(1, harness.repository.getReactionCount(target.id, "+"))
    }

    @Test
    fun `delete saat pesan masih local uuid pending membersihkan optimistic`() = runTest {
        val harness = createHarness()
        val localId = "local:pending-delete"
        harness.repository.publishLocalOptimistic(
            localId = localId,
            authorNick = "aku",
            content = "pesan pending",
            createdAtEpochSec = 1_700_000_100L,
        )
        advanceUntilIdle()
        assertEquals(1, harness.repository.observeMessages("indonesia").first().size)

        val eventId = "e".repeat(64)
        harness.repository.markOptimisticSent(localId, eventId)

        val delete = harness.validEvent(
            idSeed = "evt-delete-pending",
            author = "f".repeat(64),
            kind = NostrKinds.DELETE,
            content = "",
            tags = listOf(listOf(NostrTags.EVENT, eventId)),
            createdAt = 1_700_000_101L,
        )
        harness.incoming.emit(RelayMessage.Event("sub", delete))
        advanceUntilIdle()

        assertTrue(harness.repository.observeMessages("indonesia").first().isEmpty())
    }

    @Test
    fun `event kind 1 dengan tag t masuk ke conversation channel yang sesuai`() = runTest {
        val harness = createHarness()
        val author = "a".repeat(64)
        val evt = harness.validEvent(
            idSeed = "evt-channel-route",
            author = author,
            kind = NostrKinds.TEXT_NOTE,
            content = "halo channel",
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
        )

        harness.incoming.emit(RelayMessage.Event("sub", evt))
        advanceUntilIdle()

        val rows = harness.repository.observeConversationRows(RircTabKey.Channel("indonesia")).first()
        assertEquals(1, rows.size)
        val statusRows = harness.repository.observeConversationRows(RircTabKey.Status).first()
        assertTrue(statusRows.none { it is com.sixcy.randooomirc.ui.model.RircChatRow.Message && it.content == "halo channel" })
    }

    @Test
    fun `reset uid membersihkan conversation rows dan status log per akun`() = runTest {
        val harness = createHarness()
        harness.repository.setActiveUid("uid-a")
        harness.repository.appendStatusLog("tes status")
        harness.repository.appendDirectMessage("rina", "halo dm", isMine = true, senderNick = "aku")
        advanceUntilIdle()

        assertTrue(harness.repository.observeConversationRows(RircTabKey.Status).first().isNotEmpty())
        assertTrue(harness.repository.observeConversationRows(RircTabKey.DirectMessage("rina")).first().isNotEmpty())

        harness.repository.setActiveUid("uid-b")
        advanceUntilIdle()

        val statusAfter = harness.repository.observeConversationRows(RircTabKey.Status).first()
        assertTrue(statusAfter.none { it is com.sixcy.randooomirc.ui.model.RircChatRow.System && it.content == "tes status" })
        assertTrue(harness.repository.observeConversationRows(RircTabKey.DirectMessage("rina")).first().isEmpty())
        assertTrue(harness.repository.observeConversationRows(RircTabKey.Channel("indonesia")).first().isEmpty())
    }

    private fun kotlinx.coroutines.test.TestScope.createHarness(): Harness {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repoScope = kotlinx.coroutines.CoroutineScope(dispatcher)
        val fakeRelay = FakeRelayClient()
        val validator = NostrEventValidator { _, _, _ -> true } // signature diverifikasi (stub true); ID tetap diverifikasi SHA-256 nyata.
        val repo = ChatRepository(
            relayClient = fakeRelay,
            validator = validator,
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-test-${System.nanoTime()}"),
            scope = repoScope,
            ioDispatcher = dispatcher,
        )
        repo.start()
        return Harness(repo, fakeRelay, fakeRelay.incoming, validator)
    }

    private data class Harness(
        val repository: ChatRepository,
        val fakeRelay: FakeRelayClient,
        val incoming: MutableSharedFlow<RelayMessage>,
        val validator: NostrEventValidator,
    ) {
        fun validEvent(
            idSeed: String,
            author: String,
            kind: Int,
            content: String,
            tags: List<List<String>>,
            createdAt: Long = 1_700_000_000L,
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
            val id = NostrEventValidator.computeEventId(base)
            return base.copy(id = id)
        }
    }

    private class FakeRelayClient : NostrRelayClient {
        val incoming = MutableSharedFlow<RelayMessage>(extraBufferCapacity = 64)
        override val incomingMessages: Flow<RelayMessage> = incoming
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> =
            MutableStateFlow(emptyMap())

        var disconnectCount: Int = 0
        val subscriptions = mutableListOf<Pair<String, List<NostrFilter>>>()
        val published = mutableListOf<NostrEvent>()

        override suspend fun connect(relays: List<String>) = Unit
        override suspend fun disconnect() { disconnectCount++ }
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) {
            subscriptions += subscriptionId to filters
        }
        override suspend fun closeSubscription(subscriptionId: String) = Unit
        override suspend fun publish(event: NostrEvent) { published += event }
    }
}


