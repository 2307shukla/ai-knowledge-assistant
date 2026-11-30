package com.abhijeet.ai_knowledge_assistant;

import com.abhijeet.ai_knowledge_assistant.domain.User;
import com.abhijeet.ai_knowledge_assistant.repository.UserRepository;
import com.abhijeet.ai_knowledge_assistant.support.FakeAiConfig;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web page import with the normal settings: addresses inside the server's own network (loopback,
 * private ranges, cloud metadata) and non-web schemes or ports are refused before any request is made.
 */
@SpringBootTest(properties = "app.vector-store.path=target/test-vectors/web-${random.uuid}.json")
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class WebImportTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            byte[] body = "<html><body>internal admin page with secrets</body></html>".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String newUser() {
        String name = "w-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        return name;
    }

    private void importUrl(String u, String url, int expected) throws Exception {
        mvc.perform(post("/api/rag/import-url").with(user(u).roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + url + "\"}"))
                .andExpect(status().is(expected));
    }

    @Test
    void internalAddressesAreRefusedWithoutBeingContacted() throws Exception {
        String u = newUser();
        int port = server.getAddress().getPort();
        importUrl(u, "http://127.0.0.1:" + port + "/", 400);
        importUrl(u, "http://localhost:" + port + "/", 400);
        assertThat(hits.get()).isZero();
    }

    @Test
    void privateMetadataAndOddAddressesAreRefused() throws Exception {
        String u = newUser();
        for (String url : new String[] {
                "http://127.0.0.1/", "http://localhost/", "http://169.254.169.254/latest/meta-data/",
                "http://10.0.0.1/", "http://192.168.1.1/", "http://[::1]/", "http://0.0.0.0/",
                "ftp://example.com/", "file:///etc/passwd", "http://user:pass@example.com/",
                "http://example.com:8080/", "not a url", ""}) {
            importUrl(u, url, 400);
        }
    }
}
