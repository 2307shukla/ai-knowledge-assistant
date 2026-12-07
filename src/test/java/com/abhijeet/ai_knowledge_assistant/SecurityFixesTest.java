package com.abhijeet.ai_knowledge_assistant;

import com.abhijeet.ai_knowledge_assistant.domain.User;
import com.abhijeet.ai_knowledge_assistant.repository.UserRepository;
import com.abhijeet.ai_knowledge_assistant.support.FakeAiConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Weather cannot reflect markup, paid endpoints are limited, the shared demo account holds no key. */
@SpringBootTest(properties = "app.vector-store.path=target/test-vectors/secfix-${random.uuid}.json")
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class SecurityFixesTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;

    private RequestPostProcessor newUser() {
        String name = "s-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        return user(name).roles("USER");
    }

    @Test
    void weatherNeverReflectsMarkup() throws Exception {
        var response = mvc.perform(get("/api/weather").param("city", "<img src=x onerror=alert(1)>")
                        .header("Accept", "text/html,*/*").with(newUser()))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("text/plain");
        assertThat(response.getContentAsString()).doesNotContain("<").doesNotContain("onerror");
    }

    @Test
    void weatherNeedsSignIn() throws Exception {
        mvc.perform(get("/api/weather").param("city", "<")).andExpect(status().isUnauthorized());
    }

    @Test
    void theUnlimitedRawModelEndpointIsGone() throws Exception {
        mvc.perform(get("/api/chat/ask").param("question", "hi").with(newUser()))
                .andExpect(status().isNotFound());
    }

    private int statusOfTwentyFirst(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        int last = 0;
        for (int i = 0; i < 21; i++) {
            last = mvc.perform(request).andReturn().getResponse().getStatus();
        }
        return last;
    }

    @Test
    void everyOtherModelEndpointIsRateLimited() throws Exception {
        for (String path : new String[] {"/api/insights", "/api/tools/ask"}) {
            assertThat(statusOfTwentyFirst(post(path).with(newUser())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"\"}")))
                    .as(path).isEqualTo(429);
        }
        assertThat(statusOfTwentyFirst(post("/api/vision/analyze").with(newUser()))).isEqualTo(429);
        assertThat(statusOfTwentyFirst(get("/api/rag/documents/none/summary").with(newUser()))).isEqualTo(429);
        assertThat(statusOfTwentyFirst(get("/api/weather").param("city", "<").with(newUser()))).isEqualTo(429);
        assertThat(statusOfTwentyFirst(post("/api/rag/documents/none/flashcards").with(newUser()))).isEqualTo(429);
        assertThat(statusOfTwentyFirst(post("/api/rag/documents/none/quiz").with(newUser()))).isEqualTo(429);
    }

    @Test
    void readingChatHistoryDoesNotUseUpTheRateLimit() throws Exception {
        RequestPostProcessor u = newUser();
        for (int i = 0; i < 25; i++) {
            mvc.perform(get("/api/conversations/999999/messages").with(u)).andExpect(status().isNotFound());
        }
    }

    @Test
    void theSharedDemoAccountCannotSaveOrRemoveAKey() throws Exception {
        RequestPostProcessor demo = user("demo").roles("USER");
        mvc.perform(post("/api/keys").with(demo).contentType(MediaType.APPLICATION_JSON)
                .content("{\"apiKey\":\"test-key-000000000000000000\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/keys").with(demo)).andExpect(status().isForbidden());
    }

    @Test
    void postAskAcceptsJsonAndDisablesCaching() throws Exception {
        mvc.perform(post("/api/rag/ask").with(newUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"a unique query with no matching source\"}"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

}
