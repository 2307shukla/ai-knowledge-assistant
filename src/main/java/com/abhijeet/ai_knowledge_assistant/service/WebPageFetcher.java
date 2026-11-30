package com.abhijeet.ai_knowledge_assistant.service;

import com.abhijeet.ai_knowledge_assistant.rag.UploadRejectedException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.TextNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/**
 * Downloads one public web page and turns it into plain text for indexing.
 *
 * <p>Because the server makes the request, a user could otherwise make it reach addresses that are
 * only visible from inside its own network (an admin page, the cloud metadata service at
 * 169.254.169.254). So only http and https on the normal ports are allowed, the host name is
 * resolved first and refused if any of its addresses is internal, redirects are followed by hand
 * (at most three) and each new address is checked the same way. Pages are limited in size, time
 * and content type (HTML or plain text).
 *
 * <p>Known limit: the address is checked, then the HTTP client resolves the name again. A domain
 * that changes its DNS answer between the two (DNS rebinding) could still slip through; closing
 * that fully needs a network-level egress rule, which the hosting setup should add.
 */
@Component
public class WebPageFetcher {

    public record Page(String title, String text, long sizeBytes) {
    }

    private static final int MAX_REDIRECTS = 3;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Set<String> HTML = Set.of("text/html", "application/xhtml+xml");
    private static final String PLAIN = "text/plain";
    /** Marks the end of a block element while whitespace is being collapsed. */
    private static final String BREAK = " ";

    private final boolean allowPrivate;
    private final long maxBytes;
    private final HttpClient http;

