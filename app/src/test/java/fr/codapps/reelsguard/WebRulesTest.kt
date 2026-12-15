package fr.codapps.reelsguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebRulesTest {

    @Test fun youtubeShortsIsWatching() {
        val m = WebRules.match("https://m.youtube.com/shorts/abc123")!!
        assertEquals("Shorts", m.rule.name)
        assertTrue(m.watching)
    }

    @Test fun youtubeHomeIsNotWatching() {
        val m = WebRules.match("youtube.com/")!!
        assertFalse(m.watching)
    }

    @Test fun instagramReels() {
        assertTrue(WebRules.match("www.instagram.com/reels/xyz")!!.watching)
        assertFalse(WebRules.match("instagram.com/direct/inbox")!!.watching)
    }

    @Test fun tiktokProfileWithoutVideoIsNotWatching() {
        assertFalse(WebRules.match("tiktok.com/@someone")!!.watching)
        assertTrue(WebRules.match("tiktok.com/@someone/video/123")!!.watching)
    }

    @Test fun unknownSite() {
        assertNull(WebRules.match("example.com/shorts"))
    }

    @Test fun hostOfStripsPrefixesAndPath() {
        assertEquals("youtube.com", WebRules.hostOf("https://www.youtube.com/watch?v=1"))
        assertEquals("example.fr", WebRules.hostOf("example.fr:8080/page"))
    }

    @Test fun blockedSitesMatchSubdomains() {
        assertTrue(WebRules.isBlockedSite("https://play.jeux.com/x", listOf("jeux.com"), adultFilter = false))
        assertFalse(WebRules.isBlockedSite("https://monjeux.com/x", listOf("jeux.com"), adultFilter = false))
    }

    @Test fun adultFilter() {
        assertTrue(WebRules.isBlockedSite("pornhub.com/view", emptyList(), adultFilter = true))
        assertTrue(WebRules.isBlockedSite("free-xxx-videos.net", emptyList(), adultFilter = true))
        assertFalse(WebRules.isBlockedSite("pornhub.com/view", emptyList(), adultFilter = false))
        assertFalse(WebRules.isBlockedSite("wikipedia.org/wiki/Paris", emptyList(), adultFilter = true))
    }
}
