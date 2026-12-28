package com.sixcy.randooomirc

import com.sixcy.randooomirc.ui.chat.RircCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RircCommandParserTest {

    @Test
    fun `parse createchannel dengan topik`() {
        val cmd = RircCommandParser.parse("/createchannel Kopi Pagi ngobrol santai")
        requireNotNull(cmd)
        assertEquals("createchannel", cmd.name)
        assertEquals(listOf("Kopi", "Pagi", "ngobrol", "santai"), cmd.args)
    }

    @Test
    fun `parse alias setting profil`() {
        assertEquals("setting", RircCommandParser.parse("/setting")?.name)
        assertEquals("pengaturan", RircCommandParser.parse("/pengaturan")?.name)
        assertEquals("profile", RircCommandParser.parse("/profile")?.name)
        assertEquals("profil", RircCommandParser.parse("/profil")?.name)
    }

    @Test
    fun `normalize nama kanal`() {
        assertEquals("kopi-pagi", RircCommandParser.normalizeChannelName("#Kopi Pagi!!"))
        assertEquals("indonesia", RircCommandParser.normalizeChannelName("  indonesia  "))
        assertNull(RircCommandParser.normalizeChannelName("###"))
    }
}
