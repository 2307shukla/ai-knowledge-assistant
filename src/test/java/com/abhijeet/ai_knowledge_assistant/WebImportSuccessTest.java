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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A successful import from a small local web server. Local addresses are normally refused, so this
 * class turns on the test-only switch that allows them (it is never set in application.properties).
 */
@SpringBootTest(properties = {
        "app.vector-store.path=target/test-vectors/webok-${random.uuid}.json",
        "app.web-import.allow-private=true",
        "app.web-import.max-bytes=4096"})
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class WebImportSuccessTest {

    private static final String PAGE = "<html><head><title>Bee keeping basics</title>"
            + "<script>document.cookie</script></head><body><h1>Bees</h1>"
            + "<p>Honey bees build wax combs inside the hive and store nectar as honey for the winter.</p>"
            + "</body></html>";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;

    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serve("/page", "text/html; charset=utf-8", PAGE);
        serve("/image", "image/png", "not really a png, but the type says so");
        serve("/big", "text/plain", "x".repeat(10_000));
        server.createContext("/old", exchange -> {
            exchange.getResponseHeaders().add("Location", "/page");
            exchange.sendResponseHeaders(301, -1);
            exchange.close();
        });
        server.createContext("/loop", exchange -> {
            exchange.getResponseHeaders().add("Location", "/loop");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void serve(String path, String type, String text) {
        server.createContext(path, exchange -> {
            byte[] body = text.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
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

    private JsonNode importUrl(String u, String url, int expected) throws Exception {
        String body = mvc.perform(post("/api/rag/import-url").with(user(u).roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + url + "\"}"))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void aPageIsImportedAsAWebDocumentWithItsTitleAndWithoutScripts() throws Exception {
        String u = newUser();
        JsonNode doc = importUrl(u, base + "/old", 201);

        assertThat(doc.get("type").asText()).isEqualTo("web");
        assertThat(doc.get("file").asText()).isEqualTo("Bee keeping basics");
        assertThat(doc.get("preview").asText()).contains("Honey bees build wax combs").doesNotContain("cookie");

        JsonNode found = json.readTree(mvc.perform(get("/api/rag/search").param("q", "honey bees wax combs")
                        .with(user(u).roles("USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(found.get("sources").get(0).get("documentId").asText()).isEqualTo(doc.get("id").asText());
    }

    @Test
    void otherContentTypesTooLargePagesAndRedirectLoopsAreRefused() throws Exception {
        String u = newUser();
        importUrl(u, base + "/image", 415);
        importUrl(u, base + "/big", 413);
        importUrl(u, base + "/loop", 502);
        importUrl(u, base + "/missing", 502);
    }
}
