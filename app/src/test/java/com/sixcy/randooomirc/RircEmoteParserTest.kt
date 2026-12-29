package com.sixcy.randooomirc

import com.sixcy.randooomirc.ui.chat.EmoteAnimationStyle
import com.sixcy.randooomirc.ui.chat.MessageSegment
import com.sixcy.randooomirc.ui.chat.RircEmoteParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RircEmoteParserTest {

    private fun emoji(vararg codePoints: Int): String = buildString {
        codePoints.forEach { append(String(Character.toChars(it))) }
    }

    @Test
    fun `emoji unicode terdeteksi dengan gaya animasi sesuai`() {
        val laugh = emoji(0x1F602)
        val heart = emoji(0x2764, 0xFE0F)
        val wave = emoji(0x1F44B)
        val cry = emoji(0x1F62D)
        val wink = emoji(0x1F609)
        val fire = emoji(0x1F525)

        val segments = RircEmoteParser.parse("Halo $laugh $heart $wave $cry $wink $fire")
        val emotes = segments.filterIsInstance<MessageSegment.Emote>()

        assertEquals(6, emotes.size)
        assertEquals(EmoteAnimationStyle.BOUNCE, emotes[0].style)
        assertEquals(EmoteAnimationStyle.HEARTBEAT, emotes[1].style)
        assertEquals(EmoteAnimationStyle.WAVE, emotes[2].style)
        assertEquals(EmoteAnimationStyle.SHAKE, emotes[3].style)
        assertEquals(EmoteAnimationStyle.WOBBLE, emotes[4].style)
        assertEquals(EmoteAnimationStyle.PULSE, emotes[5].style)
        assertEquals(heart, emotes[1].raw)
        assertFalse(RircEmoteParser.isEmoteOnly(segments))
    }

    @Test
    fun `emotikon IRC klasik terdeteksi di batas token saja`() {
        val segments = RircEmoteParser.parse(":) Halo :D <3 o/")
        val emotes = segments.filterIsInstance<MessageSegment.Emote>()

        assertEquals(listOf(":)", ":D", "<3", "o/"), emotes.map { it.raw })
        assertTrue(emotes.all { it.isTextEmoticon })
        assertEquals(EmoteAnimationStyle.HEARTBEAT, emotes[2].style)
        assertEquals(EmoteAnimationStyle.WAVE, emotes[3].style)
    }

    @Test
    fun `URL jam dan link media tidak terpecah menjadi emote`() {
        val url = "https://example.com:/test jam 12:30 dan rirc://media/abc"
        val segments = RircEmoteParser.parse(url)
        assertFalse(RircEmoteParser.containsEmote(segments))
        assertEquals(1, segments.size)
        assertEquals(url, (segments.first() as MessageSegment.Text).value)
    }

    @Test
    fun `isEmoteOnly benar hanya saat seluruh pesan berisi emote`() {
        val onlyEmoji = RircEmoteParser.parse("${emoji(0x1F525)} ${emoji(0x1F602)}")
        val onlyClassic = RircEmoteParser.parse(":D <3")
        val mixed = RircEmoteParser.parse("keren ${emoji(0x1F525)}")

        assertTrue(RircEmoteParser.isEmoteOnly(onlyEmoji))
        assertTrue(RircEmoteParser.isEmoteOnly(onlyClassic))
        assertFalse(RircEmoteParser.isEmoteOnly(mixed))
    }

    @Test
    fun `cluster emoji bendera dan skin tone tetap utuh satu emote`() {
        val flagId = emoji(0x1F1EE, 0x1F1E9)
        val waveDark = emoji(0x1F44B, 0x1F3FD)
        val segments = RircEmoteParser.parse("$flagId $waveDark")
        val emotes = segments.filterIsInstance<MessageSegment.Emote>()

        assertEquals(2, emotes.size)
        assertEquals(flagId, emotes[0].raw)
        assertEquals(waveDark, emotes[1].raw)
    }

    @Test
    fun `jumlah emote bergerak per pesan dibatasi agar tetap ringan`() {
        val fire = emoji(0x1F525)
        val text = List(30) { fire }.joinToString(" ")
        val emotes = RircEmoteParser.parse(text).filterIsInstance<MessageSegment.Emote>()
        assertEquals(RircEmoteParser.MAX_ANIMATED_EMOTES_PER_MESSAGE, emotes.size)
    }
}
