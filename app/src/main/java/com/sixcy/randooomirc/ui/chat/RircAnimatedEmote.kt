package com.sixcy.randooomirc.ui.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.sixcy.randooomirc.ui.theme.IrcMonospaceTextStyle
import com.sixcy.randooomirc.ui.theme.RircOffWhite
import com.sixcy.randooomirc.ui.theme.RircRed
import kotlin.math.PI
import kotlin.math.sin

enum class EmoteAnimationStyle {
    BOUNCE,
    HEARTBEAT,
    WAVE,
    SHAKE,
    WOBBLE,
    PULSE,
}

sealed interface MessageSegment {
    data class Text(val value: String) : MessageSegment
    data class Emote(
        val raw: String,
        val style: EmoteAnimationStyle,
        val isTextEmoticon: Boolean = false,
    ) : MessageSegment
}

/**
 * Parser murni Kotlin untuk mendeteksi semua emote Unicode (termasuk ZWJ,
 * skin tone, variation selector, flag, keycap) serta emotikon IRC klasik.
 * Seluruh code point ditulis sebagai angka hex ASCII agar lolos RircMojibakeTest.
 */
object RircEmoteParser {
    const val MAX_ANIMATED_EMOTES_PER_MESSAGE = 16
    const val MAX_JUMBO_EMOTES = 5

    private val textEmoticonStyles: Map<String, EmoteAnimationStyle> = linkedMapOf(
        "\\o/" to EmoteAnimationStyle.WAVE,
        "o/" to EmoteAnimationStyle.WAVE,
        ">:((" to EmoteAnimationStyle.SHAKE,
        ">:(" to EmoteAnimationStyle.SHAKE,
        ":'(" to EmoteAnimationStyle.SHAKE,
        ":'-(" to EmoteAnimationStyle.SHAKE,
        "T_T" to EmoteAnimationStyle.SHAKE,
        "ToT" to EmoteAnimationStyle.SHAKE,
        ">_<" to EmoteAnimationStyle.SHAKE,
        "^_^" to EmoteAnimationStyle.WOBBLE,
        "^o^" to EmoteAnimationStyle.BOUNCE,
        "-_-" to EmoteAnimationStyle.WOBBLE,
        "<3" to EmoteAnimationStyle.HEARTBEAT,
        "</3" to EmoteAnimationStyle.SHAKE,
        ":-D" to EmoteAnimationStyle.BOUNCE,
        ":D" to EmoteAnimationStyle.BOUNCE,
        ":-)" to EmoteAnimationStyle.BOUNCE,
        ":)" to EmoteAnimationStyle.BOUNCE,
        ";-D" to EmoteAnimationStyle.WOBBLE,
        ";D" to EmoteAnimationStyle.WOBBLE,
        ";-)" to EmoteAnimationStyle.WOBBLE,
        ";)" to EmoteAnimationStyle.WOBBLE,
        ":-P" to EmoteAnimationStyle.WOBBLE,
        ":P" to EmoteAnimationStyle.WOBBLE,
        ":-p" to EmoteAnimationStyle.WOBBLE,
        ":p" to EmoteAnimationStyle.WOBBLE,
        "XD" to EmoteAnimationStyle.BOUNCE,
        "xD" to EmoteAnimationStyle.BOUNCE,
        ":-O" to EmoteAnimationStyle.SHAKE,
        ":O" to EmoteAnimationStyle.SHAKE,
        ":-o" to EmoteAnimationStyle.SHAKE,
        ":o" to EmoteAnimationStyle.SHAKE,
        ":-(" to EmoteAnimationStyle.SHAKE,
        ":(" to EmoteAnimationStyle.SHAKE,
        "B-)" to EmoteAnimationStyle.WOBBLE,
        "B)" to EmoteAnimationStyle.WOBBLE,
        "8-)" to EmoteAnimationStyle.WOBBLE,
        "8)" to EmoteAnimationStyle.WOBBLE,
        ":-/" to EmoteAnimationStyle.WOBBLE,
        ":|" to EmoteAnimationStyle.PULSE,
    )

    private val sortedTextEmoticons: List<String> =
        textEmoticonStyles.keys.sortedByDescending { it.length }

