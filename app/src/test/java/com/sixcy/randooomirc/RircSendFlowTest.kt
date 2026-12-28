package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RircSendFlowTest {

    @Test
    fun `pesan channel dan DM muncul lalu reconcile dan tetap jalan setelah setActiveUid`() = runBlocking {
        val repo = newRepo()
        repo.setActiveUid("uid-a")

        // Channel: pesan biasa + CUY!! (optimistik)
        val local1 = repo.publishLocalOptimistic(localId = "local:1", authorNick = "me", content = "tes", channel = "random")
        val local2 = repo.publishLocalOptimistic(localId = "local:2", authorNick = "me", content = "CUY!!", channel = "random")

        val chRows = repo.observeConversationRows(RircTabKey.Channel("random")).first()
        assertTrue(chRows.any { it is RircChatRow.Message && it.content == "tes" && it.isMine })
        assertTrue(chRows.any { it is RircChatRow.Message && it.content == "CUY!!" && it.isMine })
        val other = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()
        assertTrue("tidak boleh bocor ke channel lain", other.isEmpty())

        // Reconcile local:<uuid> -> event.id
        val ev1 = signed(idSeed = "a", content = "tes", tags = listOf(listOf("t", "random")))
        repo.markOptimisticSent("local:1", ev1.id)
        repo.onIncomingEvent(ev1)
        val chAfterReconcile = repo.observeConversationRows(RircTabKey.Channel("random")).first()
        assertTrue(chAfterReconcile.any { it is RircChatRow.Message && it.content == "tes" && it.canonicalKey == ev1.id })
        assertTrue("CUY optimistik tetap ada", chAfterReconcile.any { it is RircChatRow.Message && it.content == "CUY!!" })

        // DM: pesan biasa + CUY!!
        repo.appendDirectMessage(peerNick = "bob", content = "halo dm", isMine = true, senderNick = "me")
        repo.appendDirectMessage(peerNick = "bob", content = "CUY!!", isMine = true, senderNick = "me")
        val dmRows = repo.observeConversationRows(RircTabKey.DirectMessage.fromNick("bob")).first()
        assertTrue(dmRows.any { it is RircChatRow.Message && it.content == "halo dm" && it.isMine })
        assertTrue(dmRows.any { it is RircChatRow.Message && it.content == "CUY!!" && it.isMine })

        // setActiveUid reload (ganti UID lalu balik) harus reset bersih lalu bisa tampil lagi
        repo.setActiveUid("uid-b")
        val afterSwitch = repo.observeConversationRows(RircTabKey.Channel("random")).first()
        assertTrue(afterSwitch.isEmpty())

        repo.setActiveUid("uid-a")
        repo.publishLocalOptimistic(localId = "local:3", authorNick = "me", content = "tes lagi", channel = "random")
        val afterReload = repo.observeConversationRows(RircTabKey.Channel("random")).first()
        assertTrue(afterReload.any { it is RircChatRow.Message && it.content == "tes lagi" })
    }

    @Test
    fun `status channel dm muncul dan dm promosi bertahan setelah reload uid`() = runBlocking {
        val repo = newRepo()
        repo.setActiveUid("uid-a")

        // Status
        repo.appendStatusLog("Koneksi siap")
        val statusRows = repo.observeConversationRows(RircTabKey.Status).first()
        assertTrue(statusRows.any { it is RircChatRow.System && it.content.contains("Koneksi siap") })

        // Channel: optimistik + ingest kind 1 (#t)
        repo.publishLocalOptimistic(localId = "local:c1", authorNick = "me", content = "halo", channel = "indonesia")
        repo.publishLocalOptimistic(localId = "local:c2", authorNick = "me", content = "CUY!!", channel = "indonesia")
        val incoming = signed(content = "dari orang lain", tags = listOf(listOf("t", "indonesia")), idSeed = "b")
        repo.onIncomingEvent(incoming)
        val ch = repo.observeConversationRows(RircTabKey.Channel("indonesia")).first()
        assertTrue(ch.any { it is RircChatRow.Message && it.content == "halo" && it.isMine })
        assertTrue(ch.any { it is RircChatRow.Message && it.content == "CUY!!" && it.isMine })
        assertTrue(ch.any { it is RircChatRow.Message && it.content == "dari orang lain" && !it.isMine })

        // DM + promosi nick -> pk
        repo.appendDirectMessage(peerNick = "rina", content = "hai", isMine = true, senderNick = "me")
        repo.appendDirectMessage(peerNick = "rina", content = "CUY!!", isMine = true, senderNick = "me")
        val pk = "a".repeat(64)
        repo.promoteDirectMessageRoom("rina", pk)
        val dmPk = repo.observeConversationRows(RircTabKey.DirectMessage.fromPubKey(pk, "rina")).first()
        val dmNick = repo.observeConversationRows(RircTabKey.DirectMessage.fromNick("rina")).first()
        assertTrue(dmPk.any { it is RircChatRow.Message && it.content == "hai" })
        assertTrue(dmPk.any { it is RircChatRow.Message && it.content == "CUY!!" })
        assertTrue("room nick lama harus kosong setelah promosi", dmNick.isEmpty())

        // reload UID
        repo.setActiveUid("uid-b")
        assertTrue(repo.observeConversationRows(RircTabKey.Channel("indonesia")).first().isEmpty())
        repo.setActiveUid("uid-a")
        repo.appendStatusLog("Siap lagi")
        assertTrue(repo.observeConversationRows(RircTabKey.Status).first().any { it is RircChatRow.System && it.content == "Siap lagi" })
    }

    private fun newRepo(): ChatRepository {
        return ChatRepository(
            relayClient = FakeRelayClient(),
            validator = NostrEventValidator(schnorrVerifier = { _, _, _ -> true }),
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-test-${System.currentTimeMillis()}"),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    private fun signed(content: String, tags: List<List<String>>, idSeed: String): NostrEvent {
        val base = NostrEvent(
            id = idSeed.repeat(64).take(64),
            pubkey = "f".repeat(64),
            createdAt = 1_700_000_000L,
            kind = NostrKinds.TEXT_NOTE,
            tags = tags,
            content = content,
            sig = "a".repeat(128),
        )
        return base.copy(id = NostrEventValidator.computeEventId(base))
    }

    private class FakeRelayClient : NostrRelayClient {
        private val _incoming = MutableSharedFlow<RelayMessage>(replay = 10, extraBufferCapacity = 64)
        override val incomingMessages: Flow<RelayMessage> = _incoming
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = MutableStateFlow(emptyMap())
        override suspend fun connect(relays: List<String>) {}
        override suspend fun disconnect() {}
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) {}
        override suspend fun closeSubscription(subscriptionId: String) {}
        override suspend fun publish(event: NostrEvent) {}
    }
}
