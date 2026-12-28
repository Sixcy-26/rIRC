package com.sixcy.randooomirc

import com.sixcy.randooomirc.ui.chat.RircMediaUrl
import com.sixcy.randooomirc.ui.chat.RircServerAlias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RircServerAliasTest {

    @Test
    fun `mapping server bawaan ke alias rirc srv`() {
        assertEquals("rirc://srv/damus", RircServerAlias.displayFor("wss://relay.damus.io"))
        assertEquals("rirc://srv/nos", RircServerAlias.displayFor("wss://nos.lol"))
        assertEquals("rirc://srv/band", RircServerAlias.displayFor("wss://nostr.band"))
    }

    @Test
    fun `fallback url kustom atau kosong tidak bocor host asli`() {
        val custom = RircServerAlias.displayFor("wss://example.com:8443/relay")
        val empty = RircServerAlias.displayFor("")

        assertTrue(custom.startsWith("rirc://srv/edge-"))
        assertFalse(custom.contains("example.com"))
        assertFalse(custom.contains("wss://"))
        assertTrue(empty.startsWith("rirc://srv/edge-"))
    }

    @Test
    fun `format srv tidak bentrok dengan parser media rirc`() {
        val srv = RircServerAlias.displayFor("wss://relay.damus.io")
        assertTrue(RircServerAlias.isServerAlias(srv))
        assertEquals(null, RircMediaUrl.parse(srv))
        assertFalse(RircMediaUrl.parse(srv)?.mediaId?.isNotBlank() == true)
    }
}