    private val bounceCodePoints = setOf(
        0x1F600, 0x1F601, 0x1F602, 0x1F603, 0x1F604, 0x1F605, 0x1F606,
        0x1F60A, 0x1F60B, 0x1F642, 0x1F643, 0x1F923, 0x1F929, 0x1F973,
        0x1F389, 0x1F38A, 0x1F388, 0x1F3B5, 0x1F3B6,
    )
    private val heartbeatCodePoints = setOf(
        0x2764, 0x2665, 0x1F9E1, 0x1F49B, 0x1F49A, 0x1F499, 0x1F49C,
        0x1F5A4, 0x1F90D, 0x1F90E, 0x1FA77, 0x1F495, 0x1F496, 0x1F497,
        0x1F498, 0x1F493, 0x1F49E, 0x1F49F, 0x1F49D, 0x1F60D, 0x1F618,
        0x1F970, 0x1F48B,
    )
    private val waveCodePoints = setOf(
        0x1F44B, 0x1F64C, 0x1F44F, 0x1F91D, 0x1F4AA, 0x1F596, 0x1F91F,
        0x1F918, 0x1F483, 0x1F57A, 0x1F64F, 0x270C, 0x270B, 0x1F590,
        0x1F44D, 0x1F44E, 0x1F44A,
    )
    private val shakeCodePoints = setOf(
        0x1F62D, 0x1F622, 0x1F621, 0x1F620, 0x1F92C, 0x1F631, 0x1F630,
        0x1F628, 0x1F629, 0x1F62B, 0x1F92F, 0x1F4A5, 0x26A1, 0x1F494,
        0x1F624, 0x1F62E, 0x1F632, 0x1F633,
    )
    private val wobbleCodePoints = setOf(
        0x1F609, 0x1F61C, 0x1F61D, 0x1F61B, 0x1F92A, 0x1F60E, 0x1F60F,
        0x1F914, 0x1F928, 0x1F644, 0x1F974, 0x1F440, 0x1F612, 0x1F615,
        0x1F61E, 0x1F648, 0x1F649, 0x1F64A,
    )

    private val extraEmojiCodePoints = setOf(
        0x203C, 0x2049, 0x2122, 0x2139, 0x2194, 0x2195, 0x2196, 0x2197,
        0x2198, 0x2199, 0x21A9, 0x21AA, 0x231A, 0x231B, 0x2328, 0x23CF,
        0x23E9, 0x23EA, 0x23EB, 0x23EC, 0x23ED, 0x23EE, 0x23EF, 0x23F0,
        0x23F1, 0x23F2, 0x23F3, 0x23F8, 0x23F9, 0x23FA, 0x24C2, 0x25AA,
        0x25AB, 0x25B6, 0x25C0, 0x25FB, 0x25FC, 0x25FD, 0x25FE, 0x2934,
        0x2935, 0x2B05, 0x2B06, 0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55,
        0x3030, 0x303D, 0x3297, 0x3299,
    )

