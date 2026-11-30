package com.harbor.tv.webconfig

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebConfigHtmlTest {

    @Test
    fun renderConfigHtml_includesAllFormsAndEscapesBanner() {
        val html = WebConfigServer.renderConfigHtml(
            pin = "4821",
            tmdbConfigured = true,
            statusMessage = "Saved <test> & \"share\"",
            isError = false,
        )
        assertTrue(html.contains("action=\"/tmdb\""))
        assertTrue(html.contains("action=\"/smb\""))
        assertTrue(html.contains("action=\"/upnp\""))
        assertTrue(html.contains("action=\"/playlist\""))
        assertTrue(html.contains("value=\"4821\""))
        assertTrue(html.contains("Configured (key stored securely on TV)"))
        assertTrue(html.contains("Saved &lt;test&gt; &amp; &quot;share&quot;"))
        assertFalse(html.contains("Saved <test>"))
    }
}
