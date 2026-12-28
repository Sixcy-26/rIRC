package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.data.RircSpamFilter
import com.sixcy.randooomirc.nostr.NostrEvent
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.RelayConnectionState
import com.sixcy.randooomirc.nostr.RelayMessage
import com.sixcy.randooomirc.ui.model.RircChatRow
import com.sixcy.randooomirc.ui.model.RircTabKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RircSpamFilterTest {

    @Test
    fun `blokir hashtag beruntun dan url massal`() {
        val recent = mutableListOf<Pair<Long, String>>()
        val hashtagSpam = RircSpamFilter.isSpam(
            content = "ayo #satu #dua #tiga #empat join sekarang",
            createdAtEpochSec = 1000L,
            authorPubKey = "a".repeat(64),
            recentAuthorEvents = recent,
            nowEpochSec = 1000L,
        )
        assertTrue(hashtagSpam.blocked)

        val recent2 = mutableListOf<Pair<Long, String>>()
        val urlSpam = RircSpamFilter.isSpam(
            content = "cek https://a.test/x?report=1 https://b.test/y?report=2 #promo #airdrop",
            createdAtEpochSec = 1000L,
            authorPubKey = "b".repeat(64),
            recentAuthorEvents = recent2,
            nowEpochSec = 1000L,
        )
        assertTrue(urlSpam.blocked)
    }

    @Test
    fun `pesan tes normal dan CUY tidak diblokir false positive`() {
        val recent = mutableListOf<Pair<Long, String>>()
        val first = RircSpamFilter.isSpam("halo semua", 100L, "c".repeat(64), recent, 100L)
        val second = RircSpamFilter.isSpam("halo semua", 101L, "c".repeat(64), recent, 101L)
        val cuy = RircSpamFilter.isSpam("CUY!!", 102L, "c".repeat(64), recent, 102L)
        val tes = RircSpamFilter.isSpam("tes", 103L, "c".repeat(64), recent, 103L)
        assertFalse(first.blocked)
        assertFalse("duplikat wajar tidak boleh diblokir", second.blocked)
        assertFalse("CUY tidak boleh diblokir", cuy.blocked)
        assertFalse("tes tidak boleh diblokir", tes.blocked)
    }

    @Test
    fun `event spam tidak bocor ke status channel atau dm`() = runBlocking {
        val fake = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = fake,
            validator = NostrEventValidator(schnorrVerifier = { _, _, _ -> true }),
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-test-${System.currentTimeMillis()}"),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
        )
        repo.setActiveUid("uid-test")
        fun signed(content: String, tags: List<List<String>>, idSeed: String): NostrEvent {
            val base = NostrEvent(
                id = idSeed.repeat(64).take(64),
                pubkey = "f".repeat(64),
                createdAt = 1_700_000_000L,
                kind = NostrKinds.TEXT_NOTE,
                tags = tags,
                content = content,
                sig = "a".repeat(128),
            )
            val realId = NostrEventValidator.computeEventId(base)
            return base.copy(id = realId)
        }
        val spamEvent = signed(
            content = "klik #one #two #three #four https://x.test/?q=1 https://y.test/?q=2",
            tags = listOf(listOf("t", "indonesia")),
            idSeed = "e",
        )
        val okEvent = signed(
            content = "halo normal",
            tags = listOf(listOf("t", "indonesia")),
            idSeed = "1",
        )

        // Ingest deterministik (tanpa jaringan).
        repo.onIncomingEvent(spamEvent)
        repo.onIncomingEvent(okEvent)

        val channelSnapshot = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()
        val otherChannelSnapshot = repo.observeConversationRows(RircTabKey.Channel("random")).first()
        val statusSnapshot = repo.observeConversationRows(RircTabKey.Status).first()
        val dmSnapshot = repo.observeConversationRows(RircTabKey.DirectMessage.fromNick("someone")).first()

        assertTrue("spam bocor ke channel", channelSnapshot.none { it is RircChatRow.Message && it.content.contains("#one") })
        assertTrue("spam bocor ke channel lain", otherChannelSnapshot.none { it is RircChatRow.Message && it.content.contains("#one") })
        assertTrue("spam bocor ke DM", dmSnapshot.none { it is RircChatRow.Message && it.content.contains("#one") })
        assertTrue("spam bocor ke Status", statusSnapshot.none { it is RircChatRow.Message })
        assertTrue("pesan normal harus masuk channel", channelSnapshot.any { it is RircChatRow.Message && it.content == "halo normal" })
        assertTrue("pesan normal tidak boleh masuk Status", statusSnapshot.none { it is RircChatRow.Message && it.content == "halo normal" })

        // CUY!! dan pesan tes biasa tidak boleh diblokir false-positive.
        val cuyEvent = signed(content = "CUY!!", tags = listOf(listOf("t", "indonesia")), idSeed = "2")
        val tesEvent = signed(content = "tes", tags = listOf(listOf("t", "indonesia")), idSeed = "3")
        repo.onIncomingEvent(cuyEvent)
        repo.onIncomingEvent(tesEvent)
        val after = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()
        assertTrue("CUY harus muncul", after.any { it is RircChatRow.Message && it.content == "CUY!!" })
        assertTrue("tes harus muncul", after.any { it is RircChatRow.Message && it.content == "tes" })
    }

    private class FakeRelayClient : NostrRelayClient {
        private val _incoming = MutableSharedFlow<RelayMessage>(replay = 10, extraBufferCapacity = 64)
        override val incomingMessages: Flow<RelayMessage> = _incoming
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = MutableStateFlow(emptyMap())
        fun emit(msg: RelayMessage) { _incoming.tryEmit(msg) }
        override suspend fun connect(relays: List<String>) {}
        override suspend fun disconnect() {}
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) {}
        override suspend fun closeSubscription(subscriptionId: String) {}
        override suspend fun publish(event: NostrEvent) {}
    }
}
