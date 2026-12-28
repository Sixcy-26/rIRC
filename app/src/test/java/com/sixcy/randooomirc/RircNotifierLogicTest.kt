package com.sixcy.randooomirc

import com.sixcy.randooomirc.notify.RircNotificationRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RircNotifierLogicTest {

    @Test
    fun `deteksi trigger CUY case insensitive`() {
        assertTrue(RircNotificationRules.isCuyTrigger("CUY!!"))
        assertTrue(RircNotificationRules.isCuyTrigger("cuy"))
        assertTrue(RircNotificationRules.isCuyTrigger("halo cuy apa kabar"))
        assertFalse(RircNotificationRules.isCuyTrigger("cuyang"))
        assertFalse(RircNotificationRules.isCuyTrigger("halo semua"))
    }

    @Test
    fun `grouping key notifikasi per uid dan room`() {
        assertEquals("rirc:uid1:channel:indonesia", RircNotificationRules.roomGroupKey("uid1", "channel:indonesia"))
        assertEquals("rirc:uid1:dm:pk:abc", RircNotificationRules.roomGroupKey("uid1", "dm:pk:abc"))
    }
}