    /**
     * @param allowPrivate test-only switch that lets the tests fetch from a local server (any address
     *                     and port). Never set it in a deployed configuration.
     */
    public WebPageFetcher(@Value("${app.web-import.allow-private:false}") boolean allowPrivate,
                          @Value("${app.web-import.max-bytes:2097152}") long maxBytes) {
        this.allowPrivate = allowPrivate;
        this.maxBytes = maxBytes;
        this.http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public Page fetch(String address) {
        URI uri = check(parse(address));
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpResponse<InputStream> response = send(uri);
            try (InputStream in = response.body()) {
                int status = response.statusCode();
                if (status >= 300 && status < 400) {
                    String location = response.headers().firstValue("Location").orElseThrow(WebPageFetcher::failed);
                    uri = check(resolve(uri, location));
                    continue;
                }
                if (status != 200) {
                    throw new UploadRejectedException(HttpStatus.BAD_GATEWAY,
                            "The page could not be fetched (it answered with status " + status + ").");
                }
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                String mime = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
                if (!HTML.contains(mime) && !PLAIN.equals(mime)) {
                    throw new UploadRejectedException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                            "Only web pages (HTML) and plain text can be imported.");
                }
                long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1);
                byte[] body = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
                if (declared > maxBytes || body.length > maxBytes) {
                    throw new UploadRejectedException(HttpStatus.PAYLOAD_TOO_LARGE,
                            "The page is larger than the " + (maxBytes / 1024) + " KB limit.");
                }
                String content = new String(body, charset(contentType));
                Page page = PLAIN.equals(mime)
                        ? new Page("", content.strip(), body.length)
                        : readHtml(content, uri.toString());
                String title = page.title().isBlank() ? uri.getHost() : page.title();
                return new Page(title, page.text(), body.length);
            } catch (IOException e) {
                throw failed();
            }
        }
        throw new UploadRejectedException(HttpStatus.BAD_GATEWAY, "The page redirected too many times.");
    }

    /** The readable text of an HTML page: no scripts, styles, menus or forms; one blank line between blocks. */
    static Page readHtml(String html, String baseUri) {
        Document doc = Jsoup.parse(html, baseUri);
        String title = doc.title().strip();
        doc.select("script, style, noscript, template, nav, header, footer, aside, form, iframe, svg, canvas, button")
                .remove();
        doc.body().select("p, h1, h2, h3, h4, h5, h6, li, pre, blockquote, tr, dt, dd, figcaption, div, br, section, article")
                .forEach(e -> e.after(new TextNode(BREAK)));
        String text = doc.body().wholeText()
                .replaceAll("\\s+", " ")
                .replaceAll(" ?" + BREAK + "[ " + BREAK + "]*", "\n\n")
                .strip();
        return new Page(title, text, html.length());
    }

    /** True for addresses that belong to the server's own or a private network, not the public internet. */
    static boolean isInternal(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (b.length == 4) {
            return internalV4(b, 0);
        }
        if ((b[0] & 0xfe) == 0xfc) {
            return true; // unique local fc00::/7
        }
        if (zero(b, 0, 12)) {
            return true; // ::/96, IPv4-compatible (deprecated)
        }
        if (b[0] == 0 && b[1] == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b && zero(b, 4, 12)) {
            return internalV4(b, 12); // NAT64 64:ff9b::/96
        }
        if (b[0] == 0x20 && b[1] == 0x02) {
            return internalV4(b, 2); // 6to4 2002::/16
        }
        return false;
    }

    private static boolean internalV4(byte[] b, int at) {
        int a = b[at] & 0xff;
        int c = b[at + 1] & 0xff;
        return a == 0 || a == 10 || a == 127 || a >= 224
                || (a == 100 && (c & 0xc0) == 64)        // 100.64.0.0/10 carrier-grade NAT
                || (a == 169 && c == 254)
                || (a == 172 && (c & 0xf0) == 16)
                || (a == 192 && c == 168)
                || (a == 192 && c == 0 && (b[at + 2] & 0xff) == 0)
                || (a == 198 && (c & 0xfe) == 18);       // 198.18.0.0/15 benchmarking
    }

    private static boolean zero(byte[] b, int from, int to) {
        for (int i = from; i < to; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private static URI parse(String address) {
        String clean = address == null ? "" : address.strip();
        if (clean.isEmpty()) {
            throw rejected("Give a web address.");
        }
        if (clean.length() > 2000) {
            throw rejected("The web address is too long.");
        }
        try {
            return new URI(clean);
        } catch (URISyntaxException e) {
            throw rejected("That is not a valid web address.");
        }
    }

    private static URI resolve(URI current, String location) {
        try {
            return current.resolve(new URI(location.strip()));
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw failed();
        }
    }

    /** Allowed: http(s), no user name or password, ports 80/443, and only public addresses. */
    private URI check(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw rejected("Only http and https web addresses can be imported.");
        }
        if (uri.getHost() == null || uri.getRawUserInfo() != null) {
            throw rejected("That is not a valid web address.");
        }
        int port = uri.getPort();
        if (!allowPrivate && port != -1 && port != 80 && port != 443) {
            throw rejected("Only the standard web ports (80 and 443) are allowed.");
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(uri.getHost());
        } catch (UnknownHostException e) {
            throw rejected("This web address could not be found.");
        }
        if (!allowPrivate) {
            for (InetAddress address : addresses) {
                if (isInternal(address)) {
                    throw rejected("This address points to a private network and cannot be imported.");
                }
            }
        }
        // Drop any #fragment: it is never sent to the server.
        String text = uri.toString();
        int hash = text.indexOf('#');
        return hash < 0 ? uri : URI.create(text.substring(0, hash));
    }

    private HttpResponse<InputStream> send(URI uri) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Accept", "text/html, application/xhtml+xml, text/plain;q=0.9")
                .header("User-Agent", "ai-knowledge-assistant (page import)")
                .GET()
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException | IllegalArgumentException e) {
            throw failed();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failed();
        }
    }

    private static Charset charset(String contentType) {
        for (String part : contentType.split(";")) {
            String p = part.strip();
            if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                try {
                    return Charset.forName(p.substring(8).replace("\"", "").strip());
                } catch (IllegalArgumentException e) {
                    return StandardCharsets.UTF_8;
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static UploadRejectedException rejected(String message) {
        return new UploadRejectedException(HttpStatus.BAD_REQUEST, message);
    }

    private static UploadRejectedException failed() {
        return new UploadRejectedException(HttpStatus.BAD_GATEWAY, "The page could not be fetched.");
    }
}
