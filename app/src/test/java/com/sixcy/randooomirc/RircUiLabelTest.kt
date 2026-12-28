package com.sixcy.randooomirc

import com.sixcy.randooomirc.ui.model.RircTabKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RircUiLabelTest {

    @Test
    fun `label dm fallback tidak memakai potongan hex`() {
        val pk = "a".repeat(64)
        val dm = RircTabKey.DirectMessage.fromPubKey(pk, label = "")

        assertEquals("Pengguna", dm.label)
        assertEquals("dm:pk:$pk", dm.id)
        assertFalse(dm.label.contains("aaaa"))
    }

    @Test
    fun `fromTabId pubkey tanpa label pakai label awam`() {
        val pk = "b".repeat(64)
        val dm = RircTabKey.DirectMessage.fromTabId("dm:pk:$pk")

        assertEquals("Pengguna", dm?.label)
    }

    @Test
    fun `state awal demo mengisi rows untuk tab aktif indonesia`() {
        val state = com.sixcy.randooomirc.ui.chat.RircViewModel.createInitialState()

        assertEquals("channel:indonesia", state.activeTabId)
        assertEquals(state.messages.size, state.activeRows.size)
    }
}
