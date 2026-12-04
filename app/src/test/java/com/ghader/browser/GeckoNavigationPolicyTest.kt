package com.ghader.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeckoNavigationPolicyTest {
    @Test fun allowsHttpsWebsites() {
        assertTrue(GeckoNavigationPolicy.isAllowed("https://example.com/path?q=1"))
        assertTrue(GeckoNavigationPolicy.isAllowed("HTTPS://example.com"))
    }

    @Test fun allowsOnlyBlankInternalPage() {
        assertTrue(GeckoNavigationPolicy.isAllowed("about:blank"))
        assertFalse(GeckoNavigationPolicy.isAllowed("about:config"))
    }

    @Test fun blocksCleartextAndActiveOrLocalSchemes() {
        listOf(
            "http://example.com",
            "javascript:alert(1)",
            "file:///sdcard/private.txt",
            "data:text/html,hello",
            "intent://example.com",
            "ftp://example.com"
        ).forEach { assertFalse("Should block $it", GeckoNavigationPolicy.isAllowed(it)) }
    }

    @Test fun blocksMalformedAndCredentialBearingUrls() {
        assertFalse(GeckoNavigationPolicy.isAllowed("https://"))
        assertFalse(GeckoNavigationPolicy.isAllowed("not a URL"))
        assertFalse(GeckoNavigationPolicy.isAllowed("https://user:pass@example.com"))
        assertFalse(GeckoNavigationPolicy.isAllowed("https://example.com:0"))
        assertFalse(GeckoNavigationPolicy.isAllowed("https://example.com:65536"))
    }
}
