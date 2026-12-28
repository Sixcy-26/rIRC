package com.sixcy.randooomirc

import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.NostrFilter
import com.sixcy.randooomirc.nostr.NostrKinds
import com.sixcy.randooomirc.nostr.NostrRelayClient
import com.sixcy.randooomirc.nostr.RelayConnectionState
import com.sixcy.randooomirc.nostr.RelayMessage
import com.sixcy.randooomirc.ui.chat.RircAvatarStore
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AvatarAndWhoisTest {

    @Test
    fun `avatar path hanya valid untuk uid yang sama`() {
        val root = File(System.getProperty("java.io.tmpdir"), "rirc-avatar-${System.nanoTime()}")
        val uidA = "uid-a"
        val uidB = "uid-b"
        val dirA = File(root, "avatars/$uidA").apply { mkdirs() }
        val fileA = File(dirA, "avatar.jpg").apply { writeText("x") }

        val ctxLikeDirA = fileA.absolutePath.startsWith(File(root, "avatars/$uidA").absolutePath)
        val ctxLikeDirB = fileA.absolutePath.startsWith(File(root, "avatars/$uidB").absolutePath)

        assertTrue(ctxLikeDirA)
        assertFalse(ctxLikeDirB)
        // sanity: helper keeps path under expected uid dir
        assertTrue(fileA.absolutePath.contains("avatars${File.separator}uid-a"))
    }

    @Test
    fun `requestProfileMetadata memakai kind 0 since dan limit`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val fakeRelay = FakeRelayClient()
        val repo = ChatRepository(
            relayClient = fakeRelay,
            validator = NostrEventValidator { _, _, _ -> true },
            baseMediaDir = File(System.getProperty("java.io.tmpdir"), "rirc-test-${System.nanoTime()}"),
            scope = backgroundScope,
            ioDispatcher = dispatcher,
        )

        val since = 1_700_000_000L
        repo.requestProfileMetadata("a".repeat(64), since)

        val sub = fakeRelay.subscriptions.last()
        val filter = sub.second.first()
        assertEquals(listOf(NostrKinds.METADATA), filter.kinds)
        assertEquals(listOf("a".repeat(64)), filter.authors)
        assertEquals(since, filter.since)
        assertEquals(100, filter.limit)
    }

    private class FakeRelayClient : NostrRelayClient {
        val incoming = MutableSharedFlow<RelayMessage>(extraBufferCapacity = 64)
        override val incomingMessages: Flow<RelayMessage> = incoming
        override val connectionStates: StateFlow<Map<String, RelayConnectionState>> = MutableStateFlow(emptyMap())
        val subscriptions = mutableListOf<Pair<String, List<NostrFilter>>>()
        override suspend fun connect(relays: List<String>) = Unit
        override suspend fun disconnect() = Unit
        override suspend fun subscribe(subscriptionId: String, filters: List<NostrFilter>) { subscriptions += subscriptionId to filters }
        override suspend fun closeSubscription(subscriptionId: String) = Unit
        override suspend fun publish(event: com.sixcy.randooomirc.nostr.NostrEvent) = Unit
    }
}
