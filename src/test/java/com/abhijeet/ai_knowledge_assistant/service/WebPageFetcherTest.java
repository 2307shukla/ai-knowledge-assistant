package com.abhijeet.ai_knowledge_assistant.service;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;

/** Which IP addresses count as internal (never fetched). Only literal addresses: no DNS needed. */
class WebPageFetcherTest {

    private static boolean blocked(String ip) throws Exception {
        return WebPageFetcher.isInternal(InetAddress.getByName(ip));
    }

    @Test
    void internalRangesAreBlocked() throws Exception {
        for (String ip : new String[] {"127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.0.10", "169.254.169.254",
                "0.0.0.0", "100.64.0.1", "100.127.255.254", "224.0.0.1", "255.255.255.255", "::1", "::",
                "fe80::1", "fd00::1", "fc00::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "198.18.0.1"}) {
            assertThat(blocked(ip)).as(ip).isTrue();
        }
    }

    @Test
    void publicAddressesAreAllowed() throws Exception {
        for (String ip : new String[] {"8.8.8.8", "93.184.216.34", "100.128.0.1", "2606:4700:4700::1111"}) {
            assertThat(blocked(ip)).as(ip).isFalse();
        }
    }

    @Test
    void htmlBecomesReadableTextWithoutScriptsOrStyles() {
        WebPageFetcher.Page page = WebPageFetcher.readHtml("<html><head><title> Tide tables </title>"
                + "<style>.x{color:red}</style><script>stealCookies()</script></head><body>"
                + "<nav>Home | About</nav><h1>Tides</h1><p>High tide is at noon.</p><p>Low tide at six.</p>"
                + "</body></html>", "https://example.com/tides");
        assertThat(page.title()).isEqualTo("Tide tables");
        assertThat(page.text()).contains("High tide is at noon.").contains("Low tide at six.")
                .doesNotContain("stealCookies").doesNotContain("color:red").doesNotContain("Home | About");
    }
}