    fun parse(content: String): List<MessageSegment> {
        if (content.isEmpty() || content.startsWith("rirc://media/")) {
            return listOf(MessageSegment.Text(content))
        }
        val out = mutableListOf<MessageSegment>()
        val textBuf = StringBuilder()
        var i = 0
        var emoteCount = 0

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                out.add(MessageSegment.Text(textBuf.toString()))
                textBuf.setLength(0)
            }
        }

        while (i < content.length) {
            // 1. Cek emotikon IRC klasik di batas token agar URL/jam tidak rusak.
            if (emoteCount < MAX_ANIMATED_EMOTES_PER_MESSAGE && isTokenStart(content, i)) {
                val matched = matchTextEmoticon(content, i)
                if (matched != null) {
                    flushText()
                    out.add(
                        MessageSegment.Emote(
                            raw = matched.first,
                            style = matched.second,
                            isTextEmoticon = true,
                        )
                    )
                    emoteCount++
                    i += matched.first.length
                    continue
                }
            }

            // 2. Cek cluster emoji Unicode (termasuk ZWJ, modifier, flag, keycap).
            val clusterEnd = readEmojiClusterEnd(content, i)
            if (clusterEnd > i && emoteCount < MAX_ANIMATED_EMOTES_PER_MESSAGE) {
                val raw = content.substring(i, clusterEnd)
                val firstCp = content.codePointAt(i)
                flushText()
                out.add(
                    MessageSegment.Emote(
                        raw = raw,
                        style = styleForCodePoint(firstCp),
                        isTextEmoticon = false,
                    )
                )
                emoteCount++
                i = clusterEnd
                continue
            }

            val cp = content.codePointAt(i)
            val charCount = Character.charCount(cp)
            textBuf.append(content, i, i + charCount)
            i += charCount
        }
        flushText()
        return out
    }

    fun containsEmote(segments: List<MessageSegment>): Boolean =
        segments.any { it is MessageSegment.Emote }

    fun isEmoteOnly(segments: List<MessageSegment>): Boolean {
        val hasEmote = segments.any { it is MessageSegment.Emote }
        if (!hasEmote) return false
        return segments.all { seg ->
            when (seg) {
                is MessageSegment.Emote -> true
                is MessageSegment.Text -> seg.value.isBlank()
            }
        }
    }

    private fun isTokenStart(text: String, index: Int): Boolean {
        if (index == 0) return true
        return text[index - 1].isWhitespace()
    }

    private fun isTokenEnd(text: String, endIndex: Int): Boolean {
        if (endIndex >= text.length) return true
        val ch = text[endIndex]
        return ch.isWhitespace() || ch == ',' || ch == '.' || ch == '!' || ch == '?'
    }

    private fun matchTextEmoticon(text: String, start: Int): Pair<String, EmoteAnimationStyle>? {
        for (token in sortedTextEmoticons) {
            if (text.startsWith(token, startIndex = start) && isTokenEnd(text, start + token.length)) {
                val style = textEmoticonStyles[token] ?: continue
                return token to style
            }
        }
        return null
    }

    private fun readEmojiClusterEnd(text: String, start: Int): Int {
        val cp = text.codePointAt(start)
        val firstLen = Character.charCount(cp)

        // Keycap sequence: [0-9#*] + optional U+FE0F + U+20E3
        if (cp == '#'.code || cp == '*'.code || cp in '0'.code..'9'.code) {
            var pos = start + firstLen
            if (pos < text.length && text[pos].code == 0xFE0F) pos++
            return if (pos < text.length && text[pos].code == 0x20E3) pos + 1 else -1
        }

        // Regional indicator flag pair: two consecutive U+1F1E6..U+1F1FF
        if (isRegionalIndicator(cp)) {
            var pos = start + firstLen
            if (pos < text.length) {
                val next = text.codePointAt(pos)
                if (isRegionalIndicator(next)) {
                    pos += Character.charCount(next)
                    return pos
                }
            }
            return -1
        }

        if (!isEmojiCodePoint(cp)) return -1

        var pos = start + firstLen
        while (pos < text.length) {
            val next = text.codePointAt(pos)
            val nextLen = Character.charCount(next)
            when {
                next == 0xFE0E || next == 0xFE0F -> pos += nextLen // variation selector
                next in 0x1F3FB..0x1F3FF -> pos += nextLen // skin tone modifier
                next == 0x200D -> { // ZWJ sequence
                    val afterZwj = pos + nextLen
                    if (afterZwj < text.length) {
                        val zwjNext = text.codePointAt(afterZwj)
                        pos = afterZwj + Character.charCount(zwjNext)
                    } else {
                        break
                    }
                }
                else -> break
            }
        }
        return pos
    }

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isEmojiCodePoint(cp: Int): Boolean = when {
        cp in 0x1F000..0x1FAFF -> true
        cp in 0x2600..0x27BF -> true
        cp in extraEmojiCodePoints -> true
        else -> false
    }

    private fun styleForCodePoint(cp: Int): EmoteAnimationStyle = when {
        cp in heartbeatCodePoints -> EmoteAnimationStyle.HEARTBEAT
        cp in bounceCodePoints -> EmoteAnimationStyle.BOUNCE
        cp in waveCodePoints -> EmoteAnimationStyle.WAVE
        cp in shakeCodePoints -> EmoteAnimationStyle.SHAKE
        cp in wobbleCodePoints -> EmoteAnimationStyle.WOBBLE
        else -> EmoteAnimationStyle.PULSE
    }
}

