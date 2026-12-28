package com.sixcy.randooomirc

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RircMojibakeTest {

    @Test
    fun `string UI tidak mengandung mojibake umum`() {
        val userDir = File(System.getProperty("user.dir"))
        val roots = listOf(userDir, userDir.resolve("app"), userDir.parentFile ?: userDir)
        fun resolve(rel: String): File = roots.map { it.resolve(rel) }.firstOrNull { it.exists() }
            ?: userDir.resolve(rel)
        val targets = listOf(
            resolve("src/main/res/values/strings.xml"),
            resolve("src/main/java/com/sixcy/randooomirc/ui/chat/RircChatScreen.kt"),
            resolve("src/main/java/com/sixcy/randooomirc/ui/chat/RircViewModel.kt"),
            resolve("src/main/java/com/sixcy/randooomirc/data/ChatRepository.kt"),
        )
        val badMarkers = listOf(
            "\u00E2\u20AC\u00A6", // mojibake ellipsis
            "\u00E2\u20AC\u201D", // mojibake em dash
            "\u00E2\u20AC\u201C", // mojibake en dash
            "\u00E2\u20AC\u2122", // mojibake apostrophe
            "\u00E2\u20AC\u0153", // mojibake left quote
            "\u00E2\u20AC\u009D", // mojibake right quote
            "Menyambungkan\uFFFD",
            "perintah\uFFFD",
            "percakapan\uFFFD",
        )
        val offenders = mutableListOf<String>()
        targets.filter { it.exists() }.forEach { file ->
            val text = file.readText(Charsets.UTF_8)
            badMarkers.forEach { marker ->
                if (text.contains(marker)) offenders += "${file.name}:marker"
            }
            if (text.contains('\uFFFD')) offenders += "${file.name}:U+FFFD"
            // Pastikan tidak ada karakter non-ASCII tersisa (UI rIRC awam ASCII).
            val nonAscii = text.filter { it.code > 0x7F && it != '\n' && it != '\r' && it != '\t' }
            if (nonAscii.isNotEmpty()) offenders += "${file.name}:non-ascii"
        }
        assertTrue("Ditemukan mojibake: ${offenders.joinToString()}", offenders.isEmpty())
    }
}
