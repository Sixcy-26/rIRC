package com.sixcy.randooomirc

import com.sixcy.randooomirc.auth.RircAuthStore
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RircProfileAndPersistenceTest {

    @Test
    fun `isPlaceholderDisplayName mengenali pengguna-code dan kosong`() {
        assertTrue(RircAuthStore.isPlaceholderDisplayName(""))
        assertTrue(RircAuthStore.isPlaceholderDisplayName("   "))
        assertTrue(RircAuthStore.isPlaceholderDisplayName("Pengguna-abcd"))
        assertTrue(RircAuthStore.isPlaceholderDisplayName("pengguna-1234"))
        assertFalse(RircAuthStore.isPlaceholderDisplayName("Budi"))
        assertFalse(RircAuthStore.isPlaceholderDisplayName("PenggunaAsli"))
    }

    @Test
    fun `requestProfileMetadata default tanpa since 2 jam agar profil lama tetap terbaca`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val fakeRelay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = fakeRelay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = tempDir("media"),
            scope = backgroundScope,
            ioDispatcher = dispatcher,
        )

        val pk = "b".repeat(64)
        repo.requestProfileMetadata(pk)

        val filter = fakeRelay.subscriptions.last().second.first()
        assertEquals(listOf(NostrKinds.METADATA), filter.kinds)
        assertEquals(listOf(pk), filter.authors)
        assertNull(filter.since)
    }

    @Test
    fun `metadata display_name dan name diprioritaskan dan tidak ditimpa placeholder`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val fakeRelay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = fakeRelay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = tempDir("media"),
            scope = scope,
            ioDispatcher = dispatcher,
        )
        repo.start()
        val alicePk = "1".repeat(64)
        repo.setActiveUid("u".repeat(64))

        // Pesan datang dulu sebelum metadata.
        fakeRelay.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "channel-indonesia",
                event = validEvent(
                    author = alicePk,
                    createdAt = 1_700_000_010L,
                    kind = NostrKinds.TEXT_NOTE,
                    tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
                    content = "Halo semua",
                ),
            )
        )
        advanceUntilIdle()
        val beforeNick = repo.observeMessages("indonesia").first().first().senderNick
        assertFalse(beforeNick.startsWith("Pengguna-", ignoreCase = true))

        // Metadata baru memakai display_name dan about.
        fakeRelay.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "whois",
                event = validEvent(
                    author = alicePk,
                    createdAt = 1_700_000_020L,
                    kind = NostrKinds.METADATA,
                    tags = emptyList(),
                    content = """{"display_name":"Alice Santoso","about":"Jakarta"}""",
                ),
            )
        )

        // Metadata lebih baru tapi kosong tidak boleh menimpa nama valid.
        fakeRelay.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "whois",
                event = validEvent(
                    author = alicePk,
                    createdAt = 1_700_000_030L,
                    kind = NostrKinds.METADATA,
                    tags = emptyList(),
                    content = """{"name":""}""",
                ),
            )
        )
        advanceUntilIdle()

        val msgs = repo.observeMessages("indonesia").first()
        assertEquals("Alice Santoso", msgs.first().senderNick)
        val user = repo.observeUsers("indonesia").first().first { it.pubKey == alicePk }
        assertEquals("Alice Santoso", user.nick)
        assertEquals("Jakarta", user.location)
    }

    @Test
    fun `ownIdentity menampilkan nama sendiri dan menandai isMine pada echo relay`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val fakeRelay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = fakeRelay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = tempDir("media"),
            scope = scope,
            ioDispatcher = dispatcher,
        )
        repo.start()
        val myPk = "a".repeat(64)
        repo.setActiveUid(myPk)
        repo.setOwnIdentity(myPk, "Sixcy")

        fakeRelay.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "channel-indonesia",
                event = validEvent(
                    author = myPk,
                    createdAt = 1_700_000_100L,
                    kind = NostrKinds.TEXT_NOTE,
                    tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
                    content = "Tes pesan sendiri",
                ),
            )
        )
        advanceUntilIdle()

        val msg = repo.observeMessages("indonesia").first().first()
        assertEquals("Sixcy", msg.senderNick)
        assertTrue(msg.isMine)
    }

    @Test
    fun `seluruh profil user dan riwayat chat dipulihkan setelah buka ulang repository`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope1 = CoroutineScope(SupervisorJob() + dispatcher)
        val storeDir = tempDir("chat_state")
        val mediaDir = tempDir("media")
        val myPk = "c".repeat(64)
        val bobPk = "d".repeat(64)

        val relay1 = FakeRelayClient()
        val repo1 = ChatRepository(
            relayClient = relay1,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = mediaDir,
            scope = scope1,
            ioDispatcher = dispatcher,
            localStore = RircLocalChatStore(storeDir),
        )
        repo1.start()
        repo1.setActiveUid(myPk)
        repo1.setOwnIdentity(myPk, "Rani")

        val bobNote = validEvent(
            author = bobPk,
            createdAt = 1_700_000_060L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf(NostrTags.TOPIC, "indonesia")),
            content = "Halo Rani",
        )
        relay1.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "whois",
                event = validEvent(
                    author = bobPk,
                    createdAt = 1_700_000_050L,
                    kind = NostrKinds.METADATA,
                    tags = emptyList(),
                    content = """{"display_name":"Bob","about":"Bandung"}""",
                ),
            )
        )
        relay1.incoming.emit(
            RelayMessage.Event(
                subscriptionId = "channel-indonesia",
                event = bobNote,
            )
        )
        repo1.publishLocalOptimistic(
            localId = "local:1",
            authorNick = "Rani",
            content = "Pesan lokal pending",
            kind = ChatMessageKind.MESSAGE,
            createdAtEpochSec = 1_700_000_070L,
            channel = "indonesia",
        )
        repo1.appendDirectMessage(
            peerNick = bobPk,
            content = "Hai lewat DM",
            isMine = true,
            senderNick = "Rani",
            mediaUrl = "rirc://media/dm/abc123",
            mediaLocalPath = "/tmp/abc123.jpg",
        )
        advanceUntilIdle()
        repo1.flushPersistence()

        // Simulasi app ditutup lalu dibuka lagi dengan instance baru.
        val scope2 = CoroutineScope(SupervisorJob() + dispatcher)
        val relay2 = FakeRelayClient()
        val repo2 = ChatRepository(
            relayClient = relay2,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = mediaDir,
            scope = scope2,
            ioDispatcher = dispatcher,
            localStore = RircLocalChatStore(storeDir),
        )
        repo2.start()
        repo2.setOwnIdentity(myPk, "Rani")
        repo2.setActiveUid(myPk)
        advanceUntilIdle()

        val channelMsgs = repo2.observeMessages("indonesia").first()
        assertEquals(2, channelMsgs.size)
        assertEquals("Bob", channelMsgs.first { it.eventId == bobNote.id }.senderNick)
        assertEquals("Pesan lokal pending", channelMsgs.first { it.canonicalKey == "local:1" }.content)

        val bobUser = repo2.observeUsers("indonesia").first().first { it.pubKey == bobPk }
        assertEquals("Bob", bobUser.nick)
        assertEquals("Bandung", bobUser.location)

        val dmRows = repo2.observeConversationRows(RircTabKey.DirectMessage.fromPubKey(bobPk, "Bob")).first()
        assertEquals(1, dmRows.size)
        val dmMsg = dmRows.first() as RircChatRow.Message
        assertEquals("Hai lewat DM", dmMsg.content)
        assertEquals("Rani", dmMsg.senderNick)
        assertEquals("rirc://media/dm/abc123", dmMsg.mediaUrl)
        assertEquals("/tmp/abc123.jpg", dmMsg.mediaLocalPath)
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
        val subscriptions = mutableListOf<Pair<String, List<NostrFilter>>>()
        override suspend fun connect(relays: List<String>) = Unit
        override suspend fun disconnect() = Unit
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) {
            subscriptions += subscriptionId to filters
        }
        override suspend fun closeSubscription(subscriptionId: String) = Unit
        override suspend fun publish(event: NostrEvent) = Unit
    }
}
