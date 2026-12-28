package com.sixcy.randooomirc

import com.sixcy.randooomirc.update.RircUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RircUpdateCheckerTest {

    @Test
    fun `version compare detects newer semver`() {
        assertTrue(RircUpdateChecker.isVersionNewer("1.0.0", "1.0.1"))
        assertTrue(RircUpdateChecker.isVersionNewer("1.0.1", "1.1.0"))
        assertTrue(RircUpdateChecker.isVersionNewer("1.9.9", "2.0.0"))
        assertFalse(RircUpdateChecker.isVersionNewer("1.0.1", "1.0.1"))
        assertFalse(RircUpdateChecker.isVersionNewer("1.2.0", "1.1.9"))
    }

    @Test
    fun `version compare handles v prefix and suffix`() {
        assertTrue(RircUpdateChecker.isVersionNewer("v1.0.1", "v1.0.2-rirc"))
        assertEquals("1.0.2-rirc", RircUpdateChecker.normalizeVersion("v1.0.2-rirc"))
        assertEquals(listOf(1, 0, 2), RircUpdateChecker.parseVersionNumbers("v1.0.2-rirc"))
    }

    @Test
    fun `extract sha256 from release body`() {
        val body = """
            ## SHA-256
            | File | SHA-256 |
            |---|---|
            | app-debug.apk | 53CD710052497D67CAF1B0A62839FB3BC7082AEFFFC5838B632810E1DD58FFC0 |
        """.trimIndent()
        assertEquals(
            "53CD710052497D67CAF1B0A62839FB3BC7082AEFFFC5838B632810E1DD58FFC0",
            RircUpdateChecker.extractSha256(body)
        )
        assertNull(RircUpdateChecker.extractSha256("no hash here"))
    }

    @Test
    fun `parse release json returns update info`() {
        val json = """
            {
              "tag_name": "v1.0.2-rirc",
              "html_url": "https://github.com/Sixcy-26/rIRC/releases/tag/v1.0.2-rirc",
              "body": "Catatan rilis\nSHA: 53CD710052497D67CAF1B0A62839FB3BC7082AEFFFC5838B632810E1DD58FFC0"
            }
        """.trimIndent()

        val info = RircUpdateChecker.parseReleaseJson(json, "1.0.1")
        assertTrue(info.hasUpdate)
        assertEquals("v1.0.2-rirc", info.latestTag)
        assertEquals("1.0.2-rirc", info.latestVersionName)
        assertEquals("https://github.com/Sixcy-26/rIRC/releases/tag/v1.0.2-rirc", info.releaseUrl)
        assertEquals("53CD710052497D67CAF1B0A62839FB3BC7082AEFFFC5838B632810E1DD58FFC0", info.apkSha256)
    }

    @Test
    fun `parse release json no update when same or older`() {
        val json = """{"tag_name":"v1.0.1","html_url":"https://example.test/r","body":"ok"}"""
        val same = RircUpdateChecker.parseReleaseJson(json, "1.0.1")
        val older = RircUpdateChecker.parseReleaseJson("""{"tag_name":"v1.0.0","html_url":"u","body":""}""", "1.0.1")
        assertFalse(same.hasUpdate)
        assertFalse(older.hasUpdate)
    }

    @Test
    fun `parse release json fallback on missing fields`() {
        val info = RircUpdateChecker.parseReleaseJson("""{"tag_name":"","body":"","html_url":""}""", "1.0.1")
        assertFalse(info.hasUpdate)
        assertEquals("", info.latestVersionName)
        assertEquals(RircUpdateChecker.RELEASES_PAGE, info.releaseUrl)
        assertNull(info.apkSha256)
    }
}
