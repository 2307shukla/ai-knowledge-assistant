package com.abhijeet.ai_knowledge_assistant;

import com.abhijeet.ai_knowledge_assistant.domain.User;
import com.abhijeet.ai_knowledge_assistant.repository.UserRepository;
import com.abhijeet.ai_knowledge_assistant.support.FakeAiConfig;
import com.abhijeet.ai_knowledge_assistant.support.TestPdfs;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hybrid search: with the vector cutoff set so high that no vector match survives, exact words
 * (such as part numbers) are still found by the keyword half, for the owner only.
 */
@SpringBootTest(properties = {
        "app.vector-store.path=target/test-vectors/keyword-${random.uuid}.json",
        "app.rag.min-score=0.999"})
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class KeywordSearchTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;

    private final JsonMapper json = JsonMapper.builder().build();

    private String userWith(String text) throws Exception {
        String name = "k-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        mvc.perform(multipart("/api/rag/upload")
                .file(new MockMultipartFile("file", "manual.pdf", "application/pdf", TestPdfs.pdf(text)))
                .with(user(name).roles("USER"))).andExpect(status().isCreated());
        return name;
    }

    private JsonNode search(String u, String q) throws Exception {
        return json.readTree(mvc.perform(get("/api/rag/search").param("q", q).with(user(u).roles("USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void exactWordsAreFoundEvenWhenNoVectorMatchPassesTheCutoff() throws Exception {
        String u = userWith("Tighten the ZX-4471 valve to 35 Nm before the pressure test.");
        JsonNode found = search(u, "ZX-4471 valve torque");
        assertThat(found.get("sources")).hasSize(1);
        assertThat(found.get("sources").get(0).get("snippet").asText()).contains("ZX-4471");
    }

    @Test
    void keywordMatchesNeverCrossAccountsAndUnrelatedWordsFindNothing() throws Exception {
        userWith("Secret QX-9 launch codes live in this manual.");
        String other = userWith("Gardening notes about tomatoes, watering and summer feeding.");
        assertThat(search(other, "QX-9 launch codes").get("sources")).isEmpty();
        assertThat(search(other, "cryptocurrency mining hardware").get("sources")).isEmpty();
    }

    @Test
    void likeWildcardsInTheQuestionAreTreatedAsPlainText() throws Exception {
        String u = userWith("Plain text about apples and pears in the autumn orchard.");
        assertThat(search(u, "%% __ %%").get("sources")).isEmpty();
    }
}
