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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Semantic search, collections and filters, and confidence. */
@SpringBootTest(properties = "app.vector-store.path=target/test-vectors/retrieval-${random.uuid}.json")
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class RetrievalFeaturesTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private FakeAiConfig.RecordingChatModel chat;

    private final JsonMapper json = JsonMapper.builder().build();

    private String newUser() {
        String name = "r-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        return name;
    }

    private String upload(String u, String text) throws Exception {
        return json.readTree(mvc.perform(multipart("/api/rag/upload")
                        .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", TestPdfs.pdf(text)))
                        .with(user(u).roles("USER")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private JsonNode getJson(String u, String path, String... params) throws Exception {
        var request = get(path).with(user(u).roles("USER"));
        for (int i = 0; i < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private void putCollection(String u, String id, String name, int expected) throws Exception {
        mvc.perform(put("/api/rag/documents/" + id + "/collection").with(user(u).roles("USER"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().is(expected));
    }

    @Test
    void searchReturnsOnlyTheCallersPassagesWithoutCallingTheModel() throws Exception {
        String owner = newUser();
        String other = newUser();
        upload(owner, "Lighthouses guide ships past rocks with a rotating lamp.");
        upload(other, "Lighthouses in the other account are secret.");
        int calls = chat.prompts.size();

        JsonNode found = getJson(owner, "/api/rag/search", "q", "lighthouses rotating lamp");

        assertThat(found.get("sources")).isNotEmpty();
        found.get("sources").forEach(s -> assertThat(s.get("snippet").asText()).doesNotContain("secret"));
        assertThat(found.get("confidence").get("level").asText()).isIn("high", "medium", "low");
        assertThat(chat.prompts.size()).isEqualTo(calls);
    }

    @Test
    void collectionsGroupDocumentsAndLimitQuestionsToThem() throws Exception {
        String u = newUser();
        String bio = upload(u, "Photosynthesis turns light into sugar in leaves.");
        String sea = upload(u, "Photosynthesis in the sea happens in algae and plankton.");
        putCollection(u, bio, "Biology", 200);

        JsonNode collections = json.readTree(mvc.perform(get("/api/rag/collections").with(user(u).roles("USER")))
                .andReturn().getResponse().getContentAsString());
        assertThat(collections.get("collections").get(0).get("name").asText()).isEqualTo("Biology");
        assertThat(collections.get("collections").get(0).get("documentIds").get(0).asText()).isEqualTo(bio);

        JsonNode scoped = getJson(u, "/api/rag/search", "q", "photosynthesis", "collection", "Biology");
        assertThat(scoped.get("sources")).isNotEmpty();
        scoped.get("sources").forEach(s -> assertThat(s.get("documentId").asText()).isEqualTo(bio).isNotEqualTo(sea));

        mvc.perform(get("/api/rag/search").param("q", "photosynthesis").param("collection", "Nothing here")
                .with(user(u).roles("USER"))).andExpect(status().isNotFound());

        putCollection(u, bio, "", 200);
        assertThat(json.readTree(mvc.perform(get("/api/rag/collections").with(user(u).roles("USER")))
                .andReturn().getResponse().getContentAsString()).get("collections")).isEmpty();
    }

    @Test
    void nobodyCanFileAnotherUsersDocumentOrThePublicSample() throws Exception {
        String owner = newUser();
        String intruder = newUser();
        String id = upload(owner, "Private board minutes about the quarterly budget review.");
        putCollection(intruder, id, "Stolen", 404);
        putCollection(intruder, "00000000-0000-0000-0000-000000000001", "Mine", 404);
        putCollection(owner, id, "<script>", 400);
    }

    @Test
    void theTypeFilterKeepsOnlyThatKindOfDocument() throws Exception {
        String u = newUser();
        upload(u, "Bananas are rich in potassium and grow in warm countries.");
        JsonNode pdfOnly = getJson(u, "/api/rag/search", "q", "bananas potassium sample", "type", "pdf");
        pdfOnly.get("sources").forEach(s -> assertThat(s.get("file").asText()).endsWith(".pdf"));
    }

    @Test
    void askReportsHowConfidentTheAnswerIs() throws Exception {
        String u = newUser();
        upload(u, "Lighthouses guide ships past rocks with a rotating lamp.");
        JsonNode answer = getJson(u, "/api/rag/ask", "question", "lighthouses rotating lamp");
        assertThat(answer.get("confidence").get("level").asText()).isIn("high", "medium", "low");
        assertThat(answer.get("confidence").get("score").asDouble()).isBetween(0.0, 1.0);
    }
}
