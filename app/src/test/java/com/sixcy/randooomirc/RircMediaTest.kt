package com.sixcy.randooomirc

import com.sixcy.randooomirc.ui.chat.RircAvatarStore
import com.sixcy.randooomirc.ui.chat.RircMediaStore
import com.sixcy.randooomirc.ui.chat.RircMediaUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RircMediaTest {

    @Test
    fun `center crop 1x1 memilih area tengah`() {
        val rect = RircAvatarStore.computeCenterCropRect(width = 4000, height = 3000)
        assertEquals(500, rect[0]) // left
        assertEquals(0, rect[1])   // top
        assertEquals(3000, rect[2])
        assertEquals(3000, rect[3])
    }

    @Test
    fun `resize chat media membatasi sisi terpanjang`() {
        val scaled = RircMediaStore.computeScaledSize(width = 4000, height = 3000, maxSide = 1280)
        assertEquals(1280, scaled.first)
        assertEquals(960, scaled.second)
    }

    @Test
    fun `format dan parsing url rirc media`() {
        val url = RircMediaUrl.build(scope = "channel-indonesia", mediaId = "a1b2c3d4e5f6")
        assertEquals("rirc://media/channel-indonesia/a1b2c3d4e5f6", url)
        val parsed = RircMediaUrl.parse(url)
        assertEquals("channel-indonesia", parsed?.scope)
        assertEquals("a1b2c3d4e5f6", parsed?.mediaId)
        assertNull(RircMediaUrl.parse("https://example.com/x"))
    }
}