@Composable
internal fun rememberEmoteInlineContent(
    segments: List<MessageSegment>,
    fontSize: TextUnit = 14.sp,
    baseTextStyle: TextStyle = IrcMonospaceTextStyle,
): Map<String, InlineTextContent> {
    val map = linkedMapOf<String, InlineTextContent>()
    var idx = 0
    segments.forEach { seg ->
        if (seg is MessageSegment.Emote) {
            val id = "emote_$idx"
            idx++
            val widthFactor = if (seg.isTextEmoticon) {
                (seg.raw.length * 0.72f).coerceAtLeast(1.5f)
            } else {
                1.4f
            }
            val heightFactor = 1.38f
            val phaseOffset = (idx * 0.17f) % 1f
            map[id] = InlineTextContent(
                placeholder = Placeholder(
                    width = fontSize * widthFactor,
                    height = fontSize * heightFactor,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                )
            ) {
                AnimatedEmote(
                    emote = seg,
                    fontSize = if (seg.isTextEmoticon) fontSize else fontSize * 1.15f,
                    phaseOffset = phaseOffset,
                    baseTextStyle = baseTextStyle,
                )
            }
        }
    }
    return map
}

@Composable
internal fun AnimatedEmote(
    emote: MessageSegment.Emote,
    fontSize: TextUnit,
    phaseOffset: Float = 0f,
    baseTextStyle: TextStyle = IrcMonospaceTextStyle,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "emote_${emote.style.name}")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (emote.style) {
                    EmoteAnimationStyle.BOUNCE -> 950
                    EmoteAnimationStyle.HEARTBEAT -> 1050
                    EmoteAnimationStyle.WAVE -> 1100
                    EmoteAnimationStyle.SHAKE -> 800
                    EmoteAnimationStyle.WOBBLE -> 1250
                    EmoteAnimationStyle.PULSE -> 1400
                },
                easing = if (emote.style == EmoteAnimationStyle.PULSE) FastOutSlowInEasing else LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "emote_progress",
    )
    val t = (progress + phaseOffset) % 1f
    val wave = sin(t * 2f * PI.toFloat())
    val doubleWave = sin(t * 4f * PI.toFloat())

    val textColor: Color = if (emote.isTextEmoticon) {
        when (emote.style) {
            EmoteAnimationStyle.HEARTBEAT -> RircRed
            EmoteAnimationStyle.BOUNCE -> Color(0xFFFFD166)
            EmoteAnimationStyle.WAVE -> Color(0xFF7EE787)
            EmoteAnimationStyle.SHAKE -> Color(0xFFFF8A80)
            EmoteAnimationStyle.WOBBLE -> Color(0xFF82B1FF)
            EmoteAnimationStyle.PULSE -> RircOffWhite
        }
    } else {
        Color.Unspecified
    }

    Text(
        text = emote.raw,
        color = textColor,
        style = if (emote.isTextEmoticon) {
            baseTextStyle.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        } else {
            TextStyle(
                fontSize = fontSize,
                textAlign = TextAlign.Center,
            )
        },
        maxLines = 1,
        modifier = modifier.graphicsLayer {
            when (emote.style) {
                EmoteAnimationStyle.BOUNCE -> {
                    val bounce = -kotlin.math.abs(wave) * (fontSize.toPx() * 0.28f)
                    translationY = bounce
                    val stretch = 1f + kotlin.math.abs(wave) * 0.12f
                    scaleX = stretch
                    scaleY = stretch
                }
                EmoteAnimationStyle.HEARTBEAT -> {
                    val beat = when {
                        t < 0.15f -> 1f + (t / 0.15f) * 0.28f
                        t < 0.30f -> 1.28f - ((t - 0.15f) / 0.15f) * 0.2f
                        t < 0.45f -> 1.08f + ((t - 0.30f) / 0.15f) * 0.16f
                        else -> 1.24f - ((t - 0.45f) / 0.55f) * 0.24f
                    }
                    scaleX = beat
                    scaleY = beat
                }
                EmoteAnimationStyle.WAVE -> {
                    rotationZ = wave * 18f
                    translationY = -kotlin.math.abs(wave) * (fontSize.toPx() * 0.08f)
                }
                EmoteAnimationStyle.SHAKE -> {
                    translationX = doubleWave * (fontSize.toPx() * 0.12f)
                    rotationZ = doubleWave * 6f
                }
                EmoteAnimationStyle.WOBBLE -> {
                    rotationZ = wave * 11f
                    scaleX = 1f + kotlin.math.abs(wave) * 0.06f
                    scaleY = 1f + kotlin.math.abs(wave) * 0.06f
                }
                EmoteAnimationStyle.PULSE -> {
                    val s = 1f + ((wave + 1f) * 0.08f)
                    scaleX = s
                    scaleY = s
                }
            }
        },
    )
}
