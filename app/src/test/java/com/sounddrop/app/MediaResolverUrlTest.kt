package com.sounddrop.app

import com.sounddrop.app.net.MediaResolver
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaResolverUrlTest {

    private val resolver = MediaResolver(OkHttpClient())

    @Test
    fun `extracts a tiktok link out of share text`() {
        val text = "Check this out! https://www.tiktok.com/@someone/video/1234567890?is_from_webapp=1"
        assertEquals(
            "https://www.tiktok.com/@someone/video/1234567890?is_from_webapp=1",
            resolver.extractUrl(text)
        )
    }

    @Test
    fun `extracts every link for batch imports`() {
        val text = "https://vm.tiktok.com/ABC123/ and https://vm.tiktok.com/DEF456/."
        val links = resolver.extractUrls(text)
        assertEquals(2, links.size)
        assertEquals("https://vm.tiktok.com/ABC123/", links[0])
        assertEquals("https://vm.tiktok.com/DEF456/", links[1])
    }

    @Test
    fun `strips trailing punctuation`() {
        val url = resolver.extractUrl("look at (https://vm.tiktok.com/XYZ/), wow")
        assertEquals("https://vm.tiktok.com/XYZ/", url)
    }

    @Test
    fun `returns null when there is no link`() {
        assertEquals(null, resolver.extractUrl("no link here"))
        assertTrue(resolver.extractUrls("still nothing").isEmpty())
    }

    @Test
    fun `host detection keeps tiktok short links`() {
        assertTrue(MediaResolver.isTikTok("https://vm.tiktok.com/ABC/"))
        assertTrue(MediaResolver.isTikTok("https://www.tiktok.com/@a/video/1"))
        assertTrue(!MediaResolver.isTikTok("https://example.com/sound.mp3"))
    }
}
